package id.warungassistant

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private val stockManager = StockManager()
    private lateinit var statusText: TextView
    private lateinit var stockText: TextView
    private lateinit var logText: TextView

    private val mediaProjectionManager: MediaProjectionManager by lazy {
        getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    }

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, result.data)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
            logText.text = "Screen Capture dimulai. Izinkan overlay dan aktifkan AUTO di floating window."
            refreshStatus()
        } else {
            logText.text = "Izin MediaProjection dibatalkan oleh pengguna."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        seedInitialStockIfEmpty()
        buildDashboardUi()
        refreshStatus()
    }

    private fun seedInitialStockIfEmpty() {
        if (stockManager.getAll().isEmpty()) {
            val initialItems = listOf(
                StockItem("Kopi sachet", 5, 3, 10),
                StockItem("Molto", 44, 10, 50),
                StockItem("Mie goreng", 6, 3, 15),
                StockItem("Telur", 3, 5, 20),
                StockItem("Beras", 5, 3, 10),
                StockItem("Air mineral", 21, 5, 30)
            )
            initialItems.forEach { stockManager.addItem(it) }
        }
    }

    private fun buildDashboardUi() {
        val scrollView = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
            setBackgroundColor(Color.parseColor("#121212"))
        }
        scrollView.addView(root)

        val title = TextView(this).apply {
            text = "WARUNG LIFE AUTO ASSISTANT"
            textSize = 20f
            setTextColor(Color.parseColor("#FFD54F"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 16)
        }
        root.addView(title)

        val subtitle = TextView(this).apply {
            text = "Dashboard Kontrol & Persediaan Stok"
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 24)
        }
        root.addView(subtitle)

        statusText = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#B0BEC5"))
            setPadding(0, 0, 0, 16)
        }
        root.addView(statusText)

        root.addView(createButton("1. Izinkan Floating Window (Overlay)") {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        })

        root.addView(createButton("2. Buka Pengaturan Accessibility Service") {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            startActivity(intent)
        })

        root.addView(createButton("3. Tampilkan Floating Window") {
            if (!Settings.canDrawOverlays(this)) {
                logText.text = "Izin overlay belum aktif. Tekan tombol 1 terlebih dahulu."
            } else {
                startService(Intent(this, FloatingWindowService::class.java))
                logText.text = "Floating Window dijalankan."
            }
            refreshStatus()
        })

        root.addView(createButton("4. Sembunyikan Floating Window") {
            stopService(Intent(this, FloatingWindowService::class.java))
            logText.text = "Floating Window dihentikan."
            refreshStatus()
        })

        root.addView(createButton("5. Mulai Screen Capture + OCR (MediaProjection)") {
            val captureIntent = mediaProjectionManager.createScreenCaptureIntent()
            projectionLauncher.launch(captureIntent)
        })

        root.addView(createButton("6. Hentikan Screen Capture") {
            stopService(Intent(this, ScreenCaptureService::class.java))
            logText.text = "Screen Capture dihentikan."
            refreshStatus()
        })

        root.addView(createButton("7. Muat Ulang Status Izin & Stok") {
            refreshStatus()
        })

        val stockHeader = TextView(this).apply {
            text = "DAFTAR STOK WARUNG"
            textSize = 16f
            setTextColor(Color.parseColor("#FFD54F"))
            setPadding(0, 24, 0, 8)
        }
        root.addView(stockHeader)

        stockText = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 16)
        }
        root.addView(stockText)

        val logHeader = TextView(this).apply {
            text = "STATUS & LOG SISTEM"
            textSize = 16f
            setTextColor(Color.parseColor("#FFD54F"))
            setPadding(0, 16, 0, 8)
        }
        root.addView(logHeader)

        logText = TextView(this).apply {
            text = "Sistem siap."
            textSize = 13f
            setTextColor(Color.parseColor("#80CBC4"))
            setPadding(0, 0, 0, 24)
        }
        root.addView(logText)

        setContentView(scrollView)
    }

    private fun createButton(label: String, onClick: () -> Unit): Button {
        val btn = Button(this).apply {
            text = label
            textSize = 13f
            isAllCaps = false
            setOnClickListener { onClick() }
        }
        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = 12
        }
        btn.layoutParams = params
        return btn
    }

    private fun refreshStatus() {
        val overlayOk = Settings.canDrawOverlays(this)
        val accessibilityOk = isAccessibilityServiceEnabled()
        val captureRunning = ScreenCaptureService.isRunning
        val autoOn = FloatingWindowService.isAutoEnabled

        statusText.text = buildString {
            append("Izin Floating Window: ")
            append(if (overlayOk) "AKTIF ✅" else "BELUM ❌")
            append("\nIzin Accessibility: ")
            append(if (accessibilityOk) "AKTIF ✅" else "BELUM ❌")
            append("\nScreen Capture/OCR: ")
            append(if (captureRunning) "AKTIF ✅" else "BELUM ❌")
            append("\nMode Auto Tap: ")
            append(if (autoOn) "ON ✅" else "OFF ❌")
        }

        val allItems = stockManager.getAll()
        val restockNeeded = stockManager.itemsNeedingRestock()

        stockText.text = buildString {
            if (allItems.isEmpty()) {
                append("Belum ada data stok.")
            } else {
                allItems.forEach { item ->
                    val flag = if (item.needsRestock) " [PERLU RESTOCK +${item.amountToAdd}]" else ""
                    append("• ${item.name}: ${item.current} (min ${item.minimum}, target ${item.target})$flag\n")
                }
            }
            append("\nTotal item: ${allItems.size} | Perlu restock: ${restockNeeded.size}")
        }
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expectedComponent = "$packageName/id.warungassistant.GameAccessibilityService"
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabledServices.split(":").any { it.equals(expectedComponent, ignoreCase = true) }
    }
}
