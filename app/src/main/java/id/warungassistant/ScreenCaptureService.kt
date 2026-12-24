package id.warungassistant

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

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var screenWidth = 720
    private var screenHeight = 1280
    private var screenDensity = 320

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    // Stok dasar untuk analisis (menggunakan StockManager yang sudah ada)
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

    // Daftar nama barang game untuk pencocokan OCR
    private val gameItems = listOf(
        "Kopi sachet", "Molto", "Mie goreng", "Mie rebus", "Telur", "Beras",
        "Wipol", "Makanan kucing", "Sunlight", "Rinso", "Sayuran", "Obat",
        "Garam Segitiga Emas", "Galon", "Ciki", "Permen", "Biskuit",
        "Air mineral", "Roti", "Jamu", "Granita Teh Tarik", "Rengginang",
        "Granita Cappucino", "Minuman energi"
    )

    private var isProcessingFrame = false
    private var lastOrderSignature = ""
    private var lastTapTime = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createNotificationChannel()
        startForegroundCompat()

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, -1) ?: -1
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode == -1 || resultData == null) {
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
                if (FloatingWindowService.isAutoEnabled && !isProcessingFrame) {
                    captureAndOcr()
                }
                delay(900L)
            }
        }
    }

    private fun captureAndOcr() {
        val reader = imageReader ?: return
        val image = reader.acquireLatestImage() ?: return

        isProcessingFrame = true
        var bitmap: Bitmap? = null
        try {
            bitmap = imageToBitmap(image)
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

    private fun imageToBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width

        val bmpWidth = image.width + rowPadding / pixelStride
        val bmp = Bitmap.createBitmap(bmpWidth, image.height, Bitmap.Config.ARGB_8888)
        bmp.copyPixelsFromBuffer(buffer)
        return Bitmap.createBitmap(bmp, 0, 0, image.width, image.height)
    }

    private fun analyzeText(visionText: Text, imgW: Int, imgH: Int) {
        val lines = visionText.textBlocks.flatMap { it.lines }
        if (lines.isEmpty()) return

        // Cari blok PESANAN
        val fullText = lines.joinToString("\n") { it.text }
        if (!fullText.contains("PESANAN", ignoreCase = true)) {
            return
        }

        val orderLines = mutableListOf<String>()
        var foundHeader = false
        for (line in lines) {
            val t = line.text.trim()
            if (t.contains("PESANAN", ignoreCase = true)) {
                foundHeader = true
                continue
            }
            if (foundHeader) {
                if (t.contains("0/", ignoreCase = true) || t.contains("1/", ignoreCase = true)) {
                    orderLines.add(t)
                }
            }
        }

        if (orderLines.isEmpty()) return

        val signature = orderLines.joinToString("|")
        val summary = orderLines.joinToString(", ")

        val intent = Intent(FloatingWindowService.ACTION_UPDATE_ORDER).apply {
            setPackage(packageName)
            putExtra(FloatingWindowService.EXTRA_ORDER, summary)
        }
        sendBroadcast(intent)

        // Hindari eksekusi tap berulang untuk pesanan yang sama terlalu cepat
        val now = System.currentTimeMillis()
        if (signature == lastOrderSignature && now - lastTapTime < 2500L) {
            return
        }

        // Analisis dan cari koordinat barang di layar
        for (order in orderLines) {
            val matchedItem = gameItems.firstOrNull { item ->
                order.contains(item, ignoreCase = true)
            } ?: continue

            val stockItem = stockManager.getAll().firstOrNull {
                it.name.equals(matchedItem, ignoreCase = true)
            }
            if (stockItem != null && stockItem.current <= 0) {
                broadcastStatus("Stok ${stockItem.name} habis, tidak ditap ❌")
                continue
            }

            // Cari bounding box teks barang di panel rak
            val targetLine = lines.firstOrNull { line ->
                line.text.trim().equals(matchedItem, ignoreCase = true) ||
                    line.text.trim().startsWith(matchedItem, ignoreCase = true)
            }

            if (targetLine != null) {
                val box = targetLine.boundingBox
                if (box != null) {
                    // Titik tap di atas teks (mengenai ikon barang), dengan skala layar asli
                    val scaleX = screenWidth.toFloat() / imgW.toFloat()
                    val scaleY = screenHeight.toFloat() / imgH.toFloat()

                    val tapX = ((box.left + box.right) / 2f) * scaleX
                    val tapY = (box.top - 45f).coerceAtLeast(box.top.toFloat()) * scaleY

                    if (GameAccessibilityService.isServiceReady()) {
                        lastOrderSignature = signature
                        lastTapTime = now
                        GameAccessibilityService.performSafeTap(tapX, tapY) { ok ->
                            if (ok) {
                                stockManager.updateStock(matchedItem, (stockItem?.current ?: 1) - 1)
                            }
                        }
                        return
                    } else {
                        broadcastStatus("Accessibility belum aktif, tap dilewati ⚠️")
                    }
                }
            }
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
