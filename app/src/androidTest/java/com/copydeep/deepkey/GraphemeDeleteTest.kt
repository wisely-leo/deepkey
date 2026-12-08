package com.copydeep.deepkey

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copydeep.deepkey.ime.GraphemeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies the deletion primitive against a real, attached editor: deleting a
 * cluster's UTF-16 length must remove a whole emoji, not one code point of it.
 */
@RunWith(AndroidJUnit4::class)
class GraphemeDeleteTest {

    @Test
    fun deleteRemovesWholeEmojiCluster() {
        val cases = listOf(
            "👨🏻‍🎤" to 7, // skin tone + ZWJ profession
            "👨‍👩‍👧‍👦" to 11, // family ZWJ sequence
            "🇨🇳" to 4, // flag
            "1️⃣" to 3, // keycap
            "👍🏽" to 4, // skin tone
            "👨‍💻" to 5, // person + laptop
        )
        ActivityScenario.launch(SetupActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val edit = EditText(activity)
                activity.setContentView(edit)
                edit.requestFocus()
                val connection = edit.onCreateInputConnection(EditorInfo().apply {
                    inputType = InputType.TYPE_CLASS_TEXT
                })
                for ((value, expectedLength) in cases) {
                    edit.setText("x$value")
                    edit.setSelection(edit.text.length)
                    val before = connection!!.getTextBeforeCursor(64, 0)!!
                    val length = GraphemeText.lastClusterLength(before)
                    assertEquals("cluster length for $value", expectedLength, length)
                    assertTrue(
                        "delete failed for $value",
                        connection.deleteSurroundingText(length, 0),
                    )
                    assertEquals("leftover for $value", "x", edit.text.toString())
                }
            }
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }
}
