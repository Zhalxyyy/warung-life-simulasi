package id.warungassistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.os.Build
import android.view.accessibility.AccessibilityEvent

class GameAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: GameAccessibilityService? = null
            private set

        fun isServiceReady(): Boolean = instance != null

        /**
         * Titik tap aman pada koordinat (x, y).
         * Mengembalikan false jika service belum aktif atau gesture masih berjalan.
         */
        fun performSafeTap(
            x: Float,
            y: Float,
            durationMs: Long = 70L,
            onResult: ((Boolean) -> Unit)? = null
        ): Boolean {
            val service = instance ?: run {
                onResult?.invoke(false)
                return false
            }
            return service.tapInternal(x, y, durationMs, onResult)
        }
    }

    @Volatile
    private var isGestureInProgress: Boolean = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        broadcastStatus("Accessibility Aktif ✅")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Belum digunakan untuk pembacaan event; OCR layar dilakukan via MediaProjection
    }

    override fun onInterrupt() {
        isGestureInProgress = false
        broadcastStatus("Accessibility Terinterupsi ⚠️")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        isGestureInProgress = false
        broadcastStatus("Accessibility Nonaktif ❌")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        isGestureInProgress = false
        super.onDestroy()
    }

    private fun tapInternal(
        x: Float,
        y: Float,
        durationMs: Long,
        onResult: ((Boolean) -> Unit)?
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            onResult?.invoke(false)
            return false
        }

        if (isGestureInProgress) {
            onResult?.invoke(false)
            return false
        }

        isGestureInProgress = true
        val safeX = if (x < 1f) 1f else x
        val safeY = if (y < 1f) 1f else y

        val path = Path().apply {
            moveTo(safeX, safeY)
        }

        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder()
            .addStroke(stroke)
            .build()

        val dispatched = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    isGestureInProgress = false
                    broadcastStatus("Tap selesai di (${safeX.toInt()}, ${safeY.toInt()})")
                    onResult?.invoke(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    isGestureInProgress = false
                    broadcastStatus("Tap dibatalkan ⚠️")
                    onResult?.invoke(false)
                }
            },
            null
        )

        if (!dispatched) {
            isGestureInProgress = false
            onResult?.invoke(false)
        }
        return dispatched
    }

    private fun broadcastStatus(message: String) {
        val intent = Intent(FloatingWindowService.ACTION_UPDATE_STATUS).apply {
            setPackage(packageName)
            putExtra(FloatingWindowService.EXTRA_STATUS, message)
        }
        sendBroadcast(intent)
    }
}
