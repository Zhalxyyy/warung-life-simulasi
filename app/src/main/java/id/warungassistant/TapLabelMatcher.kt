package id.warungassistant

import android.graphics.Rect
import com.google.mlkit.vision.text.Text
import kotlin.math.abs
import kotlin.math.max

object TapLabelMatcher {

    data class OrderEntry(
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

    private data class NamePos(
        val name: String,
        val centerY: Float
    )

    private data class Frac(
        val current: Int,
        val needed: Int,
        val centerY: Float,
        val raw: String,
        val sameItem: String?
    )

    val gameItems = listOf(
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

    fun normalize(s: String): String {
        return s.lowercase().replace(Regex("[^a-z0-9]"), "")
    }

    fun parseOrders(visionText: Text, allLines: List<Text.Line>): List<OrderEntry> {
        val orderBlock = visionText.textBlocks.firstOrNull {
            it.text.contains("PESANAN", ignoreCase = true)
        }
        val candidateLines = orderBlock?.lines ?: allLines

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
                result.add(
                    OrderEntry(itemName, f.current, f.needed, "${itemName} ${f.current}/${f.needed}")
                )
            }
        }
        return result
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

    fun findShelfItemBox(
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
            if (bestScore == null || score < bestScore) {
                bestScore = score
                bestCandidates.clear()
                bestCandidates.add(c)
            } else if (score == bestScore) {
                if (bestCandidates.none { it.box == c.box }) {
                    bestCandidates.add(c)
                }
            }
        }

        if (bestCandidates.isEmpty()) return null

        val distinctBoxes = bestCandidates.map { it.box }.distinct()
        return if (distinctBoxes.size == 1) distinctBoxes.first() else null
    }

    private fun matchScore(candNorm: String, targetNorm: String): Int? {
        if (candNorm == targetNorm) return 0

        if (candNorm.startsWith(targetNorm) && candNorm.length - targetNorm.length <= 3) return 1
        if (candNorm.contains(targetNorm)) return 1

        if (targetNorm.startsWith(candNorm) &&
            candNorm.length >= targetNorm.length - 2 &&
            candNorm.length >= 8
        ) return 2

        val dist = levenshtein(candNorm, targetNorm)
        if (dist <= 2 && abs(candNorm.length - targetNorm.length) <= 2) {
            return 2 + dist
        }
        return null
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[i][j] = minOf(
                    dp[i - 1][j] + 1,
                    dp[i][j - 1] + 1,
                    dp[i - 1][j - 1] + cost
                )
            }
        }
        return dp[a.length][b.length]
    }
}
