package gr.fuelsense.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

object FuelmapClient {
    private const val BASE_URL = "https://fuelmap.gr"
    private const val TILE_ZOOM = 12
    private const val META_TTL_MS = 60_000L
    private const val TILE_TTL_MS = 180_000L
    private const val DETAIL_TTL_MS = 45_000L

    private val metaMutex = Mutex()
    private val requestSemaphore = Semaphore(4)

    @Volatile private var cachedVersion: String? = null
    @Volatile private var cachedVersionAtMs: Long = 0L
    @Volatile private var rateLimitUntilMs: Long = 0L

    private val utcPatterns = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    )

    private val athensTextPatterns = listOf(
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"),
        DateTimeFormatter.ofPattern("dd/MM/yy HH:mm"),
        DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    )

    data class FuelmapTileStation(
        val id: String,
        val brand: String,
        val address: String,
        val lat: Double,
        val lon: Double,
        val previewPrice: Double?
    )

    data class FuelmapStationResult(
        val quote: SourcePriceQuote?,
        val resolvedFuelmapId: String? = null,
        val error: String? = null
    )

    private data class CachedEntry<T>(val savedAtMs: Long, val value: T)

    private val tileCache = ConcurrentHashMap<String, CachedEntry<List<FuelmapTileStation>>>()
    private val rawDetailCache = ConcurrentHashMap<String, CachedEntry<String>>()
    private val tileMutexes = ConcurrentHashMap<String, Mutex>()

    suspend fun warmUpMetaVersion(forceRefresh: Boolean = false) {
        runCatching { getMetaVersion(forceRefresh = forceRefresh) }
    }

    fun clearCaches() {
        rawDetailCache.clear()
        tileCache.clear()
        cachedVersionAtMs = 0L
    }

    private fun httpGetJson(urlStr: String): Pair<Int, String> {
        val now = System.currentTimeMillis()
        if (now < rateLimitUntilMs) {
            throw IllegalStateException("προσωρινό όριο (429)")
        }
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7000
            readTimeout = 7000
            useCaches = false
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            )
            setRequestProperty("Referer", "$BASE_URL/")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Cache-Control", "no-cache")
        }
        return try {
            val code = conn.responseCode
            if (code == 429) {
                val retrySec = conn.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(5L, 120L) ?: 30L
                rateLimitUntilMs = System.currentTimeMillis() + retrySec * 1000L
            }
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            code to body
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun getMetaVersion(forceRefresh: Boolean = false): String {
        metaMutex.withLock {
            val now = System.currentTimeMillis()
            val cur = cachedVersion
            val effectiveTtl = if (forceRefresh) 8_000L else META_TTL_MS
            if (!cur.isNullOrBlank() && (now - cachedVersionAtMs) < effectiveTtl) {
                return cur
            }
            val (code, body) = httpGetJson("$BASE_URL/api/map.php?meta=1")
            if (code !in 200..299) {
                throw IllegalStateException("meta HTTP $code")
            }
            val root = JSONObject(body)
            val version = root.optString("version", "")
            if (version.isBlank()) {
                throw IllegalStateException("λείπει το version")
            }
            if (cur != null && cur != version) {
                tileCache.clear()
                rawDetailCache.clear()
            }
            cachedVersion = version
            cachedVersionAtMs = now
            return version
        }
    }

    private suspend fun fetchTile(
        version: String,
        tx: Int,
        ty: Int,
        forceRefresh: Boolean = false
    ): List<FuelmapTileStation> {
        val key = "$version:$tx:$ty"
        val tileLock = tileMutexes.computeIfAbsent(key) { Mutex() }
        return tileLock.withLock {
            val now = System.currentTimeMillis()
            val effectiveTileTtl = if (forceRefresh) 10_000L else TILE_TTL_MS
            tileCache[key]?.let { if ((now - it.savedAtMs) < effectiveTileTtl) return@withLock it.value }

            val list = requestSemaphore.withPermit {
            val url = "$BASE_URL/api/map.php?z=$TILE_ZOOM&x=$tx&y=$ty&v=${URLEncoder.encode(version, "UTF-8")}"
            val (code, body) = httpGetJson(url)
            if (code !in 200..299) {
                throw IllegalStateException("tile HTTP $code")
            }
            val root = JSONObject(body)
            if (root.has("error")) {
                throw IllegalStateException(root.optString("error", "tile error"))
            }
            val extent = root.optDouble("extent", 16777216.0).takeIf { it > 0.0 } ?: 16777216.0
            val arr = root.optJSONArray("stations") ?: return@withPermit emptyList()
            val parsed = mutableListOf<FuelmapTileStation>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "").trim()
                if (id.isBlank()) continue
                val pArr = o.optJSONArray("p")
                val (lat, lon) = if (pArr != null && pArr.length() >= 2) {
                    GeoMatchUtils.tilePixelToLatLon(
                        TILE_ZOOM, tx, ty,
                        pArr.optDouble(0, 0.0),
                        pArr.optDouble(1, 0.0),
                        extent
                    )
                } else {
                    0.0 to 0.0
                }
                val rawPr = o.optDouble("price", Double.NaN)
                val pr = if (!rawPr.isNaN() && rawPr in 0.8..3.5) rawPr else null
                parsed.add(
                    FuelmapTileStation(
                        id = id,
                        brand = o.optString("brand", "").trim().ifBlank { "Πρατήριο" },
                        address = o.optString("address", "").trim(),
                        lat = lat,
                        lon = lon,
                        previewPrice = pr
                    )
                )
            }
            parsed
        }
            tileCache[key] = CachedEntry(now, list)
            list
        }
    }

    private suspend fun findMatchingTileStation(
        version: String,
        lat: Double,
        lon: Double,
        brand: String,
        address: String,
        forceRefresh: Boolean = false
    ): FuelmapTileStation? {
        val tc = GeoMatchUtils.latLonToTile(lat, lon, TILE_ZOOM)
        val maxTile = (1 shl TILE_ZOOM) - 1

        // Pass 1: center tile + adjacent border tiles
        val dx1 = mutableListOf(0)
        val dy1 = mutableListOf(0)
        if (tc.fracX < 0.30) dx1.add(-1)
        if (tc.fracX > 0.70) dx1.add(1)
        if (tc.fracY < 0.30) dy1.add(-1)
        if (tc.fracY > 0.70) dy1.add(1)
        val pass1Tiles = linkedSetOf<Pair<Int, Int>>()
        for (dx in dx1) {
            for (dy in dy1) {
                val tx = tc.x + dx
                val ty = tc.y + dy
                if (tx in 0..maxTile && ty in 0..maxTile) pass1Tiles.add(tx to ty)
            }
        }

        val pool = mutableListOf<FuelmapTileStation>()
        for ((tx, ty) in pass1Tiles) {
            try {
                pool.addAll(fetchTile(version, tx, ty, forceRefresh = forceRefresh))
            } catch (_: Exception) {
                // Continue with remaining tiles
            }
        }

        fun bestInPool(): FuelmapTileStation? = pool
            .distinctBy { it.id }
            .mapNotNull { c ->
                val score = GeoMatchUtils.matchConfidenceScore(
                    lat, lon, brand, address, c.lat, c.lon, c.brand, c.address
                )
                if (score != null) c to score else null
            }
            .minByOrNull { it.second }
            ?.first

        bestInPool()?.let { return it }

        // Pass 2: expand to full 3x3 tile ring (handles 2-4 km GPS offset across tile boundaries)
        for (dx in -1..1) {
            for (dy in -1..1) {
                val pair = (tc.x + dx) to (tc.y + dy)
                if (pair in pass1Tiles) continue
                if (pair.first !in 0..maxTile || pair.second !in 0..maxTile) continue
                try {
                    pool.addAll(fetchTile(version, pair.first, pair.second, forceRefresh = forceRefresh))
                } catch (_: Exception) {
                    // Continue
                }
            }
        }

        return bestInPool()
    }

    private suspend fun fetchStationDetailById(version: String, fmId: String): Pair<Int, String> {
        return requestSemaphore.withPermit {
            val url = "$BASE_URL/api/station.php?id=${URLEncoder.encode(fmId, "UTF-8")}&v=${
                URLEncoder.encode(version, "UTF-8")
            }"
            httpGetJson(url)
        }
    }

    suspend fun fetchStationQuote(
        station: SavedStation,
        fuelType: FuelType = FuelType.UNLEADED_95,
        forceRefresh: Boolean = false
    ): FuelmapStationResult =
        withContext(Dispatchers.IO) {
            try {
                var activeVersion = getMetaVersion(forceRefresh = forceRefresh)
                var fmId = station.fuelmapId?.takeIf { it.isNotBlank() }
                var resolvedId: String? = null
                var matchedTile: FuelmapTileStation? = null

                if (fmId == null) {
                    val matched = findMatchingTileStation(
                        activeVersion, station.lat, station.lon, station.brand, station.address,
                        forceRefresh = forceRefresh
                    )
                    if (matched != null) {
                        fmId = matched.id
                        resolvedId = matched.id
                        matchedTile = matched
                    } else {
                        return@withContext FuelmapStationResult(
                            quote = null,
                            error = "Δεν βρέθηκε αντιστοίχιση"
                        )
                    }
                }

                val now = System.currentTimeMillis()
                if (!forceRefresh) {
                    rawDetailCache["$activeVersion:$fmId"]?.let { cachedRaw ->
                        if ((now - cachedRaw.savedAtMs) < DETAIL_TTL_MS) {
                            val reParsed = parseStationDetailJson(cachedRaw.value, fuelType)
                            if (reParsed != null) {
                                return@withContext FuelmapStationResult(reParsed, resolvedId, null)
                            }
                        }
                    }
                }

                var (code, body) = fetchStationDetailById(activeVersion, fmId)
                if (code in 200..299 && body.isNotBlank()) {
                    rawDetailCache["$activeVersion:$fmId"] = CachedEntry(now, body)
                }
                var parsedQuote = if (code in 200..299) parseStationDetailJson(body, fuelType) else null

                // Self-healing rematch if station ID/version changed or JSON returned an error
                if (parsedQuote == null) {
                    activeVersion = getMetaVersion(forceRefresh = true)
                    val rematch = findMatchingTileStation(
                        activeVersion, station.lat, station.lon, station.brand, station.address,
                        forceRefresh = true
                    )
                    if (rematch != null) {
                        matchedTile = rematch
                        if (rematch.id != fmId || code !in 200..299) {
                            fmId = rematch.id
                            resolvedId = rematch.id
                            val retry = fetchStationDetailById(activeVersion, fmId)
                            code = retry.first
                            body = retry.second
                            if (code in 200..299 && body.isNotBlank()) {
                                rawDetailCache["$activeVersion:$fmId"] = CachedEntry(now, body)
                            }
                            parsedQuote = if (code in 200..299) parseStationDetailJson(body, fuelType) else null
                        }
                    }
                }

                if (parsedQuote != null) {
                    return@withContext FuelmapStationResult(parsedQuote, resolvedId, null)
                }

                // Fallback to live tile preview price ONLY for Unleaded 95 (map tiles carry 95 prices)
                if (fuelType == FuelType.UNLEADED_95) {
                    val fallbackTile = matchedTile ?: findMatchingTileStation(
                        activeVersion, station.lat, station.lon, station.brand, station.address,
                        forceRefresh = forceRefresh
                    )
                    val tilePrice = fallbackTile?.previewPrice
                    if (tilePrice != null && tilePrice in 0.8..3.5) {
                        val tileQuote = SourcePriceQuote(
                            source = PriceSource.FUELMAP,
                            priceEur = tilePrice,
                            fuelName = "Αμόλυβδη 95 (χάρτης)",
                            declaredAtEpochMs = null,
                            uploadedAtRaw = null,
                            isRegular95 = true,
                            isTimestampEstimated = true
                        )
                        return@withContext FuelmapStationResult(tileQuote, resolvedId ?: fallbackTile.id, null)
                    }
                }

                val errDetail = if (code !in 200..299) {
                    val cleanBody = body.replace(Regex("""\s+"""), " ").take(40)
                    if (cleanBody.isNotBlank()) "HTTP $code ($cleanBody)" else "HTTP $code"
                } else {
                    "Δεν βρέθηκε ${fuelType.shortLabel}"
                }
                FuelmapStationResult(
                    quote = null,
                    resolvedFuelmapId = resolvedId,
                    error = errDetail
                )
            } catch (e: Exception) {
                FuelmapStationResult(
                    quote = null,
                    error = e.message ?: "Σφάλμα δικτύου"
                )
            }
        }

    private data class ParsedOffer(
        val tier: Int,
        val product: String,
        val price: Double,
        val declaredEpochMs: Long?,
        val capturedEpochMs: Long?,
        val rawDeclared: String?
    )

    private fun parseUtcToEpochMs(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val s = raw.trim()
        runCatching { return OffsetDateTime.parse(s).toInstant().toEpochMilli() }
        runCatching { return Instant.parse(s).toEpochMilli() }
        for (fmt in utcPatterns) {
            runCatching {
                val ldt = LocalDateTime.parse(s, fmt)
                return ldt.toInstant(ZoneOffset.UTC).toEpochMilli()
            }
        }
        return null
    }

    private fun parseAthensTextToEpochMs(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val s = raw.trim().replace(",", " ").replace(Regex("""\s+"""), " ")
        parseUtcToEpochMs(s)?.let { return it }
        for (fmt in athensTextPatterns) {
            runCatching {
                val ldt = LocalDateTime.parse(s, fmt)
                return ldt.atZone(GeoMatchUtils.ATHENS_ZONE).toInstant().toEpochMilli()
            }
        }
        return null
    }

    private fun parseStationDetailJson(
        jsonText: String,
        fuelType: FuelType = FuelType.UNLEADED_95
    ): SourcePriceQuote? {
        if (jsonText.isBlank()) return null
        val root = try {
            JSONObject(jsonText)
        } catch (_: Exception) {
            return null
        }
        if (root.has("error")) return null
        val st = root.optJSONObject("station") ?: return null
        val offers = st.optJSONArray("offers") ?: return null

        val primaryList = mutableListOf<ParsedOffer>()
        val nameFallbackList = mutableListOf<ParsedOffer>()

        for (i in 0 until offers.length()) {
            val o = offers.optJSONObject(i) ?: continue
            val code = o.optString("fuel_code", "").trim()
            val product = o.optString("product", fuelType.fullLabel).trim()
            val isPrimaryMatch = when (fuelType) {
                FuelType.UNLEADED_95 -> code == "1"
                FuelType.DIESEL -> code == "4" && !GeoMatchUtils.isHeatingOrMarineFuel(product)
            }
            val isFallbackMatch = !isPrimaryMatch &&
                fuelType == FuelType.DIESEL &&
                GeoMatchUtils.looksLikeAutomotiveDiesel(product)
            if (!isPrimaryMatch && !isFallbackMatch) continue

            val price = o.optDouble("price_eur_per_litre", Double.NaN)
            if (price.isNaN() || price !in 0.8..3.5) continue
            val tier = GeoMatchUtils.classifyFuelProductTier(product, fuelType)
            val declUtcRaw = o.optString("declared_at_utc", "").takeIf { it.isNotBlank() }
            val declTextRaw = o.optString("declared_at_text", "").takeIf { it.isNotBlank() }
            val capRaw = o.optString("captured_at_utc", "").takeIf { it.isNotBlank() }
            val declEpoch = parseUtcToEpochMs(declUtcRaw) ?: parseAthensTextToEpochMs(declTextRaw)
            val capEpoch = parseUtcToEpochMs(capRaw)
            val parsed = ParsedOffer(
                tier = tier,
                product = product.ifBlank { fuelType.fullLabel },
                price = price,
                declaredEpochMs = declEpoch,
                capturedEpochMs = capEpoch,
                rawDeclared = declUtcRaw ?: declTextRaw
            )
            if (isPrimaryMatch) primaryList.add(parsed) else nameFallbackList.add(parsed)
        }

        val matchedList = if (primaryList.isNotEmpty()) primaryList else nameFallbackList
        if (matchedList.isEmpty()) return null

        val regularPool = matchedList.filter { it.tier <= 1 }
        val activePool = if (regularPool.isNotEmpty()) regularPool else matchedList

        // Safe timestamp comparison (no Long.MIN_VALUE subtraction overflow!)
        val chosen = activePool.sortedWith { a, b ->
            val aTs = a.declaredEpochMs ?: a.capturedEpochMs ?: 0L
            val bTs = b.declaredEpochMs ?: b.capturedEpochMs ?: 0L
            val diffMs = bTs - aTs
            val twelveHoursMs = 12L * 3600L * 1000L
            when {
                aTs > 0L && bTs == 0L -> -1
                aTs == 0L && bTs > 0L -> 1
                aTs > 0L && bTs > 0L && abs(diffMs) > twelveHoursMs -> if (diffMs > 0L) 1 else -1
                a.tier != b.tier -> a.tier.compareTo(b.tier)
                bTs != aTs -> bTs.compareTo(aTs)
                else -> a.price.compareTo(b.price)
            }
        }.firstOrNull() ?: return null

        val useDeclared = chosen.declaredEpochMs != null
        val effectiveEpoch = chosen.declaredEpochMs ?: chosen.capturedEpochMs
        return SourcePriceQuote(
            source = PriceSource.FUELMAP,
            priceEur = chosen.price,
            fuelName = chosen.product,
            declaredAtEpochMs = effectiveEpoch,
            uploadedAtRaw = chosen.rawDeclared,
            isRegular95 = (chosen.tier <= 1),
            isTimestampEstimated = !useDeclared && chosen.capturedEpochMs != null
        )
    }

    suspend fun searchNearbyRaw(lat: Double, lon: Double, maxDistanceKm: Double = 25.0): List<FuelmapTileStation> =
        withContext(Dispatchers.IO) {
            val version = getMetaVersion()
            val tc = GeoMatchUtils.latLonToTile(lat, lon, TILE_ZOOM)
            val maxTile = (1 shl TILE_ZOOM) - 1
            val tiles = linkedSetOf<Pair<Int, Int>>()
            val tileSpan = if (maxDistanceKm > 14.0) 1 else 1
            for (dx in -tileSpan..tileSpan) {
                for (dy in -tileSpan..tileSpan) {
                    val tx = tc.x + dx
                    val ty = tc.y + dy
                    if (tx in 0..maxTile && ty in 0..maxTile) tiles.add(tx to ty)
                }
            }

            val all = mutableListOf<FuelmapTileStation>()
            for ((tx, ty) in tiles) {
                try {
                    all.addAll(fetchTile(version, tx, ty))
                } catch (_: Exception) {
                    // Ignore single tile error
                }
            }

            all.distinctBy { it.id }
                .filter { GeoMatchUtils.haversineMeters(lat, lon, it.lat, it.lon) <= maxDistanceKm * 1000.0 }
                .sortedBy { GeoMatchUtils.haversineMeters(lat, lon, it.lat, it.lon) }
        }
}
