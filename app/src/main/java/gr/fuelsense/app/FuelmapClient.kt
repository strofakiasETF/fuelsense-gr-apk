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
import java.time.OffsetDateTime
import java.util.concurrent.ConcurrentHashMap

object FuelmapClient {
    private const val BASE_URL = "https://fuelmap.gr"
    private const val TILE_ZOOM = 12
    private const val META_TTL_MS = 60_000L
    private const val TILE_TTL_MS = 300_000L
    private const val DETAIL_TTL_MS = 60_000L

    private val metaMutex = Mutex()
    private val requestSemaphore = Semaphore(4)

    @Volatile private var cachedVersion: String? = null
    @Volatile private var cachedVersionAtMs: Long = 0L
    @Volatile private var rateLimitUntilMs: Long = 0L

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
    private val detailCache = ConcurrentHashMap<String, CachedEntry<SourcePriceQuote>>()

    private fun httpGetJson(urlStr: String): Pair<Int, String> {
        val now = System.currentTimeMillis()
        if (now < rateLimitUntilMs) {
            throw IllegalStateException("fuelmap.gr προσωρινό όριο (429)")
        }
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12000
            readTimeout = 12000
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
            if (!forceRefresh && !cur.isNullOrBlank() && (now - cachedVersionAtMs) < META_TTL_MS) {
                return cur
            }
            val (code, body) = httpGetJson("$BASE_URL/api/map.php?meta=1")
            if (code !in 200..299) {
                throw IllegalStateException("fuelmap meta HTTP $code")
            }
            val root = JSONObject(body)
            val version = root.optString("version", "")
            if (version.isBlank()) {
                throw IllegalStateException("fuelmap: λείπει το version")
            }
            if (cur != null && cur != version) {
                tileCache.clear()
                detailCache.clear()
            }
            cachedVersion = version
            cachedVersionAtMs = now
            return version
        }
    }

    private suspend fun fetchTile(version: String, tx: Int, ty: Int): List<FuelmapTileStation> {
        val key = "$version:$tx:$ty"
        val now = System.currentTimeMillis()
        tileCache[key]?.let { if ((now - it.savedAtMs) < TILE_TTL_MS) return it.value }

        val list = requestSemaphore.withPermit {
            val url = "$BASE_URL/api/map.php?z=$TILE_ZOOM&x=$tx&y=$ty&v=${URLEncoder.encode(version, "UTF-8")}"
            val (code, body) = httpGetJson(url)
            if (code !in 200..299) {
                throw IllegalStateException("fuelmap tile HTTP $code")
            }
            val root = JSONObject(body)
            if (root.has("error")) {
                throw IllegalStateException(root.optString("error", "fuelmap tile error"))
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
        return list
    }

    private suspend fun findMatchingTileStation(
        version: String,
        lat: Double,
        lon: Double,
        brand: String,
        address: String
    ): FuelmapTileStation? {
        val tc = GeoMatchUtils.latLonToTile(lat, lon, TILE_ZOOM)
        val tilesToTry = linkedSetOf(tc.x to tc.y)
        if (tc.fracX < 0.16) tilesToTry.add((tc.x - 1) to tc.y)
        if (tc.fracX > 0.84) tilesToTry.add((tc.x + 1) to tc.y)
        if (tc.fracY < 0.16) tilesToTry.add(tc.x to (tc.y - 1))
        if (tc.fracY > 0.84) tilesToTry.add(tc.x to (tc.y + 1))

        val maxTile = (1 shl TILE_ZOOM) - 1
        val pool = mutableListOf<FuelmapTileStation>()
        for ((tx, ty) in tilesToTry) {
            if (tx !in 0..maxTile || ty !in 0..maxTile) continue
            try {
                pool.addAll(fetchTile(version, tx, ty))
            } catch (_: Exception) {
                // Αν αποτύχει γειτονικό tile, συνεχίζουμε με τα υπόλοιπα
            }
        }

        return pool
            .distinctBy { it.id }
            .mapNotNull { c ->
                val score = GeoMatchUtils.matchConfidenceScore(
                    lat, lon, brand, address, c.lat, c.lon, c.brand, c.address
                )
                if (score != null) c to score else null
            }
            .minByOrNull { it.second }
            ?.first
    }

    private suspend fun fetchStationDetailById(version: String, fmId: String): Pair<Int, String> {
        return requestSemaphore.withPermit {
            val url = "$BASE_URL/api/station.php?id=${URLEncoder.encode(fmId, "UTF-8")}&v=${
                URLEncoder.encode(version, "UTF-8")
            }"
            httpGetJson(url)
        }
    }

    suspend fun fetchStationQuote(station: SavedStation): FuelmapStationResult =
        withContext(Dispatchers.IO) {
            try {
                var activeVersion = getMetaVersion()
                var fmId = station.fuelmapId?.takeIf { it.isNotBlank() }
                var resolvedId: String? = null

                if (fmId == null) {
                    val matched = findMatchingTileStation(
                        activeVersion, station.lat, station.lon, station.brand, station.address
                    )
                    if (matched != null) {
                        fmId = matched.id
                        resolvedId = matched.id
                    } else {
                        return@withContext FuelmapStationResult(
                            quote = null,
                            error = "Δεν αντιστοιχίστηκε στο fuelmap.gr"
                        )
                    }
                }

                val now = System.currentTimeMillis()
                detailCache["$activeVersion:$fmId"]?.let {
                    if ((now - it.savedAtMs) < DETAIL_TTL_MS) {
                        return@withContext FuelmapStationResult(it.value, resolvedId, null)
                    }
                }

                var (code, body) = fetchStationDetailById(activeVersion, fmId)
                // Αν το fuelmap άλλαξε station hash ή version, κάνουμε 1 αυτόματη επανα-αντιστοίχιση
                if (code == 400 || code == 404 || body.contains("Invalid API parameters", ignoreCase = true)) {
                    activeVersion = getMetaVersion(forceRefresh = true)
                    val rematch = findMatchingTileStation(
                        activeVersion, station.lat, station.lon, station.brand, station.address
                    )
                    if (rematch != null) {
                        fmId = rematch.id
                        resolvedId = rematch.id
                        val retry = fetchStationDetailById(activeVersion, fmId)
                        code = retry.first
                        body = retry.second
                    }
                }

                if (code !in 200..299) {
                    return@withContext FuelmapStationResult(
                        quote = null,
                        error = "fuelmap HTTP $code"
                    )
                }

                val q = parseStationDetailJson(body)
                if (q != null) {
                    detailCache["$activeVersion:$fmId"] = CachedEntry(now, q)
                    FuelmapStationResult(q, resolvedId, null)
                } else {
                    FuelmapStationResult(null, resolvedId, "Δεν βρέθηκε 95 στο fuelmap.gr")
                }
            } catch (e: Exception) {
                FuelmapStationResult(
                    quote = null,
                    error = e.message ?: "Σφάλμα fuelmap.gr"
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

    private fun parseIsoUtcToEpochMs(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val s = raw.trim()
        return try {
            OffsetDateTime.parse(s).toInstant().toEpochMilli()
        } catch (_: Exception) {
            try {
                Instant.parse(s).toEpochMilli()
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun parseStationDetailJson(jsonText: String): SourcePriceQuote? {
        val root = JSONObject(jsonText)
        if (root.has("error")) return null
        val st = root.optJSONObject("station") ?: return null
        val offers = st.optJSONArray("offers") ?: return null

        val list95 = mutableListOf<ParsedOffer>()
        for (i in 0 until offers.length()) {
            val o = offers.optJSONObject(i) ?: continue
            val code = o.optString("fuel_code", "").trim()
            if (code != "1") continue
            val price = o.optDouble("price_eur_per_litre", Double.NaN)
            if (price.isNaN() || price !in 0.8..3.5) continue
            val product = o.optString("product", "Αμόλυβδη 95").trim()
            val tier = GeoMatchUtils.classify95ProductTier(product)
            val declRaw = o.optString("declared_at_utc", "").takeIf { it.isNotBlank() }
            val capRaw = o.optString("captured_at_utc", "").takeIf { it.isNotBlank() }
            list95.add(
                ParsedOffer(
                    tier = tier,
                    product = product.ifBlank { "Αμόλυβδη 95" },
                    price = price,
                    declaredEpochMs = parseIsoUtcToEpochMs(declRaw),
                    capturedEpochMs = parseIsoUtcToEpochMs(capRaw),
                    rawDeclared = declRaw ?: o.optString("declared_at_text", "").takeIf { it.isNotBlank() }
                )
            )
        }
        if (list95.isEmpty()) return null

        val bestTier = list95.minOf { it.tier }
        val chosen = list95
            .filter { it.tier == bestTier }
            .sortedWith(
                compareByDescending<ParsedOffer> { it.declaredEpochMs ?: it.capturedEpochMs ?: Long.MIN_VALUE }
                    .thenBy { it.price }
            )
            .firstOrNull() ?: return null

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

    suspend fun searchNearbyRaw(lat: Double, lon: Double, maxDistanceKm: Double = 8.0): List<FuelmapTileStation> =
        withContext(Dispatchers.IO) {
            val version = getMetaVersion()
            val tc = GeoMatchUtils.latLonToTile(lat, lon, TILE_ZOOM)
            val tiles = linkedSetOf(tc.x to tc.y)
            if (tc.fracX < 0.30) tiles.add((tc.x - 1) to tc.y)
            if (tc.fracX > 0.70) tiles.add((tc.x + 1) to tc.y)
            if (tc.fracY < 0.30) tiles.add(tc.x to (tc.y - 1))
            if (tc.fracY > 0.70) tiles.add(tc.x to (tc.y + 1))

            val maxTile = (1 shl TILE_ZOOM) - 1
            val all = mutableListOf<FuelmapTileStation>()
            for ((tx, ty) in tiles.take(4)) {
                if (tx !in 0..maxTile || ty !in 0..maxTile) continue
                try {
                    all.addAll(fetchTile(version, tx, ty))
                } catch (_: Exception) {
                    // Αγνοούμε μεμονωμένο σφάλμα tile
                }
            }

            all.distinctBy { it.id }
                .filter { GeoMatchUtils.haversineMeters(lat, lon, it.lat, it.lon) <= maxDistanceKm * 1000.0 }
                .sortedBy { GeoMatchUtils.haversineMeters(lat, lon, it.lat, it.lon) }
        }
}
