package id.warungassistant

import android.graphics.Color

object AutomationState {

    enum class IndicatorStatus {
        IDLE,        // Abu-abu: tidak aktif
        RUNNING,     // Hijau: berjalan normal
        PROCESSING,  // Kuning: sedang memproses
        ERROR        // Merah: terjadi kesalahan
    }

    @Volatile
    var isAutoEnabled: Boolean = false

    @Volatile
    var isRunning: Boolean = false

    @Volatile
    var statusMessage: String = "Sistem siap"

    @Volatile
    var orderText: String = "-"

    @Volatile
    var indicatorStatus: IndicatorStatus = IndicatorStatus.IDLE

    // Menu fitur modular
    @Volatile
    var orderAnalysisEnabled: Boolean = true

    @Volatile
    var autoGiveItemEnabled: Boolean = true

    @Volatile
    var autoBuyStockEnabled: Boolean = false

    @Volatile
    var stockManagementEnabled: Boolean = true

    // Ingat posisi bola selama aplikasi berjalan
    @Volatile
    var bubbleX: Int = -1

    @Volatile
    var bubbleY: Int = -1

    // Daftar stok modular (tidak mengubah StockItem.kt / StockManager.kt)
    val sharedStockManager = StockManager(
        initialItems = listOf(
            StockItem("Kopi sachet", 5, 3, 10),
            StockItem("Molto", 44, 10, 50),
            StockItem("Mie goreng", 6, 3, 15),
            StockItem("Telur", 3, 5, 20),
            StockItem("Beras", 5, 3, 10),
            StockItem("Air mineral", 21, 5, 30),
            StockItem("Granita Cappucino", 17, 5, 25)
        )
    )

    fun indicatorColor(): Int {
        return when (indicatorStatus) {
            IndicatorStatus.IDLE -> Color.parseColor("#90A4AE")       // Abu-abu
            IndicatorStatus.RUNNING -> Color.parseColor("#00E676")    // Hijau
            IndicatorStatus.PROCESSING -> Color.parseColor("#FFC400") // Kuning
            IndicatorStatus.ERROR -> Color.parseColor("#FF1744")      // Merah
        }
    }

    fun updateStatusFromEngine(message: String) {
        statusMessage = message
        val lower = message.lowercase()
        indicatorStatus = when {
            lower.contains("❌") || lower.contains("gagal") ||
                lower.contains("error") || lower.contains("habis") ||
                lower.contains("belum") -> IndicatorStatus.ERROR

            lower.contains("memindai") || lower.contains("ocr") ||
                lower.contains("tap") || lower.contains("proses") ||
                lower.contains("menunggu") -> IndicatorStatus.PROCESSING

            isAutoEnabled && isRunning -> IndicatorStatus.RUNNING

            else -> IndicatorStatus.IDLE
        }
    }

    fun startAutomation() {
        isAutoEnabled = true
        isRunning = true
        indicatorStatus = IndicatorStatus.PROCESSING
        statusMessage = "Auto Assistant berjalan..."
    }

    fun stopAutomation() {
        isAutoEnabled = false
        isRunning = false
        indicatorStatus = IndicatorStatus.IDLE
        statusMessage = "Auto Assistant dihentikan"
    }
}
