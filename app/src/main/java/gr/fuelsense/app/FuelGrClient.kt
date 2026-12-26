package gr.fuelsense.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

object FuelGrClient {
    private const val API_DEV = "android.4.0-b2da2cf97330ca3b"
    private const val API_SIG = "google/coral/coral:14/UQ1A.240205.004/1709778835:userdebug/release-keys"
    private const val API_APKSIG = "UPJ2YQunu9eGXu8a/WOiVNAZlYA="

    private val dtFormats = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"),
        DateTimeFormatter.ofPattern("dd/MM/yy HH:mm"),
        DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")
    )

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7000
            readTimeout = 7000
            useCaches = false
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

    data class DeixtoStationResult(
        val quote: SourcePriceQuote?,
        val resolvedDeixtoId: String? = null,
        val error: String? = null
    )

    data class DeixtoNearbyStation(
        val id: String,
        val brand: String,
        val address: String,
        val lat: Double,
        val lon: Double,
        val previewPrice95: Double?
    )

    private fun fetchDetailById(gsid: String, fuelType: FuelType): SourcePriceQuote? {
        val url = "https://deixto.gr/fuel/get_gasstation_prices.php?dev=${
            URLEncoder.encode(API_DEV, "UTF-8")
        }&gsid=${URLEncoder.encode(gsid, "UTF-8")}"
        val xml = httpGet(url)
        return parseStationPricesXml(xml, fuelType)
    }

    suspend fun fetchStationQuote(
        station: SavedStation,
        fuelType: FuelType = FuelType.UNLEADED_95,
        forceRefresh: Boolean = false
    ): DeixtoStationResult =
        withContext(Dispatchers.IO) {
            try {
                var targetId = station.deixtoId?.takeIf { it.isNotBlank() }
                var resolvedId: String? = null
                var matchedFallback: DeixtoNearbyStation? = null

                if (targetId == null) {
                    val matched = findMatchingStationByCoords(
                        station.lat, station.lon, station.brand, station.address, fuelType
                    )
                    if (matched != null) {
                        targetId = matched.id
                        resolvedId = matched.id
                        matchedFallback = matched
                    } else {
                        return@withContext DeixtoStationResult(
                            quote = null,
                            error = "Δεν βρέθηκε αντιστοίχιση"
                        )
                    }
                }

                var detailErr: String? = null
                var q: SourcePriceQuote? = try {
                    fetchDetailById(targetId, fuelType)
                } catch (e: Exception) {
                    detailErr = e.message ?: "Σφάλμα δικτύου"
                    null
                }

                // If detail endpoint returned empty/error, attempt coordinate rematch once
                if (q == null) {
                    val rematch = matchedFallback ?: findMatchingStationByCoords(
                        station.lat, station.lon, station.brand, station.address, fuelType
                    )
                    if (rematch != null) {
                        if (rematch.id != targetId) {
                            resolvedId = rematch.id
                            q = try {
                                fetchDetailById(rematch.id, fuelType)
                            } catch (e: Exception) {
                                if (detailErr == null) detailErr = e.message
                                null
                            }
                        }
                        // Fallback to live preview price from get_data_v4.php (requested with f=fuelType.deixtoCode)
                        if (q == null && rematch.previewPrice95 != null && rematch.previewPrice95 in 0.8..3.5) {
                            q = SourcePriceQuote(
                                source = PriceSource.DEIXTO,
                                priceEur = rematch.previewPrice95,
                                fuelName = "${fuelType.shortLabel} (λίστα)",
                                declaredAtEpochMs = null,
                                uploadedAtRaw = null,
                                isRegular95 = true,
                                isTimestampEstimated = true
                            )
                        }
                    }
                }

                DeixtoStationResult(
                    quote = q,
                    resolvedDeixtoId = resolvedId,
                    error = if (q == null) (detailErr ?: "Δεν βρέθηκε ${fuelType.shortLabel}") else null
                )
            } catch (e: Exception) {
                DeixtoStationResult(
                    quote = null,
                    error = e.message ?: "Σφάλμα δικτύου"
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

    private fun parseStationPricesXml(xml: String, fuelType: FuelType = FuelType.UNLEADED_95): SourcePriceQuote? {
        if (xml.isBlank() || !xml.contains("<fuel", ignoreCase = true)) return null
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
                        curPrice = parser.getAttributeValue(null, "pr")?.replace(",", ".")?.toDoubleOrNull() ?: Double.NaN
                        curDu = parser.getAttributeValue(null, "du")?.trim() ?: ""
                    } else if (inFuel) {
                        // Reset child field when dedicated child tag starts (prevents attr + text concat)
                        when (currentTag) {
                            "fn" -> curName = ""
                            "du" -> curDu = ""
                        }
                    }
                }
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> {
                    if (inFuel) {
                        val txt = parser.text?.trim() ?: ""
                        if (txt.isNotEmpty()) {
                            when (currentTag) {
                                "fn" -> curName += txt
                                "pr" -> curPrice = txt.replace(",", ".").toDoubleOrNull() ?: curPrice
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

        val pickBest: (List<ParsedFuel>) -> ParsedFuel? = { list ->
            list.sortedWith(
                compareByDescending<ParsedFuel> { parseAthensTimestampToEpochMs(it.uploadedAt) ?: 0L }
                    .thenBy { it.price }
            ).firstOrNull()
        }

        val matchedFuels = when (fuelType) {
            FuelType.UNLEADED_95 -> fuels.filter { it.type == "1" }
            FuelType.DIESEL -> {
                val byCode = fuels.filter { it.type == "4" && !GeoMatchUtils.isHeatingOrMarineFuel(it.name) }
                if (byCode.isNotEmpty()) byCode else fuels.filter { GeoMatchUtils.looksLikeAutomotiveDiesel(it.name) }
            }
        }
        val regularPool = pickBest(
            matchedFuels.filter { !it.isPremium && GeoMatchUtils.classifyFuelProductTier(it.name, fuelType) <= 1 }
        )
        val softRegular = pickBest(matchedFuels.filter { !it.isPremium })
        val fallbackFuel = pickBest(matchedFuels)
        val chosen = regularPool ?: softRegular ?: fallbackFuel ?: return null

        val epochMs = parseAthensTimestampToEpochMs(chosen.uploadedAt)
        val isRegular = !chosen.isPremium && GeoMatchUtils.classifyFuelProductTier(chosen.name, fuelType) <= 1
        return SourcePriceQuote(
            source = PriceSource.DEIXTO,
            priceEur = chosen.price,
            fuelName = chosen.name.ifBlank { fuelType.fullLabel },
            declaredAtEpochMs = epochMs,
            uploadedAtRaw = chosen.uploadedAt,
            isRegular95 = isRegular,
            isTimestampEstimated = false
        )
    }

    private fun parseAthensTimestampToEpochMs(raw: String): Long? {
        val s = raw.trim().replace(",", " ").replace(Regex("""\s+"""), " ")
        if (s.isBlank()) return null

        runCatching { return OffsetDateTime.parse(s).toInstant().toEpochMilli() }
        runCatching { return Instant.parse(s).toEpochMilli() }

        for (fmt in dtFormats) {
            runCatching {
                val ldt = LocalDateTime.parse(s, fmt)
                return ldt.atZone(GeoMatchUtils.ATHENS_ZONE).toInstant().toEpochMilli()
            }
        }
        return null
    }

    suspend fun searchNearbyRaw(
        lat: Double,
        lon: Double,
        radiusKm: Int = 15,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): List<DeixtoNearbyStation> =
        withContext(Dispatchers.IO) {
            val url = "https://deixto.gr/fuel/get_data_v4.php?" +
                "dev=${URLEncoder.encode(API_DEV, "UTF-8")}" +
                "&lat=$lat&long=$lon&f=${fuelType.deixtoCode}&b=0&d=$radiusKm&p=0" +
                "&dSig=${URLEncoder.encode(API_SIG, "UTF-8")}" +
                "&iLoc=unknown" +
                "&apkSig=${URLEncoder.encode(API_APKSIG, "UTF-8")}"
            val xml = httpGet(url)
            parseNearbyStationsXml(xml, fuelType)
        }

    private suspend fun findMatchingStationByCoords(
        lat: Double,
        lon: Double,
        brand: String,
        address: String,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): DeixtoNearbyStation? {
        // Try tight 4km radius first so dense urban caps (e.g. Athens) never drop the target station
        for (radius in listOf(4, 10, 25)) {
            val candidates = try {
                searchNearbyRaw(lat, lon, radiusKm = radius, fuelType = fuelType)
            } catch (_: Exception) {
                emptyList()
            }
            val matched = candidates
                .mapNotNull { c ->
                    val score = GeoMatchUtils.matchConfidenceScore(
                        lat, lon, brand, address, c.lat, c.lon, c.brand, c.address
                    )
                    if (score != null) c to score else null
                }
                .minByOrNull { it.second }
                ?.first
            if (matched != null) return matched
        }
        return null
    }

    private fun parseNearbyStationsXml(xml: String, fuelType: FuelType = FuelType.UNLEADED_95): List<DeixtoNearbyStation> {
        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xml))

        val out = mutableListOf<DeixtoNearbyStation>()
        var inGs = false
        var id = ""
        var brand = ""
        var address = ""
        var lat = 0.0
        var lon = 0.0
        var price95: Double? = null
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
                    } else if (inGs && currentTag == "ft") {
                        val ftId = parser.getAttributeValue(null, "id") ?: ""
                        if (ftId == fuelType.deixtoCode) {
                            val pr = parser.getAttributeValue(null, "pr")?.replace(",", ".")?.toDoubleOrNull()
                            if (pr != null && (price95 == null || pr < price95!!)) {
                                price95 = pr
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
                                DeixtoNearbyStation(
                                    id = id,
                                    brand = brand.trim().ifBlank { "Πρατήριο" },
                                    address = address.trim(),
                                    lat = lat,
                                    lon = lon,
                                    previewPrice95 = price95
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
        return out
    }

    fun extractCoordsFromText(input: String): Pair<Double, Double>? {
        val trimmed = input.trim()
        Regex("""!3d(-?\d+\.\d+)!4d(-?\d+\.\d+)""").find(trimmed)?.let { m ->
            val la = m.groupValues[1].toDoubleOrNull()
            val lo = m.groupValues[2].toDoubleOrNull()
            if (la != null && lo != null) return la to lo
        }
        Regex("""@(-?\d+\.\d+),(-?\d+\.\d+)""").find(trimmed)?.let { m ->
            val la = m.groupValues[1].toDoubleOrNull()
            val lo = m.groupValues[2].toDoubleOrNull()
            if (la != null && lo != null) return la to lo
        }
        Regex("""[?&](?:q|ll|query)=(-?\d+\.\d+)(?:,|%2C|\s+)(-?\d+\.\d+)""", RegexOption.IGNORE_CASE).find(trimmed)?.let { m ->
            val la = m.groupValues[1].toDoubleOrNull()
            val lo = m.groupValues[2].toDoubleOrNull()
            if (la != null && lo != null) return la to lo
        }
        Regex("""(-?\d{1,2}\.\d{3,})\s*[, ]\s*(-?\d{1,3}\.\d{3,})""").find(trimmed)?.let { m ->
            val la = m.groupValues[1].toDoubleOrNull()
            val lo = m.groupValues[2].toDoubleOrNull()
            if (la != null && lo != null && la in -90.0..90.0 && lo in -180.0..180.0) {
                return la to lo
            }
        }
        return null
    }

    suspend fun resolveGoogleMapsInput(input: String): Pair<Double, Double>? =
        withContext(Dispatchers.IO) {
            extractCoordsFromText(input)?.let { return@withContext it }

            val urlMatch = Regex("""https?://[^\s"'<>]+""").find(input) ?: return@withContext null
            var curUrl = urlMatch.value
            for (hop in 0 until 6) {
                extractCoordsFromText(curUrl)?.let { return@withContext it }
                val conn = try {
                    (URL(curUrl).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = false
                        requestMethod = "GET"
                        connectTimeout = 6000
                        readTimeout = 6000
                        setRequestProperty(
                            "User-Agent",
                            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                        )
                    }
                } catch (_: Exception) {
                    return@withContext null
                }
                val nextLoc = try {
                    val code = conn.responseCode
                    if (code in 300..399) {
                        val loc = conn.getHeaderField("Location")
                        if (loc.isNullOrBlank()) null
                        else URL(URL(curUrl), loc).toString()
                    } else {
                        null
                    }
                } catch (_: Exception) {
                    null
                } finally {
                    conn.disconnect()
                }
                if (nextLoc == null) break
                curUrl = nextLoc
            }
            extractCoordsFromText(curUrl)
        }
}
