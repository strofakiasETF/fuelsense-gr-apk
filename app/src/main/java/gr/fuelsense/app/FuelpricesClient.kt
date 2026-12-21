package gr.fuelsense.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 3rd live price source: Official Ministry of Development Fuel Price Observatory (fuelprices.gr).
 * Dynamically inspects the public CheckPrices form, preserves session cookies, caches area results,
 * and fails gracefully (e.g., if CAPTCHA / 403 / timeout occurs) without impacting deixto.gr or fuelmap.gr.
 */
object FuelpricesClient {
    private val BASE_URLS = listOf(
        "https://www.fuelprices.gr",
        "http://www.fuelprices.gr"
    )
    private const val AREA_CACHE_TTL_MS = 120_000L
    private const val REVERSE_GEO_TTL_MS = 24L * 3600L * 1000L
    private const val CIRCUIT_COOLDOWN_MS = 180_000L

    private val requestSemaphore = Semaphore(2)
    private val formMutex = Mutex()

    @Volatile private var activeBaseUrl: String? = null
    @Volatile private var blockedUntilMs: Long = 0L
    @Volatile private var blockedReason: String? = null

    private data class CachedEntry<T>(val savedAtMs: Long, val value: T)

    data class FuelpricesStationResult(
        val quote: SourcePriceQuote?,
        val resolvedPrefecture: String? = null,
        val resolvedMunicipality: String? = null,
        val error: String? = null
    )

    data class ParsedMinistryRow(
        val brand: String,
        val address: String,
        val fuelName: String,
        val priceEur: Double,
        val declaredEpochMs: Long?,
        val rawDate: String?,
        val tier: Int
    )

    private data class FormOption(val value: String, val label: String)

    private data class ParsedFormMeta(
        val baseUrl: String,
        val actionPath: String,
        val method: String,
        val cookies: Map<String, String>,
        val hiddenInputs: Map<String, String>,
        val fuelSelectName: String?,
        val fuelOptions: List<FormOption>,
        val nomosSelectName: String?,
        val nomosOptions: List<FormOption>,
        val dimosSelectName: String?,
        val dimosOptions: List<FormOption>
    )

    private data class AreaHint(val prefecture: String?, val municipality: String?)

    private val areaRowsCache = ConcurrentHashMap<String, CachedEntry<List<ParsedMinistryRow>>>()
    private val reverseGeoCache = ConcurrentHashMap<String, CachedEntry<AreaHint>>()
    @Volatile private var cachedFormMeta: CachedEntry<ParsedFormMeta>? = null

    private val dtFormats = listOf(
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"),
        DateTimeFormatter.ofPattern("dd/MM/yy HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd/MM/yy HH:mm"),
        DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")
    )

    private val dateOnlyFormats = listOf(
        DateTimeFormatter.ofPattern("dd/MM/yyyy"),
        DateTimeFormatter.ofPattern("dd-MM-yyyy"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd")
    )

    private val KNOWN_BRAND_TOKENS = listOf(
        "SHELL", "ΣΕΛ", "BP", "ΒΡ", "EKO", "ΕΚΟ", "AVIN", "ΑΒΙΝ",
        "ELIN", "ΕΛΙΝ", "AEGEAN", "ΑΙΓΑΙ", "REVOIL", "ΡΕΒΟΙΛ",
        "JETOIL", "ΤΖΕΤ", "ETEKA", "ΕΤΕΚΑ", "CYCLON", "KAOIL", "SILK", "CORAL", "ΑΠ"
    )

    fun clearCaches() {
        areaRowsCache.clear()
        cachedFormMeta = null
        blockedUntilMs = 0L
        blockedReason = null
    }

    private data class HttpResponseData(
        val code: Int,
        val body: String,
        val cookies: Map<String, String>
    )

    private fun mergeCookies(base: Map<String, String>, setCookies: List<String>?): Map<String, String> {
        val out = linkedMapOf<String, String>()
        out.putAll(base)
        setCookies?.forEach { raw ->
            val pair = raw.substringBefore(";").trim()
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val k = pair.substring(0, eq).trim()
                val v = pair.substring(eq + 1).trim()
                if (k.isNotBlank()) out[k] = v
            }
        }
        return out
    }

