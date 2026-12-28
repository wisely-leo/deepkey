package com.copydeep.deepkey.ime.chinese

/**
 * User-facing initialization error copy for the Rime Chinese engine,
 * co-located with [RimeAssets.Error] in `:engine` instead of `:core-contract`.
 */
object RimeErrorMessages {

    const val UNSUPPORTED = "当前设备不支持中文引擎"
    const val VERSION_MISMATCH = "中文引擎资源版本不匹配，请更新应用"
    const val EXTRACT_FAILED = "中文引擎初始化失败，请稍后重试"

    fun noSpace(requiredMb: Int): String =
        "存储空间不足，无法准备中文引擎（需要约 ${requiredMb}MB）"

    fun forError(
        error: RimeAssets.Error,
        requiredSpaceMb: () -> Int,
    ): String = when (error) {
        RimeAssets.Error.NO_SPACE -> noSpace(requiredSpaceMb())
        RimeAssets.Error.UNSUPPORTED -> UNSUPPORTED
        RimeAssets.Error.VERSION_MISMATCH -> VERSION_MISMATCH
        RimeAssets.Error.EXTRACT_FAILED -> EXTRACT_FAILED
    }
}
