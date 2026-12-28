// JNI for com.copydeep.deepkey.ime.chinese.RimeNative: a thin skin
// over rime_bridge.cc. Strings cross as UTF-16 both ways, never through
// NewStringUTF, whose "modified UTF-8" would mangle every character outside
// the Basic Multilingual Plane, and CJK Extension B onwards is exactly that.
#include <jni.h>

#include <algorithm>
#include <atomic>
#include <limits>
#include <mutex>
#include <string>
#include <vector>

#include "rime_bridge.h"

namespace {

constexpr jchar kReplacementChar = 0xFFFD;
constexpr size_t kStackSpanCapacity = 128;

std::atomic<jclass> g_string_class{nullptr};
std::mutex g_string_class_mutex;

jclass GetStringClass(JNIEnv* env) {
    jclass cached = g_string_class.load(std::memory_order_acquire);
    if (cached) return cached;
    std::lock_guard<std::mutex> lock(g_string_class_mutex);
    cached = g_string_class.load(std::memory_order_relaxed);
    if (cached) return cached;
    jclass local = env->FindClass("java/lang/String");
    if (!local) return nullptr;
    auto global = static_cast<jclass>(env->NewGlobalRef(local));
    env->DeleteLocalRef(local);
    if (!global) return nullptr;
    g_string_class.store(global, std::memory_order_release);
    return global;
}

struct JStringCharsGuard {
    JNIEnv* env;
    jstring value;
    const jchar* chars;

    JStringCharsGuard(JNIEnv* env, jstring value)
        : env(env), value(value), chars(value ? env->GetStringChars(value, nullptr) : nullptr) {}

    ~JStringCharsGuard() {
        if (chars) env->ReleaseStringChars(value, chars);
    }

