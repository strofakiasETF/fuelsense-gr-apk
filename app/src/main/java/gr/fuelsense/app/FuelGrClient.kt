package gr.fuelsense.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

object FuelGrClient {
    private const val API_DEV = "android.4.0-b2da2cf97330ca3b"
    private const val API_SIG = "google/coral/coral:14/UQ1A.240205.004/1709778835:userdebug/release-keys"
    private const val API_APKSIG = "UPJ2YQunu9eGXu8a/WOiVNAZlYA="

    private val dtInputFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val dtDisplayFmt = DateTimeFormatter.ofPattern("dd/MM HH:mm")

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 15000
            setRequestProperty("User-Agent", "Dalvik/2.1.0 (Linux; U; Android 14)")
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            body
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchAllStationsLive(stations: List<SavedStation>): List<LiveStationQuote> =
        withContext(Dispatchers.IO) {
            stations.map { st ->
                async { fetchSingleStation(st) }
            }.awaitAll()
        }

    private fun fetchSingleStation(station: SavedStation): LiveStationQuote {
        return try {
            val url = "https://deixto.gr/fuel/get_gasstation_prices.php?dev=${
                URLEncoder.encode(API_DEV, "UTF-8")
            }&gsid=${URLEncoder.encode(station.id, "UTF-8")}"
            val xml = httpGet(url)
            parseStationPricesXml(station, xml)
        } catch (e: Exception) {
            LiveStationQuote(
                station = station,
                priceEur = null,
                fuelName = null,
                uploadedAtRaw = null,
                uploadedAtDisplay = "Σφάλμα σύνδεσης",
                ageHours = null,
                error = e.message ?: "Άγνωστο σφάλμα"
            )
        }
    }

    private data class ParsedFuel(
        val type: String,
        val isPremium: Boolean,
        val name: String,
        val price: Double,
        val uploadedAt: String
    )

    private fun parseStationPricesXml(station: SavedStation, xml: String): LiveStationQuote {
        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xml))

        val fuels = mutableListOf<ParsedFuel>()
        var inFuel = false
        var curType = ""
        var curIsPr = false
        var curName = ""
        var curPrice = Double.NaN
        var curDu = ""
        var currentTag = ""

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name ?: ""
                    if (currentTag == "fuel") {
                        inFuel = true
                        curType = parser.getAttributeValue(null, "type") ?: ""
                        curIsPr = (parser.getAttributeValue(null, "isPr") ?: "0") == "1"
                        curName = ""
                        curPrice = Double.NaN
                        curDu = ""
                    }
                }
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> {
                    if (inFuel) {
                        val txt = parser.text?.trim() ?: ""
                        if (txt.isNotEmpty()) {
                            when (currentTag) {
                                "fn" -> curName += txt
                                "pr" -> curPrice = txt.replace(",", ".").toDoubleOrNull() ?: Double.NaN
                                "du" -> curDu += txt
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "fuel" && inFuel) {
                        if (!curPrice.isNaN() && curPrice in 0.8..3.5) {
                            fuels.add(ParsedFuel(curType, curIsPr, curName.trim(), curPrice, curDu.trim()))
                        }
                        inFuel = false
                    }
                    currentTag = ""
                }
            }
            event = parser.next()
        }

        // Αυστηρή επιλογή: Απλή Αμόλυβδη 95 (type="1" & isPr="0"). Fallback στη φθηνότερη type="1".
        val regular95 = fuels.filter { it.type == "1" && !it.isPremium }.minByOrNull { it.price }
        val fallback95 = fuels.filter { it.type == "1" }.minByOrNull { it.price }
        val chosen = regular95 ?: fallback95

        if (chosen == null) {
            return LiveStationQuote(
                station = station,
                priceEur = null,
                fuelName = null,
                uploadedAtRaw = null,
                uploadedAtDisplay = "Μη διαθέσιμη 95",
                ageHours = null,
                error = "Δεν βρέθηκε απλή αμόλυβδη 95"
            )
        }

        val (displayDt, ageH) = formatUploadedTimestamp(chosen.uploadedAt)
        return LiveStationQuote(
            station = station,
            priceEur = chosen.price,
            fuelName = chosen.name.ifBlank { "Αμόλυβδη 95" },
            uploadedAtRaw = chosen.uploadedAt,
            uploadedAtDisplay = displayDt,
            ageHours = ageH,
            isRegular95 = !chosen.isPremium,
            error = null
        )
    }

    private fun formatUploadedTimestamp(raw: String): Pair<String, Double?> {
        if (raw.isBlank()) return "Άγνωστη ώρα" to null
        return try {
            val dt = LocalDateTime.parse(raw.trim(), dtInputFmt)
            val now = LocalDateTime.now()
            val mins = Duration.between(dt, now).toMinutes().coerceAtLeast(0)
            val ageH = mins / 60.0
            val nice = dt.format(dtDisplayFmt)
            val rel = when {
                mins < 60 -> "πριν ${mins}λ"
                ageH < 24 -> "πριν ${ageH.toInt()}ώ"
                else -> "πριν ${(ageH / 24.0).toInt()}μ"
            }
            "$nice ($rel)" to ageH
        } catch (_: Exception) {
            raw to null
        }
    }

    suspend fun searchNearbyStations(lat: Double, lon: Double): List<NearbyStationCandidate> =
        withContext(Dispatchers.IO) {
            val url = "https://deixto.gr/fuel/get_data_v4.php?" +
                "dev=${URLEncoder.encode(API_DEV, "UTF-8")}" +
                "&lat=$lat&long=$lon&f=1&b=0&d=30&p=0" +
                "&dSig=${URLEncoder.encode(API_SIG, "UTF-8")}" +
                "&iLoc=unknown" +
                "&apkSig=${URLEncoder.encode(API_APKSIG, "UTF-8")}"
            val xml = httpGet(url)
            parseNearbyStationsXml(xml)
        }

    private fun parseNearbyStationsXml(xml: String): List<NearbyStationCandidate> {
        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xml))

        val out = mutableListOf<NearbyStationCandidate>()
        var inGs = false
        var id = ""
        var brand = ""
        var address = ""
        var lat = 0.0
        var lon = 0.0
        var price95: Double? = null
        var dt95: String? = null
        var currentTag = ""

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name ?: ""
                    if (currentTag == "gs") {
                        inGs = true
                        id = parser.getAttributeValue(null, "id") ?: ""
                        brand = ""
                        address = ""
                        lat = 0.0
                        lon = 0.0
                        price95 = null
                        dt95 = null
                    } else if (inGs && currentTag == "ft") {
                        val ftId = parser.getAttributeValue(null, "id") ?: ""
                        if (ftId == "1") {
                            val pr = parser.getAttributeValue(null, "pr")?.replace(",", ".")?.toDoubleOrNull()
                            val dt = parser.getAttributeValue(null, "dt")
                            if (pr != null && (price95 == null || pr < price95!!)) {
                                price95 = pr
                                dt95 = dt
                            }
                        }
                    }
                }
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> {
                    if (inGs) {
                        val txt = parser.text?.trim() ?: ""
                        if (txt.isNotEmpty()) {
                            when (currentTag) {
                                "br" -> brand += txt
                                "ad" -> address += txt
                                "lt" -> lat = txt.toDoubleOrNull() ?: lat
                                "lg" -> lon = txt.toDoubleOrNull() ?: lon
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "gs" && inGs) {
                        if (id.isNotBlank()) {
                            out.add(
                                NearbyStationCandidate(
                                    id = id,
                                    brand = brand.trim().ifBlank { "Πρατήριο" },
                                    address = address.trim(),
                                    lat = lat,
                                    lon = lon,
                                    previewPrice95 = price95,
                                    previewDate = dt95
                                )
                            )
                        }
                        inGs = false
                    }
                    currentTag = ""
                }
            }
            event = parser.next()
        }
        return out.sortedBy { it.previewPrice95 ?: 99.0 }
    }

    fun extractCoordsFromGoogleMapsInput(input: String): Pair<Double, Double>? {
        val trimmed = input.trim()
        // 1. Google Maps !3dLAT!4dLON (exact pin coordinates)
        val pinMatch = Regex("""!3d(-?\d+\.\d+)!4d(-?\d+\.\d+)""").find(trimmed)
        if (pinMatch != null) {
            val la = pinMatch.groupValues[1].toDoubleOrNull()
            val lo = pinMatch.groupValues[2].toDoubleOrNull()
            if (la != null && lo != null) return la to lo
        }
        // 2. Google Maps @LAT,LON
        val atMatch = Regex("""@(-?\d+\.\d+),(-?\d+\.\d+)""").find(trimmed)
        if (atMatch != null) {
            val la = atMatch.groupValues[1].toDoubleOrNull()
            val lo = atMatch.groupValues[2].toDoubleOrNull()
            if (la != null && lo != null) return la to lo
        }
        // 3. Raw "38.114, 23.754"
        val rawMatch = Regex("""(-?\d+\.\d+)\s*[, ]\s*(-?\d+\.\d+)""").find(trimmed)
        if (rawMatch != null) {
            val la = rawMatch.groupValues[1].toDoubleOrNull()
            val lo = rawMatch.groupValues[2].toDoubleOrNull()
            if (la != null && lo != null) return la to lo
        }
        return null
    }
}
