// JNI for com.copydeep.deepkey.ime.chinese.RimeNative: a thin skin
// over rime_bridge.cc. Strings cross as UTF-16 both ways, never through
// NewStringUTF, whose "modified UTF-8" would mangle every character outside
// the Basic Multilingual Plane, and CJK Extension B onwards is exactly that.
#include <jni.h>

#include <algorithm>
#include <limits>
#include <string>
#include <vector>

#include "rime_bridge.h"

namespace {

constexpr jchar kReplacementChar = 0xFFFD;

std::string ToUtf8(JNIEnv* env, jstring value) {
    std::string out;
    if (!value) return out;
    const jsize length = env->GetStringLength(value);
    const jchar* chars = env->GetStringChars(value, nullptr);
    if (!chars) return out;
    out.reserve(static_cast<size_t>(length));
    for (jsize i = 0; i < length; ++i) {
        uint32_t c = chars[i];
        if (c >= 0xD800 && c <= 0xDBFF && i + 1 < length &&
            chars[i + 1] >= 0xDC00 && chars[i + 1] <= 0xDFFF) {
            c = 0x10000 + ((c - 0xD800) << 10) + (chars[i + 1] - 0xDC00);
            ++i;
        }
        if (c < 0x80) {
            out += static_cast<char>(c);
        } else if (c < 0x800) {
            out += static_cast<char>(0xC0 | (c >> 6));
            out += static_cast<char>(0x80 | (c & 0x3F));
        } else if (c < 0x10000) {
            out += static_cast<char>(0xE0 | (c >> 12));
            out += static_cast<char>(0x80 | ((c >> 6) & 0x3F));
            out += static_cast<char>(0x80 | (c & 0x3F));
        } else {
            out += static_cast<char>(0xF0 | (c >> 18));
            out += static_cast<char>(0x80 | ((c >> 12) & 0x3F));
            out += static_cast<char>(0x80 | ((c >> 6) & 0x3F));
            out += static_cast<char>(0x80 | (c & 0x3F));
        }
    }
    env->ReleaseStringChars(value, chars);
    return out;
}

inline bool IsContinuation(unsigned char b) {
    return (b & 0xC0) == 0x80;
}

jstring ToJava(JNIEnv* env, const std::string& value) {
    if (value.empty()) {
        const jchar empty = 0;
        return env->NewString(&empty, 0);
    }
    std::vector<jchar> out;
    out.reserve(value.size());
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

deepkey::Paths ToPaths(JNIEnv* env, jstring shared, jstring user, jstring version) {
    return {ToUtf8(env, shared), ToUtf8(env, user), ToUtf8(env, version)};
}

jobjectArray ToArray(JNIEnv* env, const std::vector<std::string>& items) {
    jclass string_class = env->FindClass("java/lang/String");
    if (!string_class) return nullptr;
    jobjectArray array =
        env->NewObjectArray(static_cast<jsize>(items.size()), string_class, nullptr);
    env->DeleteLocalRef(string_class);
    if (!array) return nullptr;
    for (size_t i = 0; i < items.size(); ++i) {
        jstring item = ToJava(env, items[i]);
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
        return deepkey::Start(ToPaths(env, shared, user, version)) ? JNI_TRUE : JNI_FALSE;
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
        deepkey::BeginDeploy(ToPaths(env, shared, user, version));
    } catch (...) {
    }
}

RIME_JNI(jboolean, nativeDeploySchema)(JNIEnv* env, jclass, jstring file) {
    try {
        return deepkey::DeploySchema(ToUtf8(env, file)) ? JNI_TRUE : JNI_FALSE;
    } catch (...) {
        return JNI_FALSE;
    }
}

RIME_JNI(jboolean, nativeDeployConfig)(JNIEnv* env, jclass, jstring name, jstring key) {
    try {
        return deepkey::DeployConfig(ToUtf8(env, name), ToUtf8(env, key)) ? JNI_TRUE : JNI_FALSE;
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
        return deepkey::SelectSchema(static_cast<uint64_t>(session), ToUtf8(env, schema))
            ? JNI_TRUE
            : JNI_FALSE;
    } catch (...) {
        return JNI_FALSE;
    }
}

RIME_JNI(void, nativeSetOption)(JNIEnv* env, jclass, jlong session, jstring option, jboolean value) {
    try {
        deepkey::SetOption(static_cast<uint64_t>(session), ToUtf8(env, option), value == JNI_TRUE);
    } catch (...) {
    }
}

RIME_JNI(jboolean, nativeSetInput)(JNIEnv* env, jclass, jlong session, jstring input) {
    try {
        return deepkey::SetInput(static_cast<uint64_t>(session), ToUtf8(env, input))
            ? JNI_TRUE
            : JNI_FALSE;
    } catch (...) {
        return JNI_FALSE;
    }
}

// The candidates of the segment being composed, at most [limit]. [spans]
// must hold limit + 1 ints: spans[0] gets the byte offset the segment starts
// at, spans[i + 1] the byte offset candidate i ends at. [comments], when
// given, must hold limit strings and gets each candidate's comment (the
// spelling it was found under, where the schema hints spellings). Null when
// the session is gone.
RIME_JNI(jobjectArray, nativeMenu)(JNIEnv* env, jclass, jlong session, jint limit, jintArray spans,
                                   jobjectArray comments) {
    try {
        if (!spans || limit <= 0 || limit > std::numeric_limits<jint>::max() - 1) return nullptr;
        if (env->GetArrayLength(spans) < limit + 1) return nullptr;
        if (comments && env->GetArrayLength(comments) < limit) return nullptr;
        deepkey::Menu menu;
        if (!deepkey::GetMenu(static_cast<uint64_t>(session), static_cast<size_t>(limit), &menu)) {
            return nullptr;
        }
        const size_t count = std::min(menu.ends.size(), static_cast<size_t>(limit));
        std::vector<jint> out(count + 1);
        out[0] = static_cast<jint>(menu.start);
        for (size_t i = 0; i < count; ++i) out[i + 1] = menu.ends[i];
        env->SetIntArrayRegion(spans, 0, static_cast<jsize>(out.size()), out.data());
        if (env->ExceptionCheck()) return nullptr;
        if (comments) {
            const size_t comment_count = std::min(menu.comments.size(), count);
            for (size_t i = 0; i < comment_count; ++i) {
                jstring comment = ToJava(env, menu.comments[i]);
                if (!comment || env->ExceptionCheck()) {
                    if (comment) env->DeleteLocalRef(comment);
                    return nullptr;
                }
                env->SetObjectArrayElement(comments, static_cast<jsize>(i), comment);
                env->DeleteLocalRef(comment);
                if (env->ExceptionCheck()) return nullptr;
            }
        }
        if (menu.texts.size() > count) menu.texts.resize(count);
        return ToArray(env, menu.texts);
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
        return nullptr;
    }
}