    JStringCharsGuard(const JStringCharsGuard&) = delete;
    JStringCharsGuard& operator=(const JStringCharsGuard&) = delete;
};

bool ToUtf8(JNIEnv* env, jstring value, std::string* out) {
    out->clear();
    if (!value) return true;
    const jsize length = env->GetStringLength(value);
    if (env->ExceptionCheck()) return false;
    JStringCharsGuard guard(env, value);
    if (!guard.chars) return false;
    const jchar* chars = guard.chars;
    out->reserve(static_cast<size_t>(length));
    for (jsize i = 0; i < length; ++i) {
        uint32_t c = chars[i];
        if (c >= 0xD800 && c <= 0xDBFF) {
            if (i + 1 < length && chars[i + 1] >= 0xDC00 && chars[i + 1] <= 0xDFFF) {
                c = 0x10000 + ((c - 0xD800) << 10) + (chars[i + 1] - 0xDC00);
                ++i;
            } else {
                // Replace unpaired high surrogate with U+FFFD (matches ToJava strictness).
                c = kReplacementChar;
            }
        } else if (c >= 0xDC00 && c <= 0xDFFF) {
            // Replace unpaired low surrogate with U+FFFD.
            c = kReplacementChar;
        }
        if (c < 0x80) {
            *out += static_cast<char>(c);
        } else if (c < 0x800) {
            *out += static_cast<char>(0xC0 | (c >> 6));
            *out += static_cast<char>(0x80 | (c & 0x3F));
        } else if (c < 0x10000) {
            *out += static_cast<char>(0xE0 | (c >> 12));
            *out += static_cast<char>(0x80 | ((c >> 6) & 0x3F));
            *out += static_cast<char>(0x80 | (c & 0x3F));
        } else {
            *out += static_cast<char>(0xF0 | (c >> 18));
            *out += static_cast<char>(0x80 | ((c >> 12) & 0x3F));
            *out += static_cast<char>(0x80 | ((c >> 6) & 0x3F));
            *out += static_cast<char>(0x80 | (c & 0x3F));
        }
    }
    return true;
}

inline bool IsContinuation(unsigned char b) {
    return (b & 0xC0) == 0x80;
}

jstring ToJava(JNIEnv* env, const std::string& value, std::vector<jchar>* scratch) {
    if (value.empty()) {
        const jchar empty = 0;
        return env->NewString(&empty, 0);
    }
    std::vector<jchar>& out = *scratch;
    out.clear();
    if (out.capacity() < value.size()) {
        out.reserve(value.size());
    }
    const auto* bytes = reinterpret_cast<const unsigned char*>(value.data());
    const size_t size = value.size();
    for (size_t i = 0; i < size;) {
        const unsigned char b0 = bytes[i];
        if (b0 < 0x80) {
            out.push_back(static_cast<jchar>(b0));
            ++i;
            continue;
        }
        if (b0 >= 0xC2 && b0 <= 0xDF && i + 1 < size && IsContinuation(bytes[i + 1])) {
            const uint32_t c = ((b0 & 0x1Fu) << 6) | (bytes[i + 1] & 0x3Fu);
            out.push_back(static_cast<jchar>(c));
            i += 2;
            continue;
        }
        if (b0 >= 0xE0 && b0 <= 0xEF && i + 2 < size &&
            IsContinuation(bytes[i + 1]) && IsContinuation(bytes[i + 2])) {
            const uint32_t c = ((b0 & 0x0Fu) << 12) |
                               ((bytes[i + 1] & 0x3Fu) << 6) |
                               (bytes[i + 2] & 0x3Fu);
            // Reject overlong encodings (< 0x800) and UTF-16 surrogates.
            if (c >= 0x800 && !(c >= 0xD800 && c <= 0xDFFF)) {
                out.push_back(static_cast<jchar>(c));
                i += 3;
                continue;
            }
        }
        if (b0 >= 0xF0 && b0 <= 0xF4 && i + 3 < size &&
            IsContinuation(bytes[i + 1]) && IsContinuation(bytes[i + 2]) &&
            IsContinuation(bytes[i + 3])) {
            const uint32_t c = ((b0 & 0x07u) << 18) |
                               ((bytes[i + 1] & 0x3Fu) << 12) |
                               ((bytes[i + 2] & 0x3Fu) << 6) |
                               (bytes[i + 3] & 0x3Fu);
            if (c >= 0x10000 && c <= 0x10FFFF) {
                const uint32_t adjusted = c - 0x10000;
                out.push_back(static_cast<jchar>(0xD800 + (adjusted >> 10)));
                out.push_back(static_cast<jchar>(0xDC00 + (adjusted & 0x3FF)));
                i += 4;
                continue;
            }
        }
        // Malformed lead/continuation/overlong/out-of-range byte: replace and advance.
        out.push_back(kReplacementChar);
        ++i;
    }
    return env->NewString(out.data(), static_cast<jsize>(out.size()));
}

jstring ToJava(JNIEnv* env, const std::string& value) {
    std::vector<jchar> scratch;
    return ToJava(env, value, &scratch);
}

bool ToPaths(JNIEnv* env, jstring shared, jstring user, jstring version, deepkey::Paths* out) {
    return ToUtf8(env, shared, &out->shared_dir) &&
           ToUtf8(env, user, &out->user_dir) &&
           ToUtf8(env, version, &out->version);
}

jobjectArray ToArray(JNIEnv* env, const std::vector<std::string>& items,
                     std::vector<jchar>* scratch) {
    jclass string_class = GetStringClass(env);
    if (!string_class) return nullptr;
    jobjectArray array =
        env->NewObjectArray(static_cast<jsize>(items.size()), string_class, nullptr);
    if (!array) return nullptr;
    for (size_t i = 0; i < items.size(); ++i) {
        jstring item = ToJava(env, items[i], scratch);
        if (!item || env->ExceptionCheck()) {
            if (item) env->DeleteLocalRef(item);
            env->DeleteLocalRef(array);
            return nullptr;
        }
        env->SetObjectArrayElement(array, static_cast<jsize>(i), item);
        env->DeleteLocalRef(item);
        if (env->ExceptionCheck()) {
            env->DeleteLocalRef(array);
            return nullptr;
        }
    }
    return array;
}

}  // namespace

