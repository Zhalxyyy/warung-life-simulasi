package id.warungassistant

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

class FloatingWindowService : Service() {

    companion object {
        const val ACTION_START_AUTO = "id.warungassistant.ACTION_START_AUTO"
        const val ACTION_STOP_AUTO = "id.warungassistant.ACTION_STOP_AUTO"
        const val ACTION_TOGGLE_AUTO = "id.warungassistant.ACTION_TOGGLE_AUTO"
        const val ACTION_UPDATE_STATUS = "id.warungassistant.ACTION_UPDATE_STATUS"
        const val ACTION_UPDATE_ORDER = "id.warungassistant.ACTION_UPDATE_ORDER"
        const val EXTRA_STATUS = "extra_status"
        const val EXTRA_ORDER = "extra_order"

        var isAutoEnabled: Boolean
            get() = AutomationState.isAutoEnabled
            set(value) { AutomationState.isAutoEnabled = value }

        var isRunning: Boolean
            get() = AutomationState.isRunning
            set(value) { AutomationState.isRunning = value }
    }

    private lateinit var windowManager: WindowManager
    private lateinit var rootView: LinearLayout
    private lateinit var bubbleContainer: FrameLayout
    private lateinit var bubbleCircle: TextView
    private lateinit var statusDot: View
    private lateinit var panelContainer: LinearLayout

    private lateinit var statusText: TextView
    private lateinit var orderText: TextView
    private lateinit var featureSummaryText: TextView
    private lateinit var toggleAnalysisBtn: Button
    private lateinit var toggleGiveBtn: Button
    private lateinit var toggleBuyBtn: Button
    private lateinit var toggleStockBtn: Button
    private lateinit var calibrationText: TextView
    private lateinit var extraInfoText: TextView

    private var isPanelOpen = false
    private var showExtraInfo = false

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_UPDATE_STATUS -> {
                    val msg = intent.getStringExtra(EXTRA_STATUS) ?: return
                    AutomationState.updateStatusFromEngine(msg)
                    refreshUi()
                }
                ACTION_UPDATE_ORDER -> {
                    val order = intent.getStringExtra(EXTRA_ORDER) ?: return
                    AutomationState.orderText = order
                    refreshUi()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AutomationState.loadCalibration(this)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createFloatingAssistantBall()
        registerStateReceiver()
        refreshUi()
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

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun createFloatingAssistantBall() {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        rootView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        bubbleContainer = FrameLayout(this).apply {
            val size = dp(56)
            layoutParams = LinearLayout.LayoutParams(size, size)
        }

        bubbleCircle = TextView(this).apply {
            text = "🤖"
            textSize = 19f
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        bubbleContainer.addView(bubbleCircle)

        statusDot = View(this).apply {
            val dotSize = dp(14)
            val lp = FrameLayout.LayoutParams(dotSize, dotSize).apply {
                gravity = Gravity.TOP or Gravity.END
            }
            layoutParams = lp
        }
        bubbleContainer.addView(statusDot)

        rootView.addView(bubbleContainer)

        panelContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#D90D1117"))
                setStroke(dp(1), Color.parseColor("#55FFD54F"))
            }
            setPadding(dp(12), dp(8), dp(12), dp(8))
            visibility = View.GONE
            alpha = 0f
            layoutParams = LinearLayout.LayoutParams(dp(232), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
        }

        val header = TextView(this).apply {
            text = "WARUNG ASSISTANT"
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#FFD54F"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(4))
        }
        panelContainer.addView(header)

        statusText = TextView(this).apply {
            textSize = 10.5f
            setTextColor(Color.parseColor("#80CBC4"))
            setPadding(0, 0, 0, dp(2))
        }
        panelContainer.addView(statusText)

        orderText = TextView(this).apply {
            textSize = 10.5f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(2))
        }
        panelContainer.addView(orderText)

        featureSummaryText = TextView(this).apply {
            textSize = 9.5f
            setTextColor(Color.parseColor("#B0BEC5"))
            setPadding(0, 0, 0, dp(4))
        }
        panelContainer.addView(featureSummaryText)

        val mainBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val startBtn = Button(this).apply {
            text = "▶ START"
            textSize = 10f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#1B5E20"))
                setStroke(dp(1), Color.parseColor("#69F0AE"))
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                marginEnd = dp(4)
            }
            setOnClickListener {
                AutomationState.startAutomation()
                sendBroadcast(Intent(ACTION_START_AUTO).setPackage(packageName))
                refreshUi()
            }
        }

