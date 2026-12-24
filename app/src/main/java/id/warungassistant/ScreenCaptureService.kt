package id.warungassistant

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class ScreenCaptureService : Service() {

    companion object {
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        private const val CHANNEL_ID = "warung_capture_channel"
        private const val NOTIFICATION_ID = 1001

        @Volatile
        var isRunning: Boolean = false
            private set
    }

    private data class OrderEntry(
        val itemName: String,
        val current: Int,
        val needed: Int,
        val raw: String
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var screenWidth = 720
    private var screenHeight = 1280
    private var screenDensity = 320

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    private val stockManager = StockManager(
        initialItems = listOf(
            StockItem("Kopi sachet", 5, 3, 10),
            StockItem("Molto", 44, 10, 50),
            StockItem("Mie goreng", 6, 3, 15),
            StockItem("Telur", 3, 5, 20),
            StockItem("Beras", 5, 3, 10),
            StockItem("Air mineral", 21, 5, 30)
        )
    )

    private val gameItems = listOf(
        "Kopi sachet", "Molto", "Mie goreng", "Mie rebus", "Telur", "Beras",
        "Wipol", "Makanan kucing", "Sunlight", "Rinso", "Sayuran", "Obat",
        "Garam Segitiga Emas", "Galon", "Ciki", "Permen", "Biskuit",
        "Air mineral", "Roti", "Jamu", "Granita Teh Tarik", "Rengginang",
        "Granita Cappucino", "Minuman energi"
    )

    private val orderRegex = Regex("""^(.+?)\s+(\d+)\s*/\s*(\d+)$""")

    private var isProcessingFrame = false
    private var lastTapTime = 0L
    private var lastTappedItem = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createNotificationChannel()
        startForegroundCompat()

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            broadcastStatus("MediaProjection gagal dimulai ❌")
            stopSelf()
            return START_NOT_STICKY
        }

        if (!isRunning) {
            isRunning = true
            initScreenMetrics()
            startProjection(resultCode, resultData)
            startScanLoop()
        }

        return START_STICKY
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Warung Auto Assistant Capture",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun startForegroundCompat() {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val pendingIntent = if (launchIntent != null) {
            PendingIntent.getActivity(
                this,
                0,
                launchIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        } else null

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Warung Life Auto Assistant")
            .setContentText("Memindai layar game untuk pesanan...")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun initScreenMetrics() {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        screenDensity = metrics.densityDpi
    }

    private fun startProjection(resultCode: Int, data: Intent) {
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = mpm.getMediaProjection(resultCode, data)

        mediaProjection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                broadcastStatus("MediaProjection dihentikan")
                stopSelf()
            }
        }, null)

        imageReader = ImageReader.newInstance(
            screenWidth,
            screenHeight,
            PixelFormat.RGBA_8888,
            2
        )

        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "WarungCaptureDisplay",
            screenWidth,
            screenHeight,
            screenDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            null
        )

        broadcastStatus("Screen Capture Aktif ✅")
    }

    private fun startScanLoop() {
        serviceScope.launch {
            while (isRunning) {
                val active = FloatingWindowService.isAutoEnabled && FloatingWindowService.isRunning
                if (active && !isProcessingFrame) {
                    captureAndOcr()
                } else {
                    delay(300L)
                }
                delay(1200L)
            }
        }
    }

    private fun captureAndOcr() {
        val reader = imageReader ?: return
        val image = reader.acquireLatestImage() ?: return

        isProcessingFrame = true
        var bitmap: Bitmap? = null
        try {
            bitmap = imageToScaledBitmap(image)
        } catch (_: Exception) {
            bitmap = null
        } finally {
            image.close()
        }

        val bmp = bitmap ?: run {
            isProcessingFrame = false
            return
        }

        val inputImage = InputImage.fromBitmap(bmp, 0)
        recognizer.process(inputImage)
            .addOnSuccessListener { visionText ->
                analyzeText(visionText, bmp.width, bmp.height)
            }
            .addOnFailureListener {
                broadcastStatus("OCR gagal membaca layar ⚠️")
            }
            .addOnCompleteListener {
                isProcessingFrame = false
            }
    }

    private fun imageToScaledBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width

        val bmpWidth = image.width + rowPadding / pixelStride
        val raw = Bitmap.createBitmap(bmpWidth, image.height, Bitmap.Config.ARGB_8888)
        raw.copyPixelsFromBuffer(buffer)

        val cropped = Bitmap.createBitmap(raw, 0, 0, image.width, image.height)
        raw.recycle()

        val maxWidth = 720
        if (cropped.width <= maxWidth) return cropped

        val ratio = cropped.height.toFloat() / cropped.width.toFloat()
        val scaled = Bitmap.createScaledBitmap(cropped, maxWidth, (maxWidth * ratio).toInt(), true)
        cropped.recycle()
        return scaled
    }

    private fun analyzeText(visionText: Text, imgW: Int, imgH: Int) {
        val lines = visionText.textBlocks.flatMap { it.lines }
        if (lines.isEmpty()) return

        val parsedOrders = parseOrders(lines)
        if (parsedOrders.isEmpty()) {
            return
        }

        val summary = parsedOrders.joinToString(", ") { it.raw }
        val orderIntent = Intent(FloatingWindowService.ACTION_UPDATE_ORDER).apply {
            setPackage(packageName)
            putExtra(FloatingWindowService.EXTRA_ORDER, summary)
        }
        sendBroadcast(orderIntent)

        val now = System.currentTimeMillis()
        if (now - lastTapTime < 2200L) {
            return
        }

        val entry = parsedOrders.firstOrNull() ?: return
        val matchedItem = entry.itemName

        val stockItem = stockManager.getAll().firstOrNull {
            it.name.equals(matchedItem, ignoreCase = true)
        }
        if (stockItem != null && stockItem.current <= 0) {
            broadcastStatus("Stok $matchedItem habis, tidak ditap ❌")
            return
        }

        val targetLine = findShelfItemLine(lines, matchedItem, imgW, imgH)
        if (targetLine == null) {
            broadcastStatus("Barang $matchedItem belum terlihat di rak 👀")
            return
        }

        val box = targetLine.boundingBox
        if (box == null) {
            broadcastStatus("Koordinat $matchedItem tidak terbaca ⚠️")
            return
        }

        val scaleX = screenWidth.toFloat() / imgW.toFloat()
        val scaleY = screenHeight.toFloat() / imgH.toFloat()

        val centerX = (box.left + box.right) / 2f
        // Ikon barang ada di atas label teks rak
        val iconY = (box.top - (box.height() * 2.2f)).coerceAtLeast(1f)

        val tapX = centerX * scaleX
        val tapY = iconY * scaleY

        if (!GameAccessibilityService.isServiceReady()) {
            broadcastStatus("Accessibility belum aktif, tap dilewati ⚠️")
            return
        }

        lastTapTime = now
        lastTappedItem = matchedItem
        broadcastStatus("Tap $matchedItem (${tapX.toInt()}, ${tapY.toInt()})")
        GameAccessibilityService.performSafeTap(tapX, tapY) { ok ->
            if (ok) {
                stockManager.updateStock(matchedItem, (stockItem?.current ?: 1) - 1)
                broadcastStatus("Tap $matchedItem terkirim ✅")
            } else {
                broadcastStatus("Tap $matchedItem gagal ❌")
            }
        }
    }

    private fun parseOrders(lines: List<Text.Line>): List<OrderEntry> {
        val result = mutableListOf<OrderEntry>()
        for (line in lines) {
            val text = line.text.trim()
            if (text.contains("WARUNG ASSISTANT", ignoreCase = true)) continue
            if (text.startsWith("Status:", ignoreCase = true)) continue
            if (text.startsWith("Pesanan:", ignoreCase = true)) continue
            if (text.equals("PESANAN", ignoreCase = true)) continue

            val match = orderRegex.matchEntire(text) ?: continue
            val rawName = match.groupValues[1].trim()
            val current = match.groupValues[2].toIntOrNull() ?: continue
            val needed = match.groupValues[3].toIntOrNull() ?: continue

            val matchedItem = gameItems.firstOrNull { item ->
                rawName.contains(item, ignoreCase = true) || item.contains(rawName, ignoreCase = true)
            } ?: continue

            if (current < needed) {
                result.add(OrderEntry(matchedItem, current, needed, text))
            }
        }
        return result
    }

    private fun findShelfItemLine(
        lines: List<Text.Line>,
        itemName: String,
        imgW: Int,
        imgH: Int
    ): Text.Line? {
        return lines.firstOrNull { line ->
            val text = line.text.trim()
            val box = line.boundingBox ?: return@firstOrNull false
            val cx = (box.left + box.right) / 2f
            val cy = (box.top + box.bottom) / 2f

            // Abaikan area kotak PESANAN di tengah atas dan floating window
            val inOrderBox = cx > imgW * 0.35f && cx < imgW * 0.68f && cy < imgH * 0.42f
            if (inOrderBox) return@firstOrNull false
            if (text.contains("/")) return@firstOrNull false

            text.equals(itemName, ignoreCase = true) ||
                (text.startsWith(itemName, ignoreCase = true) && text.length <= itemName.length + 3)
        }
    }

    private fun broadcastStatus(msg: String) {
        val intent = Intent(FloatingWindowService.ACTION_UPDATE_STATUS).apply {
            setPackage(packageName)
            putExtra(FloatingWindowService.EXTRA_STATUS, msg)
        }
        sendBroadcast(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        serviceScope.cancel()
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        mediaProjection?.stop()
        mediaProjection = null
        broadcastStatus("Screen Capture Nonaktif ❌")
    }
}
