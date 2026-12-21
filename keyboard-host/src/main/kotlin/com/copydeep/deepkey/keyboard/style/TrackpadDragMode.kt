package com.copydeep.deepkey.keyboard.style

/**
 * How a drag on the space bar behaves after the long press turns it into a
 * trackpad. Off by default so upstream stepping stays the fallback.
 */
enum class TrackpadDragMode {
    /** Dragging steps the caret left/right, one character at a time. */
    NONE,

    /** Moves the editor's real caret live while the finger drags. */
    DIRECT,

    /** Draws an IME preview cursor and drops it onto the text on release. */
    PREVIEW;

    /** True when the IME takes the drag over instead of stepping the caret. */
    val isActive: Boolean
        get() = this != NONE
}
