package com.copydeep.deepkey.keyboard.gesture

import android.graphics.RectF
import com.copydeep.deepkey.core.model.KeySpec
import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.core.model.PinyinTapHint
import com.copydeep.deepkey.core.spi.TimerScheduler
import com.copydeep.deepkey.keyboard.KeyRect
import com.copydeep.deepkey.keyboard.core.FeedbackEvent

/**
 * Narrow host contract for [KeyGestureCoordinator], decoupling multi-pointer
 * key gesture arbitration from `KeyboardView`, popup implementations, and
 * pack-specific grid overlays.
 */
internal interface KeyGestureHost<P : Any> : TimerScheduler {
    val shift: ShiftController
    val planeSwitch: PlaneSwitchController<P>
    val deleteRepeat: DeleteRepeatController
    val deleteHold: DeleteHoldController
    val trackpad: SpaceTrackpadController

    val moveSlopPx: Float
    val keyPressMinHighlightMs: Long

    /**
     * True on non-sliding grid layouts (e.g. T9) where pressing a key locks to
     * that key without QWERTY rollover sliding or tap callout bubbles.
     */
    val isGridLockedMode: Boolean

    val isLanguageMenuActive: Boolean
    val languageMenuActivePointerId: Int
    val isAccentActive: Boolean
    val isGridCrossPopupActive: Boolean

    fun hasExclusiveModalGesture(): Boolean
    fun cancelCompetingGestures(except: ModalGesture, keepPointerId: Int = -1)
    fun clearQuickTypeFadeArm()
    fun onSpacePressed() = Unit

    fun findKey(x: Float, y: Float): KeyRect?
    fun findLetterTapHint(x: Float, y: Float, primary: KeyRect): PinyinTapHint?
    fun labelOf(key: KeySpec): String
    fun switchTargetFor(type: KeyType): P?

    fun feedback(event: FeedbackEvent)
    fun invalidate()

    fun startLanguageMenu(pointerId: Int, key: KeyRect, x: Float, y: Float)
    fun moveLanguageMenu(pointerId: Int, x: Float, y: Float): Boolean
    fun upLanguageMenu(pointerId: Int): Boolean
    fun cancelLanguageMenu()

    fun isAccentActiveFor(pointerId: Int): Boolean
    fun isAccentCancelled(x: Float, y: Float): Boolean
    fun onAccentHorizontalMove(x: Float, slopPx: Float)
    fun updatePendingAccentX(pointerId: Int, x: Float)
    fun dismissPopup()
    fun previewCharKey(pointerId: Int, key: KeyRect, pressX: Float)
    fun ownsCallout(pointerId: Int): Boolean
    fun hasPreviewFor(pointerId: Int): Boolean
    fun clearPreview(pointerId: Int)
    fun releaseCallout(pointerId: Int)
    fun dismissCallout()
    fun commitAccentIfActive(pointerId: Int): Boolean

    fun isGridCrossPopupActiveFor(pointerId: Int): Boolean

    fun performKey(
        item: KeyRect,
        pendingChar: String? = null,
        tapHint: PinyinTapHint? = null,
    )

    fun onTrackpadEnded()
    /** Space went down: let the host prepare the preview cursor before the long press elapses. */
    fun onTrackpadPending()
    /** Shows the Shift long-press hint after the segment threshold. */
    fun armSyllableBreakHint(keyRect: RectF)
    fun disarmSyllableBreakHint()
    fun beginDeleteHold(pointerId: Int, anchor: RectF, downY: Float)
    fun moveDeleteHold(y: Float): Boolean
    fun applyDeleteHoldAction(action: DeleteHoldController.Action)
    fun cancelDeleteGestures()
}
