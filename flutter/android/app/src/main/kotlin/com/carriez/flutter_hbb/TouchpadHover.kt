package com.carriez.flutter_hbb

import android.os.Build
import android.view.InputDevice
import android.view.MotionEvent

/**
 * Some touchpads, for example the keyboard cover of Lenovo tablets on Android 12, report their
 * pointer stream as SOURCE_MOUSE with TOOL_TYPE_FINGER. Flutter derives the pointer kind from the
 * tool type alone, so such glides reach Dart as touches and the remote cursor does not follow.
 * Glides and drags are rewritten as a mouse here; the touches without a button go to
 * TouchpadGestures.
 */
internal fun normalizeTouchpadHover(event: MotionEvent): MotionEvent? {
    if (event.actionMasked != MotionEvent.ACTION_HOVER_MOVE ||
        event.pointerCount != 1 ||
        !isVirtualTouchpadPointer(event)
    ) return null

    return event.asMouseEvent(event.actionMasked, event.buttonState)
}

/** Scroll wheel events of such a touchpad are rewritten as a mouse wheel, should Android send any. */
internal fun normalizeTouchpadScroll(event: MotionEvent): MotionEvent? {
    if (event.actionMasked != MotionEvent.ACTION_SCROLL || !isVirtualTouchpadPointer(event)) {
        return null
    }
    return event.asMouseEvent(event.actionMasked, event.buttonState)
}

/** True for events of pointer devices that act as a mouse; touchscreens and styluses are not. */
internal fun isMousePointer(event: MotionEvent): Boolean =
    (event.source and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE

/**
 * True for events of a finger that a touchpad typed as SOURCE_MOUSE with TOOL_TYPE_FINGER reports
 * under the pointer, which is what Android makes of a touch on it. Touchscreens and styluses do
 * not have the mouse bit, real mice do not report a finger.
 */
internal fun isVirtualTouchpadPointer(event: MotionEvent): Boolean =
    isMousePointer(event) &&
        event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER &&
        !event.isClassifiedGesture()

/** True when Android already recognises the touch as a system gesture such as a two-finger swipe. */
internal fun MotionEvent.isClassifiedGesture(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
        classification != MotionEvent.CLASSIFICATION_NONE

/** Copy of the event with one pointer that is reported as a mouse instead of a finger. */
internal fun MotionEvent.asMouseEvent(action: Int, buttons: Int): MotionEvent {
    val pointer = MotionEvent.PointerProperties().apply {
        this@asMouseEvent.getPointerProperties(0, this)
        toolType = MotionEvent.TOOL_TYPE_MOUSE
    }
    val coordinates = MotionEvent.PointerCoords().apply {
        this@asMouseEvent.getPointerCoords(0, this)
    }
    return MotionEvent.obtain(
        downTime, eventTime, action, 1,
        arrayOf(pointer), arrayOf(coordinates), metaState, buttons,
        xPrecision, yPrecision, deviceId, edgeFlags, source, flags
    )
}

private var hoverLogCount = 0

/** Debug line for the events this workaround is about, or null for every other event. */
internal fun describeTouchpadEvent(event: MotionEvent): String? {
    if (!isMousePointer(event) || event.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER) return null
    if (event.actionMasked == MotionEvent.ACTION_HOVER_MOVE && ++hoverLogCount % 60 != 0) {
        return null
    }
    val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) event.device?.name else ""
    val classification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) event.classification else 0
    return "action=${MotionEvent.actionToString(event.actionMasked)} " +
        "source=0x${Integer.toHexString(event.source)} " +
        "buttons=0x${Integer.toHexString(event.buttonState)} pointers=${event.pointerCount} " +
        "classification=$classification device=$device"
}
