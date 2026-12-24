package id.warungassistant

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private val stockManager = StockManager()
    private lateinit var statusText: TextView
    private lateinit var stockText: TextView
    private lateinit var logText: TextView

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

        root.addView(createButton("3. Muat Ulang Status Izin & Stok") {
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
            text = "Sistem siap. Belum ada otomatisasi berjalan."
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

        statusText.text = buildString {
            append("Izin Floating Window: ")
            append(if (overlayOk) "AKTIF ✅" else "BELUM ❌")
            append("\nIzin Accessibility: ")
            append(if (accessibilityOk) "AKTIF ✅" else "BELUM ❌")
            append("\nScreen Capture / OCR: BELUM ❌ (menunggu service)")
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

        logText.text = "Status diperbarui. Overlay=$overlayOk, Accessibility=$accessibilityOk."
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
