package id.warungassistant

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat

class FloatingWindowService : Service() {

    companion object {
        const val ACTION_START_AUTO = "id.warungassistant.ACTION_START_AUTO"
        const val ACTION_STOP_AUTO = "id.warungassistant.ACTION_STOP_AUTO"
        const val ACTION_TOGGLE_AUTO = "id.warungassistant.ACTION_TOGGLE_AUTO"
        const val ACTION_UPDATE_STATUS = "id.warungassistant.ACTION_UPDATE_STATUS"
        const val ACTION_UPDATE_ORDER = "id.warungassistant.ACTION_UPDATE_ORDER"
        const val EXTRA_STATUS = "extra_status"
        const val EXTRA_ORDER = "extra_order"

        @Volatile
        var isAutoEnabled: Boolean = false

        @Volatile
        var isRunning: Boolean = false
    }

    private lateinit var windowManager: WindowManager
    private lateinit var rootView: LinearLayout
    private lateinit var collapsedView: TextView
    private lateinit var expandedPanel: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var orderText: TextView
    private lateinit var toggleBtn: Button

    private var isCollapsed = false

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_UPDATE_STATUS -> {
                    val msg = intent.getStringExtra(EXTRA_STATUS) ?: return
                    statusText.text = "Status: $msg"
                }
                ACTION_UPDATE_ORDER -> {
                    val order = intent.getStringExtra(EXTRA_ORDER) ?: return
                    orderText.text = "Pesanan: $order"
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createFloatingWindow()
        registerStateReceiver()
    }

    private fun registerStateReceiver() {
        val filter = IntentFilter().apply {
            addAction(ACTION_UPDATE_STATUS)
            addAction(ACTION_UPDATE_ORDER)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(stateReceiver, filter)
        }
    }

    private fun createFloatingWindow() {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        rootView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E610161D"))
                cornerRadius = 24f
                setStroke(2, Color.parseColor("#FFD54F"))
            }
            setPadding(20, 16, 20, 16)
        }

        // Header (bisa digeser & di-tap untuk collapse/expand)
        val header = TextView(this).apply {
            text = "🛒 WARUNG ASSISTANT"
            textSize = 12f
            setTextColor(Color.parseColor("#FFD54F"))
            gravity = Gravity.CENTER
            setPadding(8, 4, 8, 8)
            setOnClickListener {
                isCollapsed = !isCollapsed
                applyCollapseState()
            }
        }
        rootView.addView(header)

        // Tampilan mini saat diperkecil
        collapsedView = TextView(this).apply {
            text = "ASSIST"
            textSize = 11f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(8, 4, 8, 4)
            visibility = View.GONE
        }
        rootView.addView(collapsedView)

        // Panel utama saat diperbesar
        expandedPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        statusText = TextView(this).apply {
            text = "Status: Siap"
            textSize = 11f
            setTextColor(Color.parseColor("#80CBC4"))
            setPadding(0, 0, 0, 4)
        }
        expandedPanel.addView(statusText)

        orderText = TextView(this).apply {
            text = "Pesanan: -"
            textSize = 11f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 8)
        }
        expandedPanel.addView(orderText)

        toggleBtn = Button(this).apply {
            text = if (isAutoEnabled) "AUTO: ON" else "AUTO: OFF"
            textSize = 11f
            isAllCaps = false
            setOnClickListener {
                isAutoEnabled = !isAutoEnabled
                text = if (isAutoEnabled) "AUTO: ON" else "AUTO: OFF"
                val action = if (isAutoEnabled) ACTION_TOGGLE_AUTO else ACTION_STOP_AUTO
                sendBroadcast(Intent(action).setPackage(packageName))
                statusText.text = "Status: Auto ${if (isAutoEnabled) "AKTIF" else "MATI"}"
            }
        }
        expandedPanel.addView(toggleBtn)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val startBtn = Button(this).apply {
    text = "Start"
    textSize = 11f
    isAllCaps = false
    setOnClickListener {
    if (!ScreenCaptureService.isRunning) {
        statusText.text = "Status: Screen Capture BELUM aktif! Tekan 5 di Dashboard dulu"
    } else {
        isRunning = true
        sendBroadcast(Intent(ACTION_START_AUTO).setPackage(packageName))
        statusText.text = "Status: Memindai..."
    }
    }

        val stopBtn = Button(this).apply {
            text = "Stop"
            textSize = 11f
            isAllCaps = false
            setOnClickListener {
                isRunning = false
                sendBroadcast(Intent(ACTION_STOP_AUTO).setPackage(packageName))
                statusText.text = "Status: Dihentikan"
            }
        }

        val closeBtn = Button(this).apply {
            text = "X"
            textSize = 11f
            isAllCaps = false
            setOnClickListener {
                stopSelf()
            }
        }

        btnRow.addView(startBtn)
        btnRow.addView(stopBtn)
        btnRow.addView(closeBtn)
        expandedPanel.addView(btnRow)

        rootView.addView(expandedPanel)

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 200
        }

        // Drag untuk menggeser jendela
        val touchListener = object : View.OnTouchListener {
            private var initialX = 0
            private var initialY = 0
            private var initialTouchX = 0f
            private var initialTouchY = 0f

            override fun onTouch(v: View?, event: MotionEvent?): Boolean {
                when (event?.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = params.x
                        initialY = params.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = initialX + (event.rawX - initialTouchX).toInt()
                        params.y = initialY + (event.rawY - initialTouchY).toInt()
                        windowManager.updateViewLayout(rootView, params)
                        return true
                    }
                }
                return false
            }
        }
        header.setOnTouchListener(touchListener)

        windowManager.addView(rootView, params)
    }

    private fun applyCollapseState() {
        if (isCollapsed) {
            expandedPanel.visibility = View.GONE
            collapsedView.visibility = View.VISIBLE
        } else {
            expandedPanel.visibility = View.VISIBLE
            collapsedView.visibility = View.GONE
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            unregisterReceiver(stateReceiver)
        } catch (_: Exception) {
        }
        if (::rootView.isInitialized) {
            try {
                windowManager.removeView(rootView)
            } catch (_: Exception) {
            }
        }
    }
}
