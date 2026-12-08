package com.copydeep.deepkey.ime.chinese

/**
 * Chinese composing state: the pinyin buffer shown as marked text in the
 * editor and the ordered candidates shown in the candidate bar. The first
 * candidate is the default one committed by space or Return.
 */
data class ComposingState(
    val text: String,
    val candidates: List<String>,
)
