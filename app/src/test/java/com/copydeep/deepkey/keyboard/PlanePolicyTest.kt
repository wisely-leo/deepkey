package com.copydeep.deepkey.keyboard

import android.text.InputType
import org.junit.Assert.assertEquals
import org.junit.Test

class PlanePolicyTest {

    @Test
    fun numericPhoneAndDateTimeStartOnTheNumbersPage() {
        assertEquals(Plane.NUMBERS, PlanePolicy.initialPlane(InputType.TYPE_CLASS_NUMBER))
        assertEquals(
            Plane.NUMBERS,
            PlanePolicy.initialPlane(
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            ),
        )
        assertEquals(Plane.NUMBERS, PlanePolicy.initialPlane(InputType.TYPE_CLASS_PHONE))
        assertEquals(Plane.NUMBERS, PlanePolicy.initialPlane(InputType.TYPE_CLASS_DATETIME))
    }

    @Test
    fun textFieldsStartOnTheLettersPage() {
        assertEquals(Plane.LETTERS, PlanePolicy.initialPlane(InputType.TYPE_CLASS_TEXT))
        assertEquals(
            Plane.LETTERS,
            PlanePolicy.initialPlane(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            ),
        )
        assertEquals(
            Plane.LETTERS,
            PlanePolicy.initialPlane(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            ),
        )
        assertEquals(Plane.LETTERS, PlanePolicy.initialPlane(InputType.TYPE_NULL))
    }
}
