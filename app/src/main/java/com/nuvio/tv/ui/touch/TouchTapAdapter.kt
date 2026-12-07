package com.nuvio.tv.ui.touch

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.nuvio.tv.BuildConfig
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Game Finder phone/tablet app: lets a finger work the TV screens.
 *
 * The TV buttons and cards (androidx.tv Surface, Card, Button…) only answer the remote's OK
 * button. On a tap this finds the TV control under the finger, gives it the highlight and
 * presses it. Controls that already answer touch (ordinary clickables, text boxes, lists
 * being swiped) are left alone. Does nothing in the TV app.
 */
object TouchTapAdapter {

    /** Width × height (dp) the TV screens are laid out for. */
    private const val TV_WIDTH_DP = 960f
    private const val TV_HEIGHT_DP = 540f

    val enabled: Boolean get() = BuildConfig.IS_PHONE_BUILD

    /** Watches taps in [window] (the app's screen or one of its dialogs). */
    fun install(window: Window) {
        if (!enabled) return
        val current = window.callback ?: return
        if (current is TapWindowCallback) return
        window.callback = TapWindowCallback(current, window)
    }

    /**
     * Scales the screen so the TV layouts fit a phone or tablet in landscape: the screen is
     * treated as at least 960 × 540 dp, the size the TV screens are drawn for.
     */
    fun adjustConfiguration(base: Context, config: Configuration): Configuration {
        if (!enabled) return config
        val metrics: DisplayMetrics = base.resources.displayMetrics
        val longPx = max(metrics.widthPixels, metrics.heightPixels).toFloat()
        val shortPx = min(metrics.widthPixels, metrics.heightPixels).toFloat()
        if (longPx <= 0f || shortPx <= 0f) return config
        val density = min(longPx / TV_WIDTH_DP, shortPx / TV_HEIGHT_DP).coerceAtLeast(0.75f)
        config.densityDpi = (density * DisplayMetrics.DENSITY_DEFAULT).roundToInt()
        config.screenWidthDp = (longPx / density).toInt()
        config.screenHeightDp = (shortPx / density).toInt()
        config.smallestScreenWidthDp = config.screenHeightDp
        return config
    }

    /** Presses the remote's OK button on the app's screen (for screens that act on OK). */
    fun pressOk(view: View) {
        val activity = view.context.findActivity() ?: return
        view.post {
            val now = SystemClock.uptimeMillis()
            activity.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0))
            activity.dispatchKeyEvent(KeyEvent(now, now + 40, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0))
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}

private class TapWindowCallback(
    private val base: Window.Callback,
    private val window: Window
) : Window.Callback by base {

    private val slop = ViewConfiguration.get(window.context).scaledTouchSlop.toFloat()
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var moved = false
    private var multiTouch = false

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val handled = base.dispatchTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y; downTime = event.eventTime
                moved = false; multiTouch = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> multiTouch = true
            MotionEvent.ACTION_MOVE ->
                if (!moved && hypot(event.x - downX, event.y - downY) > slop) moved = true
            MotionEvent.ACTION_UP -> if (!moved && !multiTouch) {
                val longPress = event.eventTime - downTime >= ViewConfiguration.getLongPressTimeout()
                runCatching { onTap(event.x, event.y, longPress) }
            }
        }
        return handled
    }

    private fun onTap(x: Float, y: Float, longPress: Boolean) {
        val root = composeRootAt(window.decorView, x, y) ?: return
        val node = findTarget(root.semanticsOwner.unmergedRootSemanticsNode, Offset(x, y)) ?: return
        if (answersTouchItself(node)) return
        val view = root.view
        if (!view.isFocusableInTouchMode) view.isFocusableInTouchMode = true
        val config = node.config
        config.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke()
        view.post {
            if (longPress) {
                val long = config.getOrNull(SemanticsActions.OnLongClick)?.action
                if (long != null) { long(); return@post }
            }
            val click = config.getOrNull(SemanticsActions.OnClick)?.action
            if (click != null) {
                click()
            } else {
                // A control that only listens for the remote's OK button.
                val now = SystemClock.uptimeMillis()
                base.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0))
                base.dispatchKeyEvent(KeyEvent(now, now + 40, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0))
            }
        }
    }

    /** The Compose screen under the finger (the top one if several overlap). */
    private fun composeRootAt(view: View, x: Float, y: Float): ViewRootForTest? {
        var found: ViewRootForTest? = null
        fun walk(v: View) {
            if (v.visibility != View.VISIBLE) return
            if (v is ViewRootForTest) {
                val loc = IntArray(2)
                v.getLocationInWindow(loc)
                if (x >= loc[0] && x < loc[0] + v.width && y >= loc[1] && y < loc[1] + v.height) found = v
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(view)
        return found
    }

    /** The top-most control under the finger that can be highlighted or pressed. */
    private fun findTarget(node: SemanticsNode, point: Offset): SemanticsNode? {
        val children = node.children
        for (i in children.indices.reversed()) {
            findTarget(children[i], point)?.let { return it }
        }
        return if (isActionable(node) && node.boundsInWindow.contains(point)) node else null
    }

    private fun isActionable(node: SemanticsNode): Boolean {
        val config = node.config
        if (config.contains(SemanticsProperties.Disabled)) return false
        return config.contains(SemanticsActions.OnClick) || config.contains(SemanticsActions.RequestFocus)
    }

    /** Ordinary Compose clickables, text boxes and gesture areas already answer a tap. */
    private fun answersTouchItself(node: SemanticsNode): Boolean {
        if (node.config.contains(SemanticsActions.SetText)) return true
        return node.layoutInfo.getModifierInfo().any { info ->
            val name = info.modifier::class.java.name
            name.contains("SuspendPointerInput") ||
                name.contains("PointerInteropFilter") ||
                (name.startsWith("androidx.compose.foundation") &&
                    (name.contains("Clickable") || name.contains("Selectable") || name.contains("Toggleable")))
        }
    }
}