#define RIME_JNI(ret, name) \
    extern "C" JNIEXPORT ret JNICALL Java_com_copydeep_deepkey_ime_chinese_RimeNative_##name

RIME_JNI(jboolean, nativeStart)(JNIEnv* env, jclass, jstring shared, jstring user, jstring version) {
    try {
        deepkey::Paths paths;
        if (!ToPaths(env, shared, user, version, &paths)) return JNI_FALSE;
        return deepkey::Start(paths) ? JNI_TRUE : JNI_FALSE;
    } catch (...) {
        return JNI_FALSE;
    }
}

RIME_JNI(void, nativeStop)(JNIEnv*, jclass) {
    try {
        deepkey::Stop();
    } catch (...) {
    }
}

RIME_JNI(void, nativeBeginDeploy)(JNIEnv* env, jclass, jstring shared, jstring user, jstring version) {
    try {
        deepkey::Paths paths;
        if (!ToPaths(env, shared, user, version, &paths)) return;
        deepkey::BeginDeploy(paths);
    } catch (...) {
    }
}

RIME_JNI(jboolean, nativeDeploySchema)(JNIEnv* env, jclass, jstring file) {
    try {
        std::string file_utf8;
        if (!ToUtf8(env, file, &file_utf8)) return JNI_FALSE;
        return deepkey::DeploySchema(file_utf8) ? JNI_TRUE : JNI_FALSE;
    } catch (...) {
        return JNI_FALSE;
    }
}

RIME_JNI(jboolean, nativeDeployConfig)(JNIEnv* env, jclass, jstring name, jstring key) {
    try {
        std::string name_utf8;
        std::string key_utf8;
        if (!ToUtf8(env, name, &name_utf8) || !ToUtf8(env, key, &key_utf8)) return JNI_FALSE;
        return deepkey::DeployConfig(name_utf8, key_utf8) ? JNI_TRUE : JNI_FALSE;
    } catch (...) {
        return JNI_FALSE;
    }
}

RIME_JNI(jlong, nativeCreateSession)(JNIEnv*, jclass) {
    try {
        return static_cast<jlong>(deepkey::CreateSession());
    } catch (...) {
        return 0;
    }
}

RIME_JNI(void, nativeDestroySession)(JNIEnv*, jclass, jlong session) {
    try {
        deepkey::DestroySession(static_cast<uint64_t>(session));
    } catch (...) {
    }
}

RIME_JNI(jboolean, nativeSelectSchema)(JNIEnv* env, jclass, jlong session, jstring schema) {
    try {
        std::string schema_utf8;
        if (!ToUtf8(env, schema, &schema_utf8)) return JNI_FALSE;
        return deepkey::SelectSchema(static_cast<uint64_t>(session), schema_utf8)
            ? JNI_TRUE
            : JNI_FALSE;
    } catch (...) {
        return JNI_FALSE;
    }
}

RIME_JNI(void, nativeSetOption)(JNIEnv* env, jclass, jlong session, jstring option, jboolean value) {
    try {
        std::string option_utf8;
        if (!ToUtf8(env, option, &option_utf8)) return;
        deepkey::SetOption(static_cast<uint64_t>(session), option_utf8, value == JNI_TRUE);
    } catch (...) {
    }
}

RIME_JNI(jboolean, nativeSetInput)(JNIEnv* env, jclass, jlong session, jstring input) {
    try {
        std::string input_utf8;
        if (!ToUtf8(env, input, &input_utf8)) return JNI_FALSE;
        return deepkey::SetInput(static_cast<uint64_t>(session), input_utf8)
            ? JNI_TRUE
            : JNI_FALSE;
    } catch (...) {
        return JNI_FALSE;
    }
}

