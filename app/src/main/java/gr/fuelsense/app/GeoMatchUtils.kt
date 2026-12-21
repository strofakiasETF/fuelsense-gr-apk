package gr.fuelsense.app

import java.text.Normalizer
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan

object GeoMatchUtils {
    val ATHENS_ZONE: ZoneId = ZoneId.of("Europe/Athens")
    private val DISPLAY_DT_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM HH:mm")

    private val STRICT_PREMIUM_WORDS = listOf(
        "ultimate", "v-power", "vpower", "racing", "action",
        "crystal", "revolution", "ecoforce", "premium", "plus",
        "super", "power", "speed"
    )
    private val STRICT_PREMIUM_REGEX = Regex("""\b(98|100|pro|xp|max)\b""")
    private val SOFT_MARKETING_WORDS = listOf("ενισχυμ", "extra", "best")

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        if (lat1 == 0.0 || lon1 == 0.0 || lat2 == 0.0 || lon2 == 0.0) return Double.MAX_VALUE
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2.0).pow(2.0) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2.0).pow(2.0)
        return 2.0 * r * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    data class TileCoord(val x: Int, val y: Int, val fracX: Double, val fracY: Double)

    fun latLonToTile(lat: Double, lon: Double, zoom: Int = 12): TileCoord {
        val n = 1 shl zoom
        val xf = (lon + 180.0) / 360.0 * n
        val latRad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        val yf = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / Math.PI) / 2.0 * n
        val tx = floor(xf).toInt().coerceIn(0, n - 1)
        val ty = floor(yf).toInt().coerceIn(0, n - 1)
        return TileCoord(tx, ty, xf - tx, yf - ty)
    }

    fun tilePixelToLatLon(zoom: Int, tx: Int, ty: Int, px: Double, py: Double, extent: Double): Pair<Double, Double> {
        val n = (1 shl zoom).toDouble()
        val xf = tx + px / extent
        val yf = ty + py / extent
        val lon = xf / n * 360.0 - 180.0
        val latRad = atan(sinh(Math.PI * (1.0 - 2.0 * yf / n)))
        val lat = Math.toDegrees(latRad)
        return lat to lon
    }

    fun stripAccentsUpper(s: String): String {
        val normalized = Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
        return normalized.uppercase().trim()
    }

    fun normalizeBrand(raw: String): String {
        val b = stripAccentsUpper(raw)
        return when {
            b.contains("ΕΛΙΝ") || b.contains("ELIN") -> "ELIN"
            b.contains("AVIN") || b.contains("ΑΒΙΝ") -> "AVIN"
            b.contains("SHELL") || b.contains("ΣΕΛ") -> "SHELL"
            b.contains("EKO") || b.contains("ΕΚΟ") -> "EKO"
            b.contains("BP") || b.contains("ΒΡ") -> "BP"
            b.contains("AEGEAN") || b.contains("ΑΙΓΑΙ") -> "AEGEAN"
            b.contains("REVOIL") || b.contains("ΡΕΒΟΙΛ") -> "REVOIL"
            b.contains("JETOIL") || b.contains("ΤΖΕΤ") -> "JETOIL"
            b.contains("ETEKA") || b.contains("ΕΤΕΚΑ") -> "ETEKA"
            b.contains("CYCLON") -> "CYCLON"
            b.contains("KAOIL") -> "KAOIL"
            b.contains("SILK") -> "SILK"
            b.contains("CORAL") -> "SHELL"
            b.contains("ΑΝΕΞΑΡΤ") || b.contains("INDEP") || b.contains("ΑΠ ") || b == "ΑΠ" -> "INDEPENDENT"
            else -> b.replace(Regex("""[^A-Z0-9Α-Ω]"""), "")
        }
    }

    fun brandsCompatible(a: String, b: String): Boolean {
        val na = normalizeBrand(a)
        val nb = normalizeBrand(b)
        if (na.isBlank() || nb.isBlank()) return false
        return na == nb || na.contains(nb) || nb.contains(na)
    }

    /**
     * Άτονο, case-insensitive, multi-word φίλτρο (π.χ. "σταδίου 10" ή "εκο" -> βρίσκει EKO ΣΤΑΔΙΟΥ 10).
     */
    fun matchesSearchQuery(query: String, brand: String, address: String): Boolean {
        val cleanQuery = stripAccentsUpper(query)
        if (cleanQuery.isBlank()) return true
        val tokens = cleanQuery.split(Regex("""[\s,./\-]+""")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return true

        val normBrand = normalizeBrand(brand)
        val haystack = buildString {
            append(stripAccentsUpper(brand))
            append(' ')
            append(normBrand)
            append(' ')
            append(stripAccentsUpper(address))
        }

        return tokens.all { tok ->
            haystack.contains(tok) || (tok.length >= 2 && normBrand.contains(normalizeBrand(tok)))
        }
    }

    private val ADDRESS_STOPWORDS = setOf(
        "ΛΕΩΦ", "ΛΕΩΦΟΡΟΣ", "ΛΕΩΦΟΡΟΥ", "ΟΔΟΣ", "ΟΔΟΥ", "ΠΛΑΤΕΙΑ",
        "ΑΘΗΝΑ", "ΑΘΗΝΩΝ", "ΑΤΤΙΚΗ", "ΑΤΤΙΚΗΣ", "ΔΗΜΟΣ", "ΔΗΜΟΥ",
        "ΚΑΙ", "ΤΗΣ", "ΤΟΥ", "ΤΩΝ", "ΣΤΗ", "ΣΤΟΝ", "ΝΕΑ", "ΝΕΑΣ",
        "ΠΑΛΑΙΑ", "ΕΘΝΙΚΗ", "ΕΘΝΙΚΗΣ", "ΠΕΡΙΦΕΡΕΙΑΚΗ", "ΠΡΑΤΗΡΙΟ",
        "ΑΡ", "ΤΚ", "ΧΛΜ", "ΘΕΣΗ", "ΠΕΡΙΟΧΗ", "ΚΟΜΒΟΣ", "ΓΕΦΥΡΑ"
    )

    fun extractStreetNumbers(address: String): Set<String> {
        return Regex("""\b\d{1,4}\b""").findAll(address).map { it.value }.toSet()
    }

    fun extractStreetWords(address: String): Set<String> {
        val clean = stripAccentsUpper(address)
        return Regex("""[A-ZΑ-Ω]{4,}""")
            .findAll(clean)
            .map { it.value }
            .filterNot { it in ADDRESS_STOPWORDS }
            .toSet()
    }

    fun hasStreetWordMatch(addrA: String, addrB: String): Boolean {
        val wa = extractStreetWords(addrA)
        val wb = extractStreetWords(addrB)
        if (wa.isEmpty() || wb.isEmpty()) return false
        for (a in wa) {
            for (b in wb) {
                if (a == b) return true
                val stemLen = minOf(a.length, b.length)
                if (stemLen >= 5 && a.substring(0, 5) == b.substring(0, 5)) return true
            }
        }
        return false
    }

    fun matchConfidenceScore(
        targetLat: Double,
        targetLon: Double,
        targetBrand: String,
        targetAddress: String,
        candLat: Double,
        candLon: Double,
        candBrand: String,
        candAddress: String
    ): Double? {
        val distM = haversineMeters(targetLat, targetLon, candLat, candLon)
        if (distM > 900.0) return null

        val brandMatch = brandsCompatible(targetBrand, candBrand)
        val tNums = extractStreetNumbers(targetAddress)
        val cNums = extractStreetNumbers(candAddress)
        val numMatch = tNums.isNotEmpty() && cNums.isNotEmpty() && tNums.intersect(cNums).isNotEmpty()
        val streetMatch = hasStreetWordMatch(targetAddress, candAddress)

        val accepted = when {
            distM <= 120.0 -> true
            distM <= 320.0 && (brandMatch || numMatch || streetMatch) -> true
            distM <= 650.0 && brandMatch && (numMatch || streetMatch) -> true
            distM <= 900.0 && brandMatch && numMatch && streetMatch -> true
            else -> false
        }
        if (!accepted) return null

        var score = distM
        if (brandMatch) score -= 150.0
        if (numMatch) score -= 100.0
        if (streetMatch) score -= 110.0
        return score
    }

    fun classify95ProductTier(productName: String): Int {
        val lo = productName.lowercase()
        if (STRICT_PREMIUM_WORDS.any { lo.contains(it) } || STRICT_PREMIUM_REGEX.containsMatchIn(lo)) {
            return 2
        }
        if (SOFT_MARKETING_WORDS.any { lo.contains(it) }) {
            return 1
        }
        return 0
    }

    fun formatTimestampAthens(epochMs: Long?, isEstimated: Boolean = false): Pair<String, Double?> {
        if (epochMs == null || epochMs <= 0L) return "Άγνωστη ώρα" to null
        return try {
            val instant = Instant.ofEpochMilli(epochMs)
            val dt = instant.atZone(ATHENS_ZONE).toLocalDateTime()
            val now = Instant.now()
            val mins = Duration.between(instant, now).toMinutes().coerceAtLeast(0)
            val ageH = mins / 60.0
            val nice = dt.format(DISPLAY_DT_FMT)
            val rel = when {
                mins < 2 -> "μόλις τώρα"
                mins < 60 -> "πριν ${mins}λ"
                ageH < 24 -> "πριν ${ageH.toInt()}ώ"
                else -> "πριν ${(ageH / 24.0).toInt()}μ"
            }
            val estPrefix = if (isEstimated) "~" else ""
            "$estPrefix$nice ($rel)" to ageH
        } catch (_: Exception) {
            "Άγνωστη ώρα" to null
        }
    }
}
