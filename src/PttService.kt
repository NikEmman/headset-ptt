package local.headsetptt

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
import android.graphics.Rect
import android.media.AudioManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

private const val TAG = "HeadsetPtt"
private const val CLAUDE = "com.anthropic.claude"
private const val BUTTON_LABEL = "Push to talk"
private const val DEBOUNCE_MS = 150L
private const val SEGMENT_MS = 200L
private const val MAX_HOLD_MS = 3 * 60_000L

/** Μετατρέπει τα πατήματα του κουμπιού των ακουστικών σε εικονικό κράτημα του Push to talk. */
class PttService : AccessibilityService() {
    companion object {
        @Volatile var running = false
            private set
    }

    private var holding = false
    private var releaseRequested = false
    private var holdStartedAt = 0L
    private var lastPressAt = -DEBOUNCE_MS
    private var consumeUp = false
    private var x = 0f
    private var y = 0f

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_HEADSET_PLUG ->
                    if (intent.getIntExtra("state", 0) == 0) release("headset unplugged")
                Intent.ACTION_SCREEN_OFF -> release("screen off")
            }
        }
    }

    override fun onServiceConnected() {
        registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_HEADSET_PLUG)
            addAction(Intent.ACTION_SCREEN_OFF)
        })
        running = true
        Log.i(TAG, "connected")
    }

    override fun onDestroy() {
        if (running) unregisterReceiver(receiver)
        running = false
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {}

    override fun onInterrupt() = release("interrupted")

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_HEADSETHOOK &&
            event.keyCode != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) return false

        // Το UP ακολουθεί πάντα την τύχη του DOWN, ώστε το σύστημα να μη δει μισό πάτημα.
        if (event.action != KeyEvent.ACTION_DOWN) return consumeUp
        if (event.repeatCount > 0) return consumeUp
        // Η δεύτερη επαφή του ίδιου πατήματος έχει την ίδια τύχη με την πρώτη.
        val bounce = event.eventTime - lastPressAt < DEBOUNCE_MS
        lastPressAt = event.eventTime
        if (!bounce) consumeUp = handlePress()
        Log.i(TAG, "press bounce=$bounce consumed=$consumeUp")
        return consumeUp
    }

    private fun handlePress(): Boolean {
        if (holding) {
            release("button")
            return true
        }
        val mode = getSystemService(AudioManager::class.java).mode
        if (mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_CALL) return false
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() != CLAUDE) return false
        val button = findButton(root) ?: return false
        startHold(Rect().also(button::getBoundsInScreen))
        return true
    }

    private fun findButton(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isClickable && node.isVisibleToUser &&
            node.contentDescription?.toString() == BUTTON_LABEL) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findButton(child)?.let { return it }
        }
        return null
    }

    private fun startHold(bounds: Rect) {
        x = bounds.exactCenterX()
        y = bounds.exactCenterY()
        holding = true
        releaseRequested = false
        holdStartedAt = SystemClock.uptimeMillis()
        Log.i(TAG, "hold start")
        send(StrokeDescription(nextPath(), 0, SEGMENT_MS, true))
        vibrate(40)
    }

    /**
     * Πηγαινοέρχεται κατά ένα pixel. Το Android 11 ακυρώνει τη συνέχεια αν το κομμάτι έχει
     * μηδενικό μήκος ή δεν αρχίζει ακριβώς εκεί που τελείωσε το προηγούμενο.
     */
    private var step = 1f
    private fun nextPath() = Path().apply {
        moveTo(x, y)
        x += step
        step = -step
        lineTo(x, y)
    }

    private fun release(reason: String) {
        if (!holding || releaseRequested) return
        Log.i(TAG, "release: $reason")
        releaseRequested = true
    }

    /** Στέλνει ένα κομμάτι του κρατήματος και, μόλις τελειώσει, το συνεχίζει ή το αφήνει. */
    private fun send(stroke: StrokeDescription) {
        val sent = dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(),
            object : GestureResultCallback() {
                override fun onCompleted(gesture: GestureDescription) {
                    if (!stroke.willContinue()) return finish("sent")
                    if (SystemClock.uptimeMillis() - holdStartedAt > MAX_HOLD_MS) release("time limit")
                    if (rootInActiveWindow?.packageName?.toString().let { it != null && it != CLAUDE }) {
                        release("left Claude")
                    }
                    send(stroke.continueStroke(nextPath(), 0, if (releaseRequested) 20 else SEGMENT_MS, !releaseRequested))
                }

                override fun onCancelled(gesture: GestureDescription) = finish("cancelled")
            },
            null,
        )
        if (!sent) finish("dispatch failed")
    }

    private fun finish(result: String) {
        Log.i(TAG, "hold end: $result after ${SystemClock.uptimeMillis() - holdStartedAt} ms")
        holding = false
        releaseRequested = false
        vibrate(120)
    }

    private fun vibrate(ms: Long) {
        getSystemService(Vibrator::class.java)
            .vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
    }
}