// The candidates of the segment being composed, at most [limit]. [spans]
// must hold limit + 1 ints: spans[0] gets the byte offset the segment starts
// at, spans[i + 1] the byte offset candidate i ends at. [comments], when
// non-null, receives up to min(count, comments.length, kMaxMenuComments)
// candidate comments (the spelling it was found under, where the schema hints
// spellings) and clears any remaining trailing slots to null. Null when the
// session is gone.
RIME_JNI(jobjectArray, nativeMenu)(JNIEnv* env, jclass, jlong session, jint limit, jintArray spans,
                                   jobjectArray comments) {
    try {
        if (!spans || limit <= 0 || limit > std::numeric_limits<jint>::max() - 1) return nullptr;
        if (env->GetArrayLength(spans) < limit + 1) return nullptr;
        const size_t comments_len =
            comments ? static_cast<size_t>(std::max<jsize>(0, env->GetArrayLength(comments))) : 0;
        const bool include_comments = comments != nullptr && comments_len > 0;
        deepkey::Menu menu;
        if (!deepkey::GetMenu(static_cast<uint64_t>(session), static_cast<size_t>(limit), &menu,
                              include_comments)) {
            return nullptr;
        }
        const size_t count = std::min(menu.ends.size(), static_cast<size_t>(limit));
        const size_t span_count = count + 1;
        jint stack_out[kStackSpanCapacity];
        std::vector<jint> heap_out;
        jint* out = stack_out;
        if (span_count > kStackSpanCapacity) {
            heap_out.resize(span_count);
            out = heap_out.data();
        }
        out[0] = static_cast<jint>(menu.start);
        for (size_t i = 0; i < count; ++i) out[i + 1] = menu.ends[i];
        env->SetIntArrayRegion(spans, 0, static_cast<jsize>(span_count), out);
        if (env->ExceptionCheck()) return nullptr;
        std::vector<jchar> utf16_scratch;
        if (include_comments) {
            const size_t comment_slots =
                std::min({count, comments_len, deepkey::kMaxMenuComments});
            const size_t comment_count = std::min(menu.comments.size(), comment_slots);
            for (size_t i = 0; i < comment_count; ++i) {
                if (menu.comments[i].empty()) {
                    env->SetObjectArrayElement(comments, static_cast<jsize>(i), nullptr);
                    if (env->ExceptionCheck()) return nullptr;
                    continue;
                }
                jstring comment = ToJava(env, menu.comments[i], &utf16_scratch);
                if (!comment || env->ExceptionCheck()) {
                    if (comment) env->DeleteLocalRef(comment);
                    return nullptr;
                }
                env->SetObjectArrayElement(comments, static_cast<jsize>(i), comment);
                env->DeleteLocalRef(comment);
                if (env->ExceptionCheck()) return nullptr;
            }
            for (size_t i = comment_count; i < comments_len; ++i) {
                env->SetObjectArrayElement(comments, static_cast<jsize>(i), nullptr);
                if (env->ExceptionCheck()) return nullptr;
            }
        }
        if (menu.texts.size() > count) menu.texts.resize(count);
        return ToArray(env, menu.texts, &utf16_scratch);
    } catch (...) {
        return nullptr;
    }
}

// Null when there is no such candidate; the committed text when the pick
// finished the input; empty when composing goes on.
RIME_JNI(jstring, nativeSelect)(JNIEnv* env, jclass, jlong session, jint index) {
    try {
        std::string committed;
        if (index < 0 ||
            !deepkey::Select(static_cast<uint64_t>(session), static_cast<size_t>(index), &committed)) {
            return nullptr;
        }
        return ToJava(env, committed);
    } catch (...) {
        return nullptr;
    }
}

RIME_JNI(void, nativeClear)(JNIEnv*, jclass, jlong session) {
    try {
        deepkey::Clear(static_cast<uint64_t>(session));
    } catch (...) {
    }
}

RIME_JNI(jstring, nativeVersion)(JNIEnv* env, jclass) {
    try {
        return ToJava(env, deepkey::Version());
    } catch (...) {
        if (env->ExceptionCheck()) return nullptr;
        const jchar empty = 0;
        return env->NewString(&empty, 0);
    }
}
