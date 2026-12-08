# R8 shrinking is enabled for release builds (isMinifyEnabled + isShrinkResources).
# Keep class/method names readable so crash reports from this open-source IME
# remain directly actionable without an external mapping file.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# RimeNative binds statically to Java_com_copydeep_deepkey_ime_chinese_RimeNative_*
# in libdeepkey_rime.so (native/rime/rime_jni.cc). Preserve the class and all
# native entry points verbatim.
-keep class com.copydeep.deepkey.ime.chinese.RimeNative {
    native <methods>;
}

# Strip verbose and debug logs in release builds while keeping i/w/e for
# actionable diagnostics.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
