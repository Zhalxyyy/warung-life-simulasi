package id.warungassistant

import android.content.Context
import android.graphics.Color

object AutomationState {

    private const val PREFS_NAME = "warung_assistant_prefs"
    private const val KEY_OFFSET_X = "tap_offset_x_dp"
    private const val KEY_OFFSET_Y = "tap_offset_y_dp"

    enum class IndicatorStatus {
        IDLE, RUNNING, PROCESSING, ERROR
    }

    @Volatile var isAutoEnabled: Boolean = false
    @Volatile var isRunning: Boolean = false
    @Volatile var statusMessage: String = "Sistem siap"
    @Volatile var orderText: String = "-"
    @Volatile var indicatorStatus: IndicatorStatus = IndicatorStatus.IDLE

    @Volatile var orderAnalysisEnabled: Boolean = true
    @Volatile var autoGiveItemEnabled: Boolean = true
    @Volatile var autoBuyStockEnabled: Boolean = false
    @Volatile var stockManagementEnabled: Boolean = true

    @Volatile var bubbleX: Int = -1
    @Volatile var bubbleY: Int = -1

    // Kalibrasi tap (dp), tersimpan di SharedPreferences
    @Volatile var tapOffsetXDp: Float = 0f
    @Volatile var tapOffsetYDp: Float = 0f

    val sharedStockManager = StockManager(
        initialItems = listOf(
            StockItem("Mie goreng", 3, 3, 15),
            StockItem("Mie rebus", 12, 3, 15),
            StockItem("Telur", 7, 5, 20),
            StockItem("Beras", 13, 3, 10),
            StockItem("Wipol", 14, 3, 10),
            StockItem("Makanan kucing", 5, 3, 10),
            StockItem("Sunlight", 19, 5, 20),
            StockItem("Rinso", 12, 3, 10),
            StockItem("Molto", 33, 10, 50),
            StockItem("Sayuran", 8, 3, 15),
            StockItem("Obat", 4, 3, 10),
            StockItem("Garam Segitiga Emas", 16, 3, 10),
            StockItem("Galon", 12, 3, 10),
            StockItem("LPG 3 kg", 14, 3, 10),
            StockItem("Gula", 4, 3, 10),
            StockItem("Minyak 1L Segitiga Emas", 5, 3, 10),
            StockItem("Ciki", 8, 3, 15),
            StockItem("Permen", 21, 5, 30),
            StockItem("Biskuit", 3, 3, 10),
            StockItem("Air mineral", 3, 5, 30),
            StockItem("Kopi sachet", 8, 3, 10),
            StockItem("Roti", 3, 3, 10),
            StockItem("Jamu", 7, 3, 10),
            StockItem("Granita Teh Tarik", 2, 3, 10),
            StockItem("Rengginang", 15, 3, 10),
            StockItem("Granita Cappucino", 13, 3, 15),
            StockItem("Minuman energi", 9, 3, 15),
            StockItem("Soda", 5, 3, 15),
            StockItem("Susu kotak", 9, 3, 15)
        )
    )

    fun indicatorColor(): Int {
        return when (indicatorStatus) {
            IndicatorStatus.IDLE -> Color.parseColor("#90A4AE")
            IndicatorStatus.RUNNING -> Color.parseColor("#00E676")
            IndicatorStatus.PROCESSING -> Color.parseColor("#FFC400")
            IndicatorStatus.ERROR -> Color.parseColor("#FF1744")
        }
    }

    fun updateStatusFromEngine(message: String) {
        statusMessage = message
        val lower = message.lowercase()
        indicatorStatus = when {
            lower.contains("❌") ||
                lower.contains("gagal") ||
                lower.contains("error") ||
                lower.contains("habis") ||
                lower.contains("belum aktif") -> IndicatorStatus.ERROR

            lower.contains("memindai") ||
                lower.contains("ocr") ||
                lower.contains("tap") ||
                lower.contains("proses") ||
                lower.contains("menunggu") ||
                lower.contains("belum terlihat") ||
                lower.contains("ambigu") -> IndicatorStatus.PROCESSING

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

    fun loadCalibration(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        tapOffsetXDp = prefs.getFloat(KEY_OFFSET_X, 0f)
        tapOffsetYDp = prefs.getFloat(KEY_OFFSET_Y, 0f)
    }

    fun saveCalibration(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putFloat(KEY_OFFSET_X, tapOffsetXDp)
            .putFloat(KEY_OFFSET_Y, tapOffsetYDp)
            .apply()
    }
}
