package com.copydeep.deepkey

import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguageTest {

    @Test
    fun fromTagMapsChineseEnglishAndSystemDefaults() {
        assertEquals(AppLanguage.CHINESE, AppLanguage.fromTag("zh"))
        assertEquals(AppLanguage.CHINESE, AppLanguage.fromTag("zh-CN"))
        assertEquals(AppLanguage.CHINESE, AppLanguage.fromTag("zh-Hans-CN"))
        assertEquals(AppLanguage.CHINESE, AppLanguage.fromTag("ZH-TW"))

        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("en"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("en-US"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("EN-GB"))

        assertEquals(AppLanguage.FOLLOW_SYSTEM, AppLanguage.fromTag(null))
        assertEquals(AppLanguage.FOLLOW_SYSTEM, AppLanguage.fromTag(""))
        assertEquals(AppLanguage.FOLLOW_SYSTEM, AppLanguage.fromTag("   "))
        assertEquals(AppLanguage.FOLLOW_SYSTEM, AppLanguage.fromTag("ja-JP"))
        assertEquals(AppLanguage.FOLLOW_SYSTEM, AppLanguage.fromTag("system"))
    }
}
