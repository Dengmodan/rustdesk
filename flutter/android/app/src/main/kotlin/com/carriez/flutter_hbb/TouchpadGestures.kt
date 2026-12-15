package com.carriez.flutter_hbb

import android.content.Context
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlin.math.abs

/**
 * Touches on such a touchpad that do not press its button never become mouse events. Android makes
 * a virtual finger of them at the pointer position instead (TouchInputMapper, pointer gestures).
 * Measured on the Lenovo TouchPad for Tab P11 Pro 2nd: a one-finger tap is DOWN and UP of it, UP
 * following DOWN by about 45 ms; a tap with two or three fingers is DOWN and UP without moving,
 * 70 to 95 ms apart; a two-finger scroll is DOWN, MOVE and UP of it; a pinch moves two of them;
 * three fingers that move are taken by the system and do not arrive at all. Flutter would take
 * all of these for touches on the screen, so they are turned into mouse events here: tap -> left
 * click, tap with two or three fingers -> right click, the same with Ctrl held -> middle click,
 * two-finger scroll -> wheel. The rest is dropped.
 */
internal class TouchpadGestures(context: Context) {
    private enum class Stream { NONE, PRESSED, SCROLL, SEVERAL }

    private val stepY = SCROLL_STEP_DP * context.resources.displayMetrics.density
    private val stepX = stepY / HORIZONTAL_TRAVEL_SCALE

    private var stream = Stream.NONE
    private var deviceId = -1
    private var downTime = 0L
    private var time = 0L
    private var metaState = 0
    private var x = 0f
    private var y = 0f
    private var startX = 0f
    private var startY = 0f
    private var travelX = 0f
    private var travelY = 0f
    private var stepsV = 0
    private var stepsH = 0

    /**
     * Takes [event] when it belongs to a button-free stream of the touchpad. [touch] and [motion]
     * deliver the mouse events made from the stream; they must not keep what they get, because
     * each event is recycled right after it is delivered.
     */
    fun handle(
        event: MotionEvent,
        touch: (MotionEvent) -> Boolean,
        motion: (MotionEvent) -> Boolean,
    ): Boolean {
        if (stream == Stream.NONE) {
            if (event.actionMasked != MotionEvent.ACTION_DOWN || event.buttonState != 0 ||
                !isVirtualTouchpadPointer(event)
            ) return false
            stream = Stream.PRESSED
            deviceId = event.deviceId
            downTime = event.eventTime
            time = event.eventTime
            metaState = event.metaState
            x = event.x
            y = event.y
            startX = event.x
            startY = event.y
            travelX = 0f
            travelY = 0f
            stepsV = 0
            stepsH = 0
            return true
        }
        if (event.deviceId != deviceId) return false
        time = event.eventTime
        metaState = event.metaState
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_POINTER_DOWN ->
                if (event.pointerCount == 1 && stream != Stream.SEVERAL) {
                    stream = Stream.SCROLL
                    scroll(event, motion)
                } else {
                    // A pinch moves two virtual fingers; nothing is made of it.
                    stream = Stream.SEVERAL
                }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // A press that ended because the button went down reports that button here and
                // is left to the press handling.
                if (event.actionMasked == MotionEvent.ACTION_UP &&
                    stream == Stream.PRESSED && event.buttonState == 0
                ) {
                    tap(event, touch)
                } else if (stream == Stream.SCROLL) {
                    Log.d(
                        logTag,
                        "touchpad: scroll $stepsV vertical, $stepsH horizontal step(s) for " +
                            "${(x - startX).toInt()}, ${(y - startY).toInt()} px"
                    )
                }
                stream = Stream.NONE
            }
        }
        return true
    }

    /** One wheel step per step of travel, on the axis that travelled more. */
    private fun scroll(event: MotionEvent, motion: (MotionEvent) -> Boolean) {
        // A swipe of the same length moves the pointer far fewer pixels sideways than up and
        // down on this touchpad, so sideways travel is counted HORIZONTAL_TRAVEL_SCALE times.
        travelX += HORIZONTAL_TRAVEL_SCALE * (event.x - x)
        travelY += event.y - y
        x = event.x
        y = event.y
        while (true) {
            val alongX = abs(travelX) / stepX >= abs(travelY) / stepY
            val (travel, step) = if (alongX) travelX to stepX else travelY to stepY
            if (abs(travel) < step) return
            // Fingers going down or left show what is below or to the right, as a finger
            // dragged over the screen would; the wheel reports the opposite direction.
            val direction = travel.compareTo(0f)
            if (alongX) {
                travelX -= direction * step
                travelY = 0f
                stepsH += direction
                motion(mouseEvent(MotionEvent.ACTION_SCROLL, 0, 0f, -direction.toFloat()))
            } else {
                travelY -= direction * step
                travelX = 0f
                stepsV += direction
                motion(mouseEvent(MotionEvent.ACTION_SCROLL, 0, direction.toFloat(), 0f))
            }
        }
    }

    /**
     * A tap lifts before the pointer moves. One finger is reported as UP about 45 ms after DOWN;
     * two or three fingers only when they lift, which takes longer. Fingers that rest longer
     * than a tap are not a tap.
     */
    private fun tap(event: MotionEvent, touch: (MotionEvent) -> Boolean) {
        val held = event.eventTime - downTime
        val buttons = when {
            held <= ONE_FINGER_TAP_MAX_MS -> MotionEvent.BUTTON_PRIMARY
            held > TAP_MAX_MS -> return
            event.metaState and KeyEvent.META_CTRL_ON != 0 -> MotionEvent.BUTTON_TERTIARY
            else -> MotionEvent.BUTTON_SECONDARY
        }
        Log.d(logTag, "touchpad: tap held ${held} ms -> button $buttons")
        touch(mouseEvent(MotionEvent.ACTION_DOWN, buttons, 0f, 0f))
        touch(mouseEvent(MotionEvent.ACTION_UP, 0, 0f, 0f))
    }

    /** Mouse event with one pointer at the position last seen on the touchpad. */
    private fun mouseEvent(
        action: Int,
        buttons: Int,
        vscroll: Float,
        hscroll: Float,
    ): MotionEvent {
        val pointer = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_MOUSE
        }
        val coordinates = MotionEvent.PointerCoords().apply {
            x = this@TouchpadGestures.x
            y = this@TouchpadGestures.y
            setAxisValue(MotionEvent.AXIS_VSCROLL, vscroll)
            setAxisValue(MotionEvent.AXIS_HSCROLL, hscroll)
        }
        return MotionEvent.obtain(
            time, time, action, 1,
            arrayOf(pointer), arrayOf(coordinates), metaState, buttons,
            0f, 0f, deviceId, 0, InputDevice.SOURCE_MOUSE, 0
        )
    }

    private companion object {
        const val logTag = "mMainActivity"

        /** Finger travel, in dp, that makes one wheel step of a two-finger scroll up or down. */
        const val SCROLL_STEP_DP = 56f

        /**
         * The same swipe moves the pointer about 2.8 times fewer pixels sideways than up and
         * down (one whole swipe covers 80 percent of the screen in either direction).
         */
        const val HORIZONTAL_TRAVEL_SCALE = 2.8f

        const val ONE_FINGER_TAP_MAX_MS = 58L
        const val TAP_MAX_MS = 250L
    }
}