    private fun httpRequest(
        urlStr: String,
        method: String = "GET",
        cookies: Map<String, String> = emptyMap(),
        formBody: String? = null,
        referer: String? = null,
        timeoutMs: Int = 10000
    ): HttpResponseData {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            useCaches = false
            instanceFollowRedirects = true
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            )
            setRequestProperty("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
            setRequestProperty("Accept-Language", "el-GR,el;q=0.9,en;q=0.5")
            setRequestProperty("Cache-Control", "no-cache")
            if (!referer.isNullOrBlank()) {
                setRequestProperty("Referer", referer)
            }
            if (cookies.isNotEmpty()) {
                setRequestProperty("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            }
            if (method == "POST" && formBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            }
        }
        return try {
            if (method == "POST" && formBody != null) {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(formBody) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
            val contentType = conn.contentType.orEmpty().lowercase()
            val charset = when {
                contentType.contains("windows-1253") || contentType.contains("iso-8859-7") ->
                    runCatching { java.nio.charset.Charset.forName("windows-1253") }.getOrDefault(Charsets.UTF_8)
                else -> Charsets.UTF_8
            }
            val body = String(bytes, charset)
            val updatedCookies = mergeCookies(cookies, conn.headerFields["Set-Cookie"] ?: conn.headerFields["set-cookie"])
            HttpResponseData(code, body, updatedCookies)
        } finally {
            conn.disconnect()
        }
    }

    private fun detectChallengeOrBlock(code: Int, body: String): String? {
        if (code == 403) return "HTTP 403"
        if (code == 429) return "HTTP 429"
        if (code !in 200..299) return "HTTP $code"
        val lo = body.lowercase()
        if (lo.contains("g-recaptcha") || lo.contains("hcaptcha") || lo.contains("captcha")) {
            return "CAPTCHA"
        }
        if (lo.contains("cf-challenge") || lo.contains("just a moment...") || lo.contains("access denied")) {
            return "Προστασία server"
        }
        return null
    }

    private fun decodeHtmlEntities(s: String): String {
        return s
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("""<[^>]+>"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun parseFormMeta(baseUrl: String, html: String, cookies: Map<String, String>): ParsedFormMeta? {
        val formRegex = Regex("""<form\b([^>]*)>([\s\S]*?)</form>""", RegexOption.IGNORE_CASE)
        val forms = formRegex.findAll(html).toList()
        val chosenForm = forms.firstOrNull { f ->
            val inner = f.groupValues[2].lowercase()
            inner.contains("<select") && (inner.contains("nomos") || inner.contains("county") || inner.contains("prod") || inner.contains("fuel"))
        } ?: forms.firstOrNull { it.groupValues[2].lowercase().contains("<select") }

        val formAttrs = chosenForm?.groupValues?.get(1).orEmpty()
        val formHtml = chosenForm?.groupValues?.get(2) ?: html

        val actionMatch = Regex("""action\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(formAttrs)
        val methodMatch = Regex("""method\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(formAttrs)
        val actionPath = actionMatch?.groupValues?.get(1)?.trim().orEmpty().ifBlank { "/CheckPrices" }
        val method = methodMatch?.groupValues?.get(1)?.trim()?.uppercase().orEmpty().ifBlank { "POST" }

        val hidden = linkedMapOf<String, String>()
        val inputRegex = Regex("""<input\b([^>]+)>""", RegexOption.IGNORE_CASE)
        for (m in inputRegex.findAll(formHtml)) {
            val attrs = m.groupValues[1]
            val type = Regex("""type\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(attrs)?.groupValues?.get(1)?.lowercase()
            if (type == "hidden") {
                val name = Regex("""name\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(attrs)?.groupValues?.get(1)
                val value = Regex("""value\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE).find(attrs)?.groupValues?.get(1) ?: ""
                if (!name.isNullOrBlank()) hidden[name] = value
            }
        }

        val selectRegex = Regex("""<select\b([^>]*)>([\s\S]*?)</select>""", RegexOption.IGNORE_CASE)
        val optionRegex = Regex("""<option\b([^>]*)>([\s\S]*?)</option>""", RegexOption.IGNORE_CASE)

        var fuelName: String? = null
        var fuelOpts = emptyList<FormOption>()
        var nomosName: String? = null
        var nomosOpts = emptyList<FormOption>()
        var dimosName: String? = null
        var dimosOpts = emptyList<FormOption>()

        for (sm in selectRegex.findAll(formHtml)) {
            val sAttrs = sm.groupValues[1]
            val sBody = sm.groupValues[2]
            val name = Regex("""name\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(sAttrs)?.groupValues?.get(1)
                ?: Regex("""id\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(sAttrs)?.groupValues?.get(1)
                ?: continue
            val opts = optionRegex.findAll(sBody).mapNotNull { om ->
                val oAttrs = om.groupValues[1]
                val valMatch = Regex("""value\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE).find(oAttrs)
                val v = valMatch?.groupValues?.get(1)?.trim() ?: ""
                val lbl = decodeHtmlEntities(om.groupValues[2])
                if (v.isBlank() && lbl.isBlank()) null else FormOption(v, lbl)
            }.toList()

            val nLo = name.lowercase()
            val sampleLabels = opts.take(8).joinToString(" ") { GeoMatchUtils.stripAccentsUpper(it.label) }
            when {
                nLo.contains("prod") || nLo.contains("fuel") || nLo.contains("eidos") ||
                    sampleLabels.contains("ΑΜΟΛΥΒΔ") || sampleLabels.contains("95") -> {
                    fuelName = name
                    fuelOpts = opts
                }
                nLo.contains("nomos") || nLo.contains("county") || nLo.contains("pref") || nLo.contains("dd") && nomosName == null ||
                    sampleLabels.contains("ΑΤΤΙΚ") || sampleLabels.contains("ΘΕΣΣΑΛΟΝΙΚ") -> {
                    if (nomosName == null) {
                        nomosName = name
                        nomosOpts = opts
                    }
                }
                nLo.contains("dimos") || nLo.contains("mun") -> {
                    dimosName = name
                    dimosOpts = opts
                }
            }
        }

        if (nomosName == null && fuelName == null) return null
        return ParsedFormMeta(
            baseUrl = baseUrl,
            actionPath = actionPath,
            method = method,
            cookies = cookies,
            hiddenInputs = hidden,
            fuelSelectName = fuelName,
            fuelOptions = fuelOpts,
            nomosSelectName = nomosName,
            nomosOptions = nomosOpts,
            dimosSelectName = dimosName,
            dimosOptions = dimosOpts
        )
    }

    private suspend fun loadFormMeta(forceRefresh: Boolean): Pair<ParsedFormMeta?, String?> {
        formMutex.withLock {
            val now = System.currentTimeMillis()
            if (!forceRefresh) {
                cachedFormMeta?.let {
                    if ((now - it.savedAtMs) < AREA_CACHE_TTL_MS * 3) return it.value to null
                }
            }

            val candidates = activeBaseUrl?.let { listOf(it) + BASE_URLS.filterNot { u -> u == it } } ?: BASE_URLS
            var lastErr: String? = null
            for (base in candidates) {
                for (path in listOf("/CheckPrices", "/check_prices.view", "/")) {
                    try {
                        val resp = httpRequest("$base$path", method = "GET", timeoutMs = 9000)
                        val challenge = detectChallengeOrBlock(resp.code, resp.body)
                        if (challenge != null) {
                            lastErr = challenge
                            if (challenge == "CAPTCHA" || challenge == "HTTP 403" || challenge == "Προστασία server") {
                                blockedUntilMs = System.currentTimeMillis() + CIRCUIT_COOLDOWN_MS
                                blockedReason = challenge
                                return null to challenge
                            }
                            continue
                        }
                        val meta = parseFormMeta(base, resp.body, resp.cookies)
                        if (meta != null) {
                            activeBaseUrl = base
                            cachedFormMeta = CachedEntry(now, meta)
                            return meta to null
                        }
                    } catch (e: Exception) {
                        lastErr = e.message?.take(30) ?: "Σφάλμα σύνδεσης"
                    }
                }
            }
            return null to (lastErr ?: "Μη διαθέσιμη φόρμα")
        }
    }

    private fun reverseGeocodeArea(lat: Double, lon: Double): AreaHint {
        if (lat == 0.0 || lon == 0.0) return AreaHint(null, null)
        val gridKey = "${(lat * 20.0).roundToInt()}_${(lon * 20.0).roundToInt()}"
        val now = System.currentTimeMillis()
        reverseGeoCache[gridKey]?.let {
            if ((now - it.savedAtMs) < REVERSE_GEO_TTL_MS) return it.value
        }

        val hint = runCatching {
            val url = "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=$lat&lon=$lon&accept-language=el&zoom=12"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7000
                readTimeout = 7000
                setRequestProperty("User-Agent", "FuelSenseGR/2.7 (Android Fuel Tracker)")
                setRequestProperty("Accept", "application/json")
            }
            val body = try {
                if (conn.responseCode !in 200..299) return@runCatching AreaHint(null, null)
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                conn.disconnect()
            }
            val addr = JSONObject(body).optJSONObject("address") ?: return@runCatching AreaHint(null, null)
            val pref = listOf("county", "state_district", "state")
                .mapNotNull { addr.optString(it, "").trim().ifBlank { null } }
                .firstOrNull()
            val mun = listOf("municipality", "city", "town", "suburb")
                .mapNotNull { addr.optString(it, "").trim().ifBlank { null } }
                .firstOrNull()
            AreaHint(pref, mun)
        }.getOrDefault(AreaHint(null, null))

        reverseGeoCache[gridKey] = CachedEntry(now, hint)
        return hint
    }

    private fun matchDropdownOption(options: List<FormOption>, hints: List<String>): FormOption? {
        val validOpts = options.filter { it.value.isNotBlank() && it.value != "0" && it.value != "-1" }
        if (validOpts.isEmpty()) return null

        val cleanHints = hints
            .map { GeoMatchUtils.stripAccentsUpper(it) }
            .filter { it.length >= 3 }
        if (cleanHints.isEmpty()) return null

        val noiseWords = setOf("ΝΟΜΑΡΧΙΑ", "ΝΟΜΟΣ", "ΠΕΡΙΦΕΡΕΙΑΚΗ", "ΕΝΟΤΗΤΑ", "ΔΗΜΟΣ", "ΠΕΡΙΦΕΡΕΙΑ")

        var bestOpt: FormOption? = null
        var bestScore = 0
        for (opt in validOpts) {
            val optUpper = GeoMatchUtils.stripAccentsUpper(opt.label)
            val optTokens = Regex("""[A-ZΑ-Ω]{4,}""").findAll(optUpper)
                .map { it.value }
                .filterNot { it in noiseWords }
                .toList()
            var score = 0
            for (h in cleanHints) {
                if (optUpper == h) score += 100
                else if (optUpper.contains(h) || h.contains(optUpper)) score += 60
                val hTokens = Regex("""[A-ZΑ-Ω]{4,}""").findAll(h)
                    .map { it.value }
                    .filterNot { it in noiseWords }
                    .toList()
                for (ht in hTokens) {
                    if (optTokens.any { ot -> ot == ht || (minOf(ot.length, ht.length) >= 5 && ot.substring(0, 5) == ht.substring(0, 5)) }) {
                        score += 25
                    }
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestOpt = opt
            }
        }
        return if (bestScore >= 25) bestOpt else null
    }

    private fun parseTimestampAthens(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val s = raw.trim().replace(",", " ").replace(Regex("""\s+"""), " ")
        runCatching { return OffsetDateTime.parse(s).toInstant().toEpochMilli() }
        runCatching { return Instant.parse(s).toEpochMilli() }
        for (fmt in dtFormats) {
            runCatching {
                val ldt = LocalDateTime.parse(s, fmt)
                return ldt.atZone(GeoMatchUtils.ATHENS_ZONE).toInstant().toEpochMilli()
            }
        }
        for (fmt in dateOnlyFormats) {
            runCatching {
                val ld = LocalDate.parse(s, fmt)
                return ld.atStartOfDay(GeoMatchUtils.ATHENS_ZONE).toInstant().toEpochMilli()
            }
        }
        return null
    }

    private fun extractBrandFromCells(cells: List<String>): String {
        for (c in cells) {
            val up = GeoMatchUtils.stripAccentsUpper(c)
            if (KNOWN_BRAND_TOKENS.any { tok -> up.contains(tok) }) {
                return c.trim()
            }
        }
        return cells.firstOrNull { it.length in 2..30 }?.trim().orEmpty()
    }

    /**
     * Parses station price rows from either JSON or HTML table response.
     */
    internal fun parsePriceRows(body: String): List<ParsedMinistryRow> {
        val trimmed = body.trim()
        if (trimmed.isBlank()) return emptyList()

        // 1. JSON response support
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            val parsedJson = runCatching { parseJsonRows(trimmed) }.getOrDefault(emptyList())
            if (parsedJson.isNotEmpty()) return parsedJson
        }

        // 2. HTML <table> / <tr> / <td> parser
        val out = mutableListOf<ParsedMinistryRow>()
        val trRegex = Regex("""<tr\b[^>]*>([\s\S]*?)</tr>""", RegexOption.IGNORE_CASE)
        val tdRegex = Regex("""<td\b[^>]*>([\s\S]*?)</td>""", RegexOption.IGNORE_CASE)
        val priceRegex = Regex("""\b([12][.,]\d{3})\b""")
        val dtRegex = Regex("""(\d{2}[/-]\d{2}[/-]\d{2,4}(?:\s+\d{2}:\d{2}(?::\d{2})?)?|\d{4}-\d{2}-\d{2}(?:[T\s]\d{2}:\d{2}(?::\d{2})?)?)""")

        for (tr in trRegex.findAll(trimmed)) {
            val cells = tdRegex.findAll(tr.groupValues[1])
                .map { decodeHtmlEntities(it.groupValues[1]) }
                .filter { it.isNotBlank() }
                .toList()
            if (cells.size < 3) continue

            var priceEur: Double? = null
            var dateEpoch: Long? = null
            var rawDate: String? = null
            var fuelName = "Αμόλυβδη 95"
            val textCells = mutableListOf<String>()

            for (cell in cells) {
                val pm = priceRegex.find(cell)
                if (priceEur == null && pm != null && cell.length <= 16) {
                    val pVal = pm.groupValues[1].replace(",", ".").toDoubleOrNull()
                    if (pVal != null && pVal in 0.80..3.50) {
                        priceEur = pVal
                        continue
                    }
                }
                val dm = dtRegex.find(cell)
                if (dateEpoch == null && dm != null && cell.length <= 32) {
                    val parsedDt = parseTimestampAthens(dm.groupValues[1])
                    if (parsedDt != null) {
                        dateEpoch = parsedDt
                        rawDate = dm.groupValues[1]
                        continue
                    }
                }
                val up = GeoMatchUtils.stripAccentsUpper(cell)
                if (up.contains("95") || up.contains("ΑΜΟΛΥΒΔ") || up.contains("UNLEADED")) {
                    fuelName = cell
                }
                textCells.add(cell)
            }

            val finalPrice = priceEur ?: continue
            val brand = extractBrandFromCells(textCells)
            val address = textCells.joinToString(" ")
            val tier = GeoMatchUtils.classify95ProductTier(fuelName)
            out.add(
                ParsedMinistryRow(
                    brand = brand,
                    address = address,
                    fuelName = fuelName,
                    priceEur = finalPrice,
                    declaredEpochMs = dateEpoch,
                    rawDate = rawDate,
                    tier = tier
                )
            )
        }
        return out
    }

    private fun parseJsonRows(jsonText: String): List<ParsedMinistryRow> {
        val arr = if (jsonText.startsWith("[")) {
            JSONArray(jsonText)
        } else {
            val root = JSONObject(jsonText)
            root.optJSONArray("stations")
                ?: root.optJSONArray("data")
                ?: root.optJSONArray("prices")
                ?: return emptyList()
        }
        val out = mutableListOf<ParsedMinistryRow>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val pr = listOf("price", "price_eur_per_litre", "gasPrice", "pr")
                .mapNotNull { k -> o.optString(k, "").replace(",", ".").toDoubleOrNull() }
                .firstOrNull { it in 0.80..3.50 } ?: continue
            val brand = listOf("brand", "company", "trademark", "br")
                .mapNotNull { k -> o.optString(k, "").trim().ifBlank { null } }
                .firstOrNull().orEmpty()
            val addr = listOf("address", "gasStationAddress", "ad")
                .mapNotNull { k -> o.optString(k, "").trim().ifBlank { null } }
                .firstOrNull().orEmpty()
            val fuel = listOf("product", "fuelName", "fuel", "fn")
                .mapNotNull { k -> o.optString(k, "").trim().ifBlank { null } }
                .firstOrNull() ?: "Αμόλυβδη 95"
            val rawDt = listOf("declared_at_utc", "date", "priceDate", "updatedAt", "du")
                .mapNotNull { k -> o.optString(k, "").trim().ifBlank { null } }
                .firstOrNull()
            out.add(
                ParsedMinistryRow(
                    brand = brand,
                    address = addr,
                    fuelName = fuel,
                    priceEur = pr,
                    declaredEpochMs = parseTimestampAthens(rawDt),
                    rawDate = rawDt,
                    tier = GeoMatchUtils.classify95ProductTier(fuel)
                )
            )
        }
        return out
    }

    suspend fun fetchStationQuote(
        station: SavedStation,
        forceRefresh: Boolean = false
    ): FuelpricesStationResult =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            if (!forceRefresh && now < blockedUntilMs) {
                return@withContext FuelpricesStationResult(
                    quote = null,
                    error = blockedReason ?: "Προσωρινά μη διαθέσιμο"
                )
            }

            try {
                // 1. Resolve prefecture/municipality hints (saved metadata -> Nominatim -> address)
                var prefHint = station.prefecture
                var munHint = station.municipality
                var resolvedPref: String? = null
                var resolvedMun: String? = null

                if (prefHint.isNullOrBlank()) {
                    val rev = reverseGeocodeArea(station.lat, station.lon)
                    if (!rev.prefecture.isNullOrBlank()) {
                        prefHint = rev.prefecture
                        resolvedPref = rev.prefecture
                    }
                    if (munHint.isNullOrBlank() && !rev.municipality.isNullOrBlank()) {
                        munHint = rev.municipality
                        resolvedMun = rev.municipality
                    }
                }

                // 2. Load CheckPrices form metadata + session cookie
                val (meta, formErr) = loadFormMeta(forceRefresh = forceRefresh)
                if (meta == null) {
                    return@withContext FuelpricesStationResult(
                        quote = null,
                        resolvedPrefecture = resolvedPref,
                        resolvedMunicipality = resolvedMun,
                        error = formErr ?: "Μη διαθέσιμο"
                    )
                }

                // 3. Pick fuel=95 option and matching prefecture option
                val fuelOpt = meta.fuelOptions.firstOrNull { opt ->
                    val up = GeoMatchUtils.stripAccentsUpper(opt.label)
                    up.contains("95") && !up.contains("100") && !up.contains("98")
                } ?: meta.fuelOptions.firstOrNull { it.value == "1" }

                val areaHints = listOfNotNull(prefHint, munHint, station.address)
                val nomosOpt = matchDropdownOption(meta.nomosOptions, areaHints)
                if (meta.nomosSelectName != null && nomosOpt == null) {
                    return@withContext FuelpricesStationResult(
                        quote = null,
                        resolvedPrefecture = resolvedPref,
                        resolvedMunicipality = resolvedMun,
                        error = "Δεν αντιστοιχίστηκε νομός"
                    )
                }

                val cacheKey = "${nomosOpt?.value ?: "all"}:${fuelOpt?.value ?: "1"}"
                val cachedRows = if (!forceRefresh) {
                    areaRowsCache[cacheKey]?.takeIf { (now - it.savedAtMs) < AREA_CACHE_TTL_MS }?.value
                } else {
                    null
                }
                val rows: List<ParsedMinistryRow> = cachedRows ?: requestSemaphore.withPermit {
                    // Double-check cache after acquiring permit
                    if (!forceRefresh) {
                        areaRowsCache[cacheKey]?.takeIf { (System.currentTimeMillis() - it.savedAtMs) < AREA_CACHE_TTL_MS }?.value
                            ?.let { return@withPermit it }
                    }

                    val params = linkedMapOf<String, String>()
                    params.putAll(meta.hiddenInputs)
                    meta.fuelSelectName?.let { fn -> params[fn] = fuelOpt?.value ?: "1" }
                    meta.nomosSelectName?.let { nn -> if (nomosOpt != null) params[nn] = nomosOpt.value }
                    meta.dimosSelectName?.let { dn ->
                        matchDropdownOption(meta.dimosOptions, listOfNotNull(munHint, station.address))?.let { dOpt ->
                            params[dn] = dOpt.value
                        }
                    }

                    val encodedParams = params.entries.joinToString("&") { (k, v) ->
                        "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
                    }
                    val targetUrl = when {
                        meta.actionPath.startsWith("http", ignoreCase = true) -> meta.actionPath
                        meta.actionPath.startsWith("/") -> "${meta.baseUrl}${meta.actionPath}"
                        else -> "${meta.baseUrl}/${meta.actionPath}"
                    }

                    val resp = if (meta.method == "GET") {
                        val sep = if (targetUrl.contains("?")) "&" else "?"
                        httpRequest(
                            urlStr = if (encodedParams.isNotBlank()) "$targetUrl$sep$encodedParams" else targetUrl,
                            method = "GET",
                            cookies = meta.cookies,
                            referer = "${meta.baseUrl}/CheckPrices"
                        )
                    } else {
                        httpRequest(
                            urlStr = targetUrl,
                            method = "POST",
                            cookies = meta.cookies,
                            formBody = encodedParams,
                            referer = "${meta.baseUrl}/CheckPrices"
                        )
                    }

                    val challenge = detectChallengeOrBlock(resp.code, resp.body)
                    if (challenge != null) {
                        if (challenge == "CAPTCHA" || challenge == "HTTP 403" || challenge == "Προστασία server") {
                            blockedUntilMs = System.currentTimeMillis() + CIRCUIT_COOLDOWN_MS
                            blockedReason = challenge
                        }
                        throw IllegalStateException(challenge)
                    }

                    val parsed = parsePriceRows(resp.body)
                    if (parsed.isNotEmpty()) {
                        areaRowsCache[cacheKey] = CachedEntry(System.currentTimeMillis(), parsed)
                    }
                    parsed
                }

                if (rows.isEmpty()) {
                    return@withContext FuelpricesStationResult(
                        quote = null,
                        resolvedPrefecture = resolvedPref,
                        resolvedMunicipality = resolvedMun,
                        error = "Κενός πίνακας"
                    )
                }

                // 4. Match station by brand + address (preferring regular 95 and newest date)
                val scoredMatches = rows.mapNotNull { row ->
                    val score = GeoMatchUtils.matchByBrandAndAddress(
                        targetBrand = station.brand,
                        targetAddress = station.address,
                        candBrand = row.brand,
                        candAddress = row.address
                    )
                    if (score != null) row to score else null
                }

                if (scoredMatches.isEmpty()) {
                    return@withContext FuelpricesStationResult(
                        quote = null,
                        resolvedPrefecture = resolvedPref,
                        resolvedMunicipality = resolvedMun,
                        error = "Δεν βρέθηκε αντιστοίχιση"
                    )
                }

                val regularMatches = scoredMatches.filter { it.first.tier <= 1 }
                val activeMatches = if (regularMatches.isNotEmpty()) regularMatches else scoredMatches

                val bestMatch = activeMatches.sortedWith { a, b ->
                    val scoreDiff = a.second - b.second
                    if (abs(scoreDiff) > 500.0) {
                        scoreDiff.compareTo(0.0)
                    } else {
                        val aTs = a.first.declaredEpochMs ?: 0L
                        val bTs = b.first.declaredEpochMs ?: 0L
                        if (aTs != bTs) bTs.compareTo(aTs)
                        else a.first.priceEur.compareTo(b.first.priceEur)
                    }
                }.first().first

                val quote = SourcePriceQuote(
                    source = PriceSource.FUELPRICES,
                    priceEur = bestMatch.priceEur,
                    fuelName = bestMatch.fuelName.ifBlank { "Αμόλυβδη 95" },
                    declaredAtEpochMs = bestMatch.declaredEpochMs,
                    uploadedAtRaw = bestMatch.rawDate,
                    isRegular95 = (bestMatch.tier <= 1),
                    isTimestampEstimated = false
                )
                FuelpricesStationResult(
                    quote = quote,
                    resolvedPrefecture = resolvedPref,
                    resolvedMunicipality = resolvedMun,
                    error = null
                )
            } catch (e: Exception) {
                FuelpricesStationResult(
                    quote = null,
                    error = e.message?.take(28) ?: "Σφάλμα δικτύου"
                )
            }
        }
}