        val stopBtn = Button(this).apply {
            text = "■ STOP"
            textSize = 10f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#B71C1C"))
                setStroke(dp(1), Color.parseColor("#FF5252"))
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                marginStart = dp(4)
            }
            setOnClickListener {
                AutomationState.stopAutomation()
                sendBroadcast(Intent(ACTION_STOP_AUTO).setPackage(packageName))
                refreshUi()
            }
        }

        mainBtnRow.addView(startBtn)
        mainBtnRow.addView(stopBtn)
        panelContainer.addView(mainBtnRow)

        toggleAnalysisBtn = createFeatureButton("Analisis Pesanan: ON") {
            AutomationState.orderAnalysisEnabled = !AutomationState.orderAnalysisEnabled
            refreshUi()
        }
        panelContainer.addView(toggleAnalysisBtn)

        toggleGiveBtn = createFeatureButton("Auto Pemberian Barang: ON") {
            AutomationState.autoGiveItemEnabled = !AutomationState.autoGiveItemEnabled
            refreshUi()
        }
        panelContainer.addView(toggleGiveBtn)

        toggleBuyBtn = createFeatureButton("Auto Pembelian Stok: OFF") {
            AutomationState.autoBuyStockEnabled = !AutomationState.autoBuyStockEnabled
            refreshUi()
        }
        panelContainer.addView(toggleBuyBtn)

        toggleStockBtn = createFeatureButton("Pengelolaan Stok: ON") {
            AutomationState.stockManagementEnabled = !AutomationState.stockManagementEnabled
            refreshUi()
        }
        panelContainer.addView(toggleStockBtn)

        // ===== KALIBRASI TAP =====
        calibrationText = TextView(this).apply {
            textSize = 9.5f
            setTextColor(Color.parseColor("#FFE082"))
            setPadding(dp(2), dp(4), dp(2), dp(2))
        }
        panelContainer.addView(calibrationText)

        val calRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        fun addCalButton(label: String, onClick: () -> Unit) {
            val b = Button(this).apply {
                text = label
                textSize = 9f
                isAllCaps = false
                setPadding(0, 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(0, dp(28), 1f).apply {
                    marginEnd = dp(2)
                }
                setOnClickListener { onClick() }
            }
            calRow.addView(b)
        }

        addCalButton("X-") {
            AutomationState.tapOffsetXDp -= 1.5f
            AutomationState.saveCalibration(this)
            refreshUi()
        }
        addCalButton("X+") {
            AutomationState.tapOffsetXDp += 1.5f
            AutomationState.saveCalibration(this)
            refreshUi()
        }
        addCalButton("Y-") {
            AutomationState.tapOffsetYDp -= 1.5f
            AutomationState.saveCalibration(this)
            refreshUi()
        }
        addCalButton("Y+") {
            AutomationState.tapOffsetYDp += 1.5f
            AutomationState.saveCalibration(this)
            refreshUi()
        }
        addCalButton("RST") {
            AutomationState.tapOffsetXDp = 0f
            AutomationState.tapOffsetYDp = 0f
            AutomationState.saveCalibration(this)
            refreshUi()
        }

        panelContainer.addView(calRow)

        val infoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }

        val activityBtn = Button(this).apply {
            text = "Status Aktivitas"
            textSize = 9f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, dp(30), 1f).apply {
                marginEnd = dp(2)
            }
            setOnClickListener {
                showExtraInfo = !showExtraInfo
                refreshUi()
            }
        }

        val settingsBtn = Button(this).apply {
            text = "Pengaturan"
            textSize = 9f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, dp(30), 1f).apply {
                marginStart = dp(2)
            }
            setOnClickListener {
                showExtraInfo = !showExtraInfo
                refreshUi()
            }
        }

        infoRow.addView(activityBtn)
        infoRow.addView(settingsBtn)
        panelContainer.addView(infoRow)

        extraInfoText = TextView(this).apply {
            textSize = 9.5f
            setTextColor(Color.parseColor("#CFD8DC"))
            setPadding(dp(2), dp(4), dp(2), 0)
            visibility = View.GONE
        }
        panelContainer.addView(extraInfoText)

        rootView.addView(panelContainer)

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
            x = if (AutomationState.bubbleX >= 0) AutomationState.bubbleX else dp(16)
            y = if (AutomationState.bubbleY >= 0) AutomationState.bubbleY else dp(150)
        }

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop

        bubbleContainer.setOnTouchListener(object : View.OnTouchListener {
            private var initialX = 0
            private var initialY = 0
            private var initialTouchX = 0f
            private var initialTouchY = 0f
            private var downTime = 0L
            private var isDragging = false

            override fun onTouch(v: View?, event: MotionEvent?): Boolean {
                when (event?.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = params.x
                        initialY = params.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        downTime = SystemClock.uptimeMillis()
                        isDragging = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - initialTouchX
                        val dy = event.rawY - initialTouchY
                        if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                            isDragging = true
                        }
                        if (isDragging) {
                            params.x = initialX + dx.toInt()
                            params.y = initialY + dy.toInt()
                            AutomationState.bubbleX = params.x
                            AutomationState.bubbleY = params.y
                            windowManager.updateViewLayout(rootView, params)
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        val duration = SystemClock.uptimeMillis() - downTime
                        if (!isDragging && duration < 320L) {
                            togglePanel()
                        }
                        return true
                    }
                }
                return false
            }
        })

        windowManager.addView(rootView, params)
    }

    private fun createFeatureButton(label: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 9f
            isAllCaps = false
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(29)
            ).apply {
                topMargin = dp(3)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun togglePanel() {
        isPanelOpen = !isPanelOpen
        if (isPanelOpen) {
            panelContainer.visibility = View.VISIBLE
            panelContainer.alpha = 0f
            panelContainer.scaleX = 0.88f
            panelContainer.scaleY = 0.88f
            panelContainer.translationY = -dp(10).toFloat()
            panelContainer.animate()
                .alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                .setDuration(200L).start()
        } else {
            panelContainer.animate()
                .alpha(0f).scaleX(0.88f).scaleY(0.88f)
                .translationY(-dp(10).toFloat())
                .setDuration(160L)
                .withEndAction { panelContainer.visibility = View.GONE }
                .start()
        }
    }

    private fun refreshUi() {
        val color = AutomationState.indicatorColor()

        bubbleCircle.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#E60D1117"))
            setStroke(dp(2), color)
        }

        statusDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(dp(1), Color.parseColor("#0D1117"))
        }

        statusText.text = "Status: ${AutomationState.statusMessage}"
        orderText.text = "Pesanan: ${AutomationState.orderText}"

        val restockCount = AutomationState.sharedStockManager.itemsNeedingRestock().size
        featureSummaryText.text =
            "Indikator: ${AutomationState.indicatorStatus.name} | Restock: $restockCount"

        toggleAnalysisBtn.text =
            "Analisis Pesanan: ${if (AutomationState.orderAnalysisEnabled) "ON" else "OFF"}"
        toggleGiveBtn.text =
            "Auto Pemberian Barang: ${if (AutomationState.autoGiveItemEnabled) "ON" else "OFF"}"
        toggleBuyBtn.text =
            "Auto Pembelian Stok: ${if (AutomationState.autoBuyStockEnabled) "ON" else "OFF"}"
        toggleStockBtn.text =
            "Pengelolaan Stok: ${if (AutomationState.stockManagementEnabled) "ON" else "OFF"}"

        calibrationText.text =
            "Kalibrasi Tap: X=${"%.1f".format(AutomationState.tapOffsetXDp)}dp  Y=${"%.1f".format(AutomationState.tapOffsetYDp)}dp"

        if (showExtraInfo) {
            val restockList = AutomationState.sharedStockManager.itemsNeedingRestock()
            val stockSummary = if (restockList.isEmpty()) {
                "Semua stok aman."
            } else {
                val top = restockList.take(5).joinToString("\n") {
                    "• ${it.name}: ${it.current}/${it.minimum} (+${it.amountToAdd})"
                }
                val more = if (restockList.size > 5) "\n... +${restockList.size - 5} item lain" else ""
                top + more
            }
            extraInfoText.visibility = View.VISIBLE
            extraInfoText.text =
                "Aktivitas: ${if (AutomationState.isRunning) "BERJALAN" else "BERHENTI"}\n" +
                    "Pengaturan: X/Y di atas untuk geser titik tap. RST = reset.\n" +
                    "Ringkasan Stok:\n$stockSummary"
        } else {
            extraInfoText.visibility = View.GONE
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(stateReceiver) } catch (_: Exception) {}
        if (::rootView.isInitialized) {
            try { windowManager.removeView(rootView) } catch (_: Exception) {}
        }
    }
}
