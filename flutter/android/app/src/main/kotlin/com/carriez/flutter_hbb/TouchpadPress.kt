package com.carriez.flutter_hbb

import android.view.MotionEvent

/** Device of the press that was rewritten last, or -1 while none is active. Main thread only. */
private var pressedDeviceId = -1

/**
 * Button presses of a touchpad whose pointer stream is typed as a finger (see
 * [normalizeTouchpadHover]) are rewritten as mouse buttons too, so that clicks and drags reach the
 * peer instead of being treated as a finger tap on the screen.
 */
internal fun normalizeTouchpadPress(event: MotionEvent): MotionEvent? {
    if (!isMousePointer(event) ||
        event.pointerCount != 1 ||
        event.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER ||
        event.isClassifiedGesture()
    ) return null

    val action = when (event.actionMasked) {
        // Only a stream with a button held is a press; button-free finger streams stay touches.
        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
            if (event.buttonState != 0) event.actionMasked else return null
        MotionEvent.ACTION_UP ->
            if (pressedDeviceId == event.deviceId) MotionEvent.ACTION_UP else return null
        // Release the remote button if Android interrupts the drag.
        MotionEvent.ACTION_CANCEL -> MotionEvent.ACTION_UP
        else -> return null
    }
    val buttons = if (action == MotionEvent.ACTION_UP) 0 else event.buttonState
    if (event.actionMasked == MotionEvent.ACTION_DOWN) pressedDeviceId = event.deviceId
    if (action == MotionEvent.ACTION_UP) pressedDeviceId = -1
    return event.asMouseEvent(action, buttons)
}
