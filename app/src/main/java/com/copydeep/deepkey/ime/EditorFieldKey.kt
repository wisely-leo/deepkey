package com.copydeep.deepkey.ime

import android.view.inputmethod.EditorInfo

/**
 * Identity of the editor field currently being edited. Used to decide whether
 * a rotation is still in the same field and a Chinese composition may be
 * restored.
 */
data class EditorFieldKey(
    val packageName: String,
    val inputType: Int,
    val fieldId: Int,
    val hint: String?,
) {
    companion object {
        fun from(info: EditorInfo): EditorFieldKey = EditorFieldKey(
            packageName = info.packageName.orEmpty(),
            inputType = info.inputType,
            fieldId = info.fieldId,
            hint = info.hintText?.toString(),
        )
    }
}
