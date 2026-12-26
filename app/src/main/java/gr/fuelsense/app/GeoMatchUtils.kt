package gr.fuelsense.app

import java.text.Normalizer
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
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
        "ΑΡ", "ΤΚ", "ΧΛΜ", "ΘΕΣΗ", "ΠΕΡΙΟΧΗ", "ΚΟΜΒΟΣ", "ΓΕΦΥΡΑ",
        "ΕΝΑΝΤΙ", "ΕΙΣΟΔΟΥ", "ΕΙΣΟΔΟΣ", "ΠΡΟΣ", "ΑΠΟ"
    )

    fun extractStreetNumbers(address: String): Set<String> {
        return Regex("""\b\d{1,4}\b""").findAll(address).map { it.value }.toSet()
    }

    fun normalizeAddressCompact(address: String): String {
        return stripAccentsUpper(address).replace(Regex("""[^A-ZΑ-Ω0-9]"""), "")
    }

    fun extractStreetWords(address: String): Set<String> {
        val clean = stripAccentsUpper(address)
        return Regex("""[A-ZΑ-Ω]{4,}""")
            .findAll(clean)
            .map { it.value }
            .filterNot { it in ADDRESS_STOPWORDS }
            .toSet()
    }

    fun countSharedStreetWords(addrA: String, addrB: String): Int {
        val wa = extractStreetWords(addrA)
        val wb = extractStreetWords(addrB)
        if (wa.isEmpty() || wb.isEmpty()) return 0
        var count = 0
        for (a in wa) {
            val matched = wb.any { b ->
                a == b || (minOf(a.length, b.length) >= 5 && a.substring(0, 5) == b.substring(0, 5))
            }
            if (matched) count++
        }
        return count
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
        // Proven real-world GPS offset between deixto.gr and fuelmap.gr can reach 1.8 - 3.5 km
        if (distM > 4500.0) return null

        val brandMatch = brandsCompatible(targetBrand, candBrand)
        val tNormBrand = normalizeBrand(targetBrand)
        val cNormBrand = normalizeBrand(candBrand)
        val brandsExplicitlyConflict = !brandMatch &&
            tNormBrand.isNotBlank() && cNormBrand.isNotBlank() &&
            tNormBrand != "INDEPENDENT" && cNormBrand != "INDEPENDENT"

        val tCompact = normalizeAddressCompact(targetAddress)
        val cCompact = normalizeAddressCompact(candAddress)
        val exactAddrMatch = tCompact.length >= 8 && cCompact.length >= 8 &&
            (tCompact == cCompact || tCompact.contains(cCompact) || cCompact.contains(tCompact))

        val tNums = extractStreetNumbers(targetAddress)
        val cNums = extractStreetNumbers(candAddress)
        val numMatch = tNums.isNotEmpty() && cNums.isNotEmpty() && tNums.intersect(cNums).isNotEmpty()
        val numbersExplicitlyConflict = tNums.isNotEmpty() && cNums.isNotEmpty() && !numMatch

        val sharedWords = countSharedStreetWords(targetAddress, candAddress)
        val streetMatch = sharedWords >= 1

        // Never match two different known brands unless they are literally on top of each other with same address
        if (brandsExplicitlyConflict && !(distM <= 80.0 && (exactAddrMatch || (numMatch && streetMatch)))) {
            return null
        }

        // Never match two stations with conflicting street numbers (e.g. "125" vs "250") unless exact same pin
        if (numbersExplicitlyConflict && distM > 80.0) {
            return null
        }

        val accepted = when {
            // Exact same address + same brand -> accept even with 2-4.5 km geocoder drift
            brandMatch && exactAddrMatch && distM <= 4500.0 -> true
            // Same brand + same street number + same street word -> accept up to 4.5 km
            brandMatch && numMatch && streetMatch && distM <= 4500.0 -> true
            // Same brand + 2+ shared address stems (stations without street numbers) -> accept up to 3.5 km
            brandMatch && sharedWords >= 2 && distM <= 3500.0 -> true
            // Same brand + 1 shared street word (no conflicting number) -> accept up to 1.8 km
            brandMatch && streetMatch && !numbersExplicitlyConflict && distM <= 1800.0 -> true
            // Very close pin + compatible brand or matching address
            distM <= 120.0 && (brandMatch || numMatch || streetMatch) -> true
            distM <= 350.0 && brandMatch && !numbersExplicitlyConflict -> true
            else -> false
        }
        if (!accepted) return null

        var score = distM
        if (exactAddrMatch) score -= 5000.0
        if (brandMatch) score -= 500.0
        if (numMatch) score -= 1200.0
        score -= (sharedWords.coerceAtMost(4) * 700.0)
        return score
    }

    private val DIESEL_PREMIUM_EXTRA_WORDS = listOf(
        "avio", "d-force", "dforce", "nitro", "gold", "platinum", "evolution", "diesel+", "diesel plus"
    )
    private val HEATING_OR_NON_MOTOR_WORDS = listOf(
        "θερμαν", "θερμ.", "therm", "heating", "heat", "κατ' οικ", "κατ οικ", "οικιακ", "home",
        "ναυτιλ", "marine", "αγροτ", "lpg", "υγραερ", "cng", "φυσικο αεριο"
    )

    fun isHeatingOrMarineFuel(productName: String): Boolean {
        val norm = stripAccentsUpper(productName).lowercase()
        return HEATING_OR_NON_MOTOR_WORDS.any { norm.contains(stripAccentsUpper(it).lowercase()) }
    }

    fun looksLikeAutomotiveDiesel(productName: String): Boolean {
        val norm = stripAccentsUpper(productName).lowercase()
        if (norm.isBlank()) return false
        if (isHeatingOrMarineFuel(norm)) return false
        if (norm.contains("αμολυβ") || norm.contains("unleaded") || norm.contains("95") || norm.contains("100")) {
            return false
        }
        return norm.contains("diesel") || norm.contains("ντιζελ") || norm.contains("πετρελ")
    }

    fun classifyFuelProductTier(productName: String, fuelType: FuelType): Int {
        val lo = productName.lowercase()
        if (STRICT_PREMIUM_WORDS.any { lo.contains(it) } || STRICT_PREMIUM_REGEX.containsMatchIn(lo)) {
            return 2
        }
        if (fuelType == FuelType.DIESEL && DIESEL_PREMIUM_EXTRA_WORDS.any { lo.contains(it) }) {
            return 2
        }
        if (SOFT_MARKETING_WORDS.any { lo.contains(it) }) {
            return 1
        }
        return 0
    }

    fun classify95ProductTier(productName: String): Int {
        return classifyFuelProductTier(productName, FuelType.UNLEADED_95)
    }

    fun formatTimestampAthens(epochMs: Long?, @Suppress("UNUSED_PARAMETER") isEstimated: Boolean = false): Pair<String, Double?> {
        if (epochMs == null || epochMs <= 0L) return "Άγνωστη ενημέρωση" to null
        return try {
            val instant = Instant.ofEpochMilli(epochMs)
            val now = Instant.now()
            val mins = Duration.between(instant, now).toMinutes().coerceAtLeast(0)
            val ageH = mins / 60.0
            val hours = ageH.toInt()
            val days = (ageH / 24.0).toInt()
            val rel = when {
                mins < 2 -> "μόλις τώρα"
                mins < 60 -> if (mins == 1L) "πριν 1 λεπτό" else "πριν $mins λεπτά"
                hours < 24 -> if (hours == 1) "πριν 1 ώρα" else "πριν $hours ώρες"
                else -> if (days == 1) "πριν 1 μέρα" else "πριν $days μέρες"
            }
            rel to ageH
        } catch (_: Exception) {
            "Άγνωστη ενημέρωση" to null
        }
    }
}
