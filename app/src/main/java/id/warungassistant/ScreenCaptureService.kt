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
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.Surface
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
import kotlin.math.abs
import kotlin.math.max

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

    private data class LabelCandidate(
        val text: String,
        val norm: String,
        val box: Rect
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var screenWidth = 720
    private var screenHeight = 1280
    private var screenDensity = 320

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    private val gameItems = listOf(
        "Granita Cappucino", "Granita Cappuccino", "Granita Teh Tarik",
        "Kopi sachet", "Molto", "Mie goreng", "Mie rebus", "Telur", "Beras",
        "Wipol", "Makanan kucing", "Sunlight", "Rinso", "Sayuran", "Obat",
        "Garam Segitiga Emas", "Galon", "LPG 3 kg", "Gula",
        "Minyak 1L Segitiga Emas", "Ciki", "Permen", "Biskuit",
        "Air mineral", "Roti", "Jamu", "Rengginang", "Minuman energi",
        "Soda", "Susu kotak"
    )

    private val fractionRegex = Regex("""(\d+)\s*/\s*(\d+)""")
    private val priceOnlyRegex = Regex("""^[\d.,\s↓↑]+$""")

    private var isProcessingFrame = false
    private var lastTapTime = 0L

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
                val active = AutomationState.isAutoEnabled && AutomationState.isRunning
                if (active && !isProcessingFrame) {
                    captureAndOcr()
                } else {
                    delay(300L)
                }
                delay(1100L)
            }
        }
    }

    private fun captureAndOcr() {
        val reader = imageReader ?: return
        val image = reader.acquireLatestImage() ?: return

        isProcessingFrame = true
        val bmp: Bitmap? = try {
            val rawBmp = imageToUprightBitmap(image)
            image.close()
            rawBmp
        } catch (e: Exception) {
            try { image.close() } catch (_: Exception) {}
            broadcastStatus("Bitmap error: ${e.message} ❌")
            null
        }

        if (bmp == null) {
            isProcessingFrame = false
            return
        }

        val inputImage = InputImage.fromBitmap(bmp, 0)
        recognizer.process(inputImage)
            .addOnSuccessListener { visionText ->
                val wm = getSystemService(WINDOW_SERVICE) as WindowManager
                val metrics = DisplayMetrics()
                @Suppress("DEPRECATION")
                wm.defaultDisplay.getRealMetrics(metrics)
                var targetW = metrics.widthPixels
                var targetH = metrics.heightPixels
                if (bmp.width > bmp.height && targetW < targetH) {
                    val tmp = targetW; targetW = targetH; targetH = tmp
                } else if (bmp.width < bmp.height && targetW > targetH) {
                    val tmp = targetW; targetW = targetH; targetH = tmp
                }
                analyzeText(visionText, bmp.width, bmp.height, targetW, targetH)
            }
            .addOnFailureListener { e ->
                broadcastStatus("OCR gagal: ${e.message} ❌")
            }
            .addOnCompleteListener {
                isProcessingFrame = false
            }
    }

    private fun imageToUprightBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width

        val bmpWidth = image.width + rowPadding / pixelStride
        val raw = Bitmap.createBitmap(bmpWidth, image.height, Bitmap.Config.ARGB_8888)
        raw.copyPixelsFromBuffer(buffer)

        var processed = Bitmap.createBitmap(raw, 0, 0, image.width, image.height)
        raw.recycle()

        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        val rotation = wm.defaultDisplay.rotation
        val degrees = when (rotation) {
            Surface.ROTATION_90 -> -90f
            Surface.ROTATION_270 -> 90f
            Surface.ROTATION_180 -> 180f
            else -> 0f
        }

        if (degrees != 0f) {
            val matrix = Matrix().apply { postRotate(degrees) }
            val rotated = Bitmap.createBitmap(
                processed, 0, 0, processed.width, processed.height, matrix, true
            )
            processed.recycle()
            processed = rotated
        }

        val maxDim = max(processed.width, processed.height)
        if (maxDim <= 960) return processed

        val scale = 960f / maxDim.toFloat()
        val newW = (processed.width * scale).toInt().coerceAtLeast(1)
        val newH = (processed.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(processed, newW, newH, true)
        processed.recycle()
        return scaled
    }

    private fun analyzeText(
        visionText: Text,
        imgW: Int,
        imgH: Int,
        targetW: Int,
        targetH: Int
    ) {
        if (!AutomationState.orderAnalysisEnabled) {
            broadcastStatus("Analisis pesanan sedang OFF")
            return
        }

        val lines = visionText.textBlocks.flatMap { it.lines }
        if (lines.isEmpty()) {
            broadcastStatus("OCR: 0 baris terbaca")
            return
        }

        val parsedOrders = parseOrders(visionText, lines)
        if (parsedOrders.isEmpty()) {
            broadcastStatus("OCR ${lines.size} baris | 0 pesanan")
            return
        }

        val summary = parsedOrders.joinToString(", ") { it.raw }
        val orderIntent = Intent(FloatingWindowService.ACTION_UPDATE_ORDER).apply {
            setPackage(packageName)
            putExtra(FloatingWindowService.EXTRA_ORDER, summary)
        }
        sendBroadcast(orderIntent)

        if (!AutomationState.autoGiveItemEnabled) {
            broadcastStatus("Auto pemberian barang OFF | $summary")
            return
        }

        val now = System.currentTimeMillis()
        if (now - lastTapTime < 2200L) {
            broadcastStatus("Pesanan: $summary (jeda tap)")
            return
        }

        val entry = parsedOrders.firstOrNull() ?: return
        val matchedItem = entry.itemName

        val stockItem = AutomationState.sharedStockManager.getAll().firstOrNull {
            it.name.equals(matchedItem, ignoreCase = true) ||
                normalize(it.name) == normalize(matchedItem)
        }
        if (stockItem != null && stockItem.current <= 0 && AutomationState.stockManagementEnabled) {
            broadcastStatus("Stok $matchedItem habis ❌")
            return
        }

        val box = findShelfItemBox(lines, matchedItem, imgW, imgH)
        if (box == null) {
            broadcastStatus("Barang $matchedItem belum terlihat/ambigu di rak 👀")
            return
        }

        val scaleX = targetW.toFloat() / imgW.toFloat()
        val scaleY = targetH.toFloat() / imgH.toFloat()

        val centerX = (box.left + box.right) / 2f
        // Kalibrasi utama: ikon berada ~6.2% tinggi gambar di atas teks nama
        val iconY = (box.top - (imgH * 0.062f)).coerceAtLeast(1f)

        val density = resources.displayMetrics.density
        val tapX = centerX * scaleX + AutomationState.tapOffsetXDp * density
        val tapY = iconY * scaleY + AutomationState.tapOffsetYDp * density

        if (!GameAccessibilityService.isServiceReady()) {
            broadcastStatus("Accessibility belum aktif ❌")
            return
        }

        lastTapTime = now
        broadcastStatus("Tap $matchedItem (${tapX.toInt()}, ${tapY.toInt()})")
        GameAccessibilityService.performSafeTap(tapX, tapY) { ok ->
            if (ok) {
                val newStock = ((stockItem?.current ?: 1) - 1).coerceAtLeast(0)
                if (stockItem != null) {
                    AutomationState.sharedStockManager.updateStock(stockItem.name, newStock)
                }
                broadcastStatus("Tap $matchedItem terkirim ✅")
            } else {
                broadcastStatus("Tap $matchedItem gagal ❌")
            }
        }
    }

    private fun parseOrders(visionText: Text, allLines: List<Text.Line>): List<OrderEntry> {
        val orderBlock = visionText.textBlocks.firstOrNull {
            it.text.contains("PESANAN", ignoreCase = true)
        }
        val candidateLines = orderBlock?.lines ?: allLines

        data class Frac(val current: Int, val needed: Int, val centerY: Float, val raw: String, val sameItem: String?)
        data class NamePos(val name: String, val centerY: Float)

        val fracs = mutableListOf<Frac>()
        val names = mutableListOf<NamePos>()

        for (line in candidateLines) {
            val t = line.text.trim()
            if (t.contains("WARUNG ASSISTANT", true) ||
                t.startsWith("Status:", true) ||
                t.startsWith("Pesanan:", true) ||
                t.equals("PESANAN", true) ||
                t.startsWith("AUTO:", true)
            ) continue

            val box = line.boundingBox
            val cy = if (box != null) (box.top + box.bottom) / 2f else 0f

            val fracMatch = fractionRegex.find(t)
            val itemInLine = gameItems.firstOrNull { t.contains(it, ignoreCase = true) }

            if (itemInLine != null && fracMatch == null) {
                names.add(NamePos(itemInLine, cy))
            }

            if (fracMatch != null) {
                val cur = fracMatch.groupValues[1].toIntOrNull() ?: continue
                val need = fracMatch.groupValues[2].toIntOrNull() ?: continue
                fracs.add(Frac(cur, need, cy, t, itemInLine))

                if (itemInLine == null) {
                    line.elements.forEach { el ->
                        val elItem = gameItems.firstOrNull { el.text.contains(it, true) }
                        if (elItem != null) {
                            val eb = el.boundingBox
                            val ecy = if (eb != null) (eb.top + eb.bottom) / 2f else cy
                            names.add(NamePos(elItem, ecy))
                        }
                    }
                }
            }
        }

        val result = mutableListOf<OrderEntry>()
        val usedNames = mutableSetOf<String>()

        for (f in fracs) {
            val itemName = f.sameItem ?: run {
                val nearest = names
                    .filter { !usedNames.contains(it.name) }
                    .minByOrNull { abs(it.centerY - f.centerY) }
                nearest?.name
            } ?: continue

            usedNames.add(itemName)
            if (f.current < f.needed) {
                result.add(OrderEntry(itemName, f.current, f.needed, "${itemName} ${f.current}/${f.needed}"))
            }
        }

        return result
    }

    private fun normalize(s: String): String {
        return s.lowercase().replace(Regex("[^a-z0-9]"), "")
    }

    private fun isIgnoredShelfLine(line: Text.Line, imgW: Int, imgH: Int): Boolean {
        val text = line.text.trim()
        if (text.length < 2) return true
        if (text.contains("/")) return true
        if (priceOnlyRegex.matches(text)) return true
        if (text.contains("WARUNG ASSISTANT", true)) return true
        if (text.startsWith("Status:", true)) return true
        if (text.startsWith("Pesanan:", true)) return true
        if (text.equals("PESANAN", true)) return true
        if (text.startsWith("AUTO:", true)) return true
        if (text.equals("Start", true) || text.equals("Stop", true) || text.equals("X", true)) return true

        val box = line.boundingBox ?: return true
        val cx = (box.left + box.right) / 2f
        val cy = (box.top + box.bottom) / 2f
        if (cx > imgW * 0.32f && cx < imgW * 0.70f && cy < imgH * 0.38f) return true
        return false
    }

    private fun horizontalOverlap(a: Rect, b: Rect): Int {
        return max(0, minOf(a.right, b.right) - maxOf(a.left, b.left))
    }

    private fun findShelfItemBox(
        lines: List<Text.Line>,
        itemName: String,
        imgW: Int,
        imgH: Int
    ): Rect? {
        val validLines = lines
            .filter { !isIgnoredShelfLine(it, imgW, imgH) && it.boundingBox != null }
            .sortedBy { it.boundingBox!!.top }

        val candidates = mutableListOf<LabelCandidate>()

        for (line in validLines) {
            val box = line.boundingBox!!
            val norm = normalize(line.text)
            if (norm.length >= 3) {
                candidates.add(LabelCandidate(line.text, norm, box))
            }
        }

        // Gabungkan 2 baris berdekatan (misal "Granita" + "Cappucino")
        for (i in validLines.indices) {
            val b1 = validLines[i].boundingBox ?: continue
            val n1 = normalize(validLines[i].text)
            for (j in i + 1 until minOf(validLines.size, i + 3)) {
                val b2 = validLines[j].boundingBox ?: continue
                val n2 = normalize(validLines[j].text)
                val overlap = horizontalOverlap(b1, b2)
                val minWidth = minOf(b1.width(), b2.width()).coerceAtLeast(1)
                val gap = b2.top - b1.bottom
                val maxGap = (imgH * 0.035f).toInt() + 6
                if (overlap >= minWidth * 0.4f && gap in -4..maxGap) {
                    val union = Rect(b1)
                    union.union(b2)
                    val mergedNorm = n1 + n2
                    if (mergedNorm.length >= 4) {
                        candidates.add(
                            LabelCandidate(
                                validLines[i].text + " " + validLines[j].text,
                                mergedNorm,
                                union
                            )
                        )
                    }
                }
            }
        }

        val targetNorm = normalize(itemName)
        var bestScore: Int? = null
        val bestCandidates = mutableListOf<LabelCandidate>()

        for (c in candidates) {
            val score = matchScore(c.norm, targetNorm) ?: continue
     
