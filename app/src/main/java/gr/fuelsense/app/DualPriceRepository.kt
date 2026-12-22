package gr.fuelsense.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

object DualPriceRepository {

    data class RefreshBatchResult(
        val quotes: List<LiveStationQuote>,
        val updatedStations: List<SavedStation>
    )

    private fun formatSourceMini(label: String, q: SourcePriceQuote?, err: String?): String {
        if (q != null) {
            val dt = if (q.declaredAtEpochMs != null) {
                val (nice, _) = GeoMatchUtils.formatTimestampAthens(q.declaredAtEpochMs, q.isTimestampEstimated)
                // Keep compact "dd/MM HH:mm" part
                nice.substringBefore(" (")
            } else {
                "λίστα"
            }
            return String.format(Locale.US, "%s: %.3f€ (%s)", label, q.priceEur, dt)
        }
        return "$label: ${err?.take(28) ?: "—"}"
    }

    fun selectLatestQuote(
        station: SavedStation,
        deixtoQuote: SourcePriceQuote?,
        fuelmapQuote: SourcePriceQuote?,
        manualEntry: ManualPriceEntry?,
        cachedEntry: CachedStationQuote?,
        deixtoError: String?,
        fuelmapError: String?
    ): LiveStationQuote {
        val manualQuote = manualEntry?.let {
            SourcePriceQuote(
                source = PriceSource.MANUAL,
                priceEur = it.priceEur,
                fuelName = "Χειροκίνητη καταχώριση (95)",
                declaredAtEpochMs = it.updatedAtEpochMs,
                uploadedAtRaw = null,
                isRegular95 = true,
                isTimestampEstimated = false
            )
        }

        val debugLine = listOf(
            formatSourceMini("deixto", deixtoQuote, deixtoError),
            formatSourceMini("fuelmap", fuelmapQuote, fuelmapError)
        ).joinToString(" · ")

        val onlineSuccessCount = listOfNotNull(deixtoQuote, fuelmapQuote).size
        val allCandidates = listOfNotNull(deixtoQuote, fuelmapQuote, manualQuote)

        val regularCandidates = allCandidates.filter { it.isRegular95 }
        val pool = if (regularCandidates.isNotEmpty()) regularCandidates else allCandidates

        // Fixed recency comparator:
        // Compare actual timestamps FIRST. Only prefer exact (non-estimated) over estimated
        // if timestamps are close (within 6 hours), so an old exact quote NEVER hides a newer live price!
        val winner = pool.sortedWith { a, b ->
            val aTs = a.declaredAtEpochMs
            val bTs = b.declaredAtEpochMs
            when {
                aTs != null && bTs == null -> -1
                aTs == null && bTs != null -> 1
                aTs != null && bTs != null -> {
                    val diffMs = bTs - aTs
                    val sixHoursMs = 6L * 3600L * 1000L
                    when {
                        abs(diffMs) > sixHoursMs -> if (diffMs > 0L) 1 else -1
                        !a.isTimestampEstimated && b.isTimestampEstimated -> -1
                        a.isTimestampEstimated && !b.isTimestampEstimated -> 1
                        abs(diffMs) > 60_000L -> if (diffMs > 0L) 1 else -1
                        else -> sourceTieRank(a.source).compareTo(sourceTieRank(b.source))
                    }
                }
                else -> sourceTieRank(a.source).compareTo(sourceTieRank(b.source))
            }
        }.firstOrNull()

        if (winner != null) {
            val (displayDt, ageH) = GeoMatchUtils.formatTimestampAthens(
                winner.declaredAtEpochMs,
                winner.isTimestampEstimated
            )
            val note = when {
                winner.source == PriceSource.MANUAL -> "Χειροκίνητη (πιο πρόσφατη)"
                onlineSuccessCount >= 2 -> "Νεότερη από 2 πηγές"
                onlineSuccessCount == 1 -> "Από 1 πηγή (backup)"
                else -> ""
            }
            return LiveStationQuote(
                station = station,
                priceEur = winner.priceEur,
                fuelName = winner.fuelName,
                winningSource = winner.source,
                declaredAtEpochMs = winner.declaredAtEpochMs,
                uploadedAtDisplay = displayDt,
                ageHours = ageH,
                isRegular95 = winner.isRegular95,
                sourcesChecked = onlineSuccessCount,
                sourceStatusNote = note,
                hasManualOverride = (manualQuote != null),
                sourceDebugLine = debugLine,
                error = null
            )
        }

        val errSummary = listOfNotNull(
            deixtoError?.let { "deixto: $it" },
            fuelmapError?.let { "fuelmap: $it" }
        ).joinToString(" · ").ifBlank { "Δεν βρέθηκε διαθέσιμη τιμή 95" }

        if (cachedEntry != null) {
            val (displayDt, ageH) = GeoMatchUtils.formatTimestampAthens(cachedEntry.declaredAtEpochMs)
            return LiveStationQuote(
                station = station,
                priceEur = cachedEntry.priceEur,
                fuelName = cachedEntry.fuelName,
                winningSource = PriceSource.CACHE,
                declaredAtEpochMs = cachedEntry.declaredAtEpochMs,
                uploadedAtDisplay = displayDt,
                ageHours = ageH,
                isRegular95 = cachedEntry.isRegular95,
                sourcesChecked = 0,
                sourceStatusNote = "Offline cache (αποτυχία live)",
                hasManualOverride = false,
                sourceDebugLine = "Live σφάλμα → $errSummary",
                error = null
            )
        }

        return LiveStationQuote(
            station = station,
            priceEur = null,
            fuelName = null,
            winningSource = null,
            declaredAtEpochMs = null,
            uploadedAtDisplay = "Χωρίς δεδομένα",
            ageHours = null,
            isRegular95 = true,
            sourcesChecked = 0,
            sourceStatusNote = "",
            hasManualOverride = false,
            sourceDebugLine = "",
            error = errSummary
        )
    }

    private fun sourceTieRank(src: PriceSource): Int = when (src) {
        PriceSource.MANUAL -> 0
        PriceSource.DEIXTO -> 1
        PriceSource.FUELMAP -> 2
        PriceSource.CACHE -> 3
    }

    suspend fun fetchAllStationsDual(
        context: Context,
        stations: List<SavedStation>,
        forceRefresh: Boolean = false
    ): RefreshBatchResult =
        withContext(Dispatchers.IO) {
            if (forceRefresh) {
                FuelmapClient.clearCaches()
            }

            val manualMap = StationStore.loadManualQuotes(context)
            val cacheMap = StationStore.loadCachedQuotes(context).toMutableMap()

            data class StationOutcome(
                val quote: LiveStationQuote,
                val newDeixtoId: String?,
                val newFuelmapId: String?,
                val cacheToStore: CachedStationQuote?
            )

            val outcomes = stations.map { st ->
                async {
                    val dDef = async { FuelGrClient.fetchStationQuote(st, forceRefresh = forceRefresh) }
                    val fDef = async { FuelmapClient.fetchStationQuote(st, forceRefresh = forceRefresh) }
                    val dRes = dDef.await()
                    val fRes = fDef.await()

                    val best = selectLatestQuote(
                        station = st,
                        deixtoQuote = dRes.quote,
                        fuelmapQuote = fRes.quote,
                        manualEntry = manualMap[st.id],
                        cachedEntry = cacheMap[st.id],
                        deixtoError = dRes.error,
                        fuelmapError = fRes.error
                    )

                    val toCache = if (
                        best.priceEur != null &&
                        (best.winningSource == PriceSource.DEIXTO || best.winningSource == PriceSource.FUELMAP)
                    ) {
                        CachedStationQuote(
                            stationId = st.id,
                            source = best.winningSource,
                            priceEur = best.priceEur,
                            fuelName = best.fuelName ?: "Αμόλυβδη 95",
                            declaredAtEpochMs = best.declaredAtEpochMs,
                            isRegular95 = best.isRegular95
                        )
                    } else null

                    StationOutcome(best, dRes.resolvedDeixtoId, fRes.resolvedFuelmapId, toCache)
                }
            }.awaitAll()

            var latestStations = stations
            var cacheChanged = false
            outcomes.forEach { out ->
                val stId = out.quote.station.id
                if (out.newDeixtoId != null || out.newFuelmapId != null) {
                    latestStations = StationStore.updateStationLinkedIds(
                        context, stId, out.newDeixtoId, out.newFuelmapId
                    )
                }
                out.cacheToStore?.let { c ->
                    cacheMap[stId] = c
                    cacheChanged = true
                }
            }
            if (cacheChanged) {
                StationStore.saveCachedQuotes(context, cacheMap)
            }

            val stationById = latestStations.associateBy { it.id }
            val sortedQuotes = outcomes
                .map { o ->
                    val updatedSt = stationById[o.quote.station.id] ?: o.quote.station
                    o.quote.copy(station = updatedSt)
                }
                .sortedBy { it.priceEur ?: 99.0 }

            RefreshBatchResult(sortedQuotes, latestStations)
        }

    suspend fun searchNearbyMerged(lat: Double, lon: Double): List<NearbyStationCandidate> =
        withContext(Dispatchers.IO) {
            val dNearDef = async {
                try {
                    FuelGrClient.searchNearbyRaw(lat, lon, radiusKm = 5)
                } catch (_: Exception) {
                    emptyList()
                }
            }
            val dWideDef = async {
                try {
                    FuelGrClient.searchNearbyRaw(lat, lon, radiusKm = 25)
                } catch (_: Exception) {
                    emptyList()
                }
            }
            val fDef = async {
                try {
                    FuelmapClient.searchNearbyRaw(lat, lon, maxDistanceKm = 25.0)
                } catch (_: Exception) {
                    emptyList()
                }
            }
            val dList = (dNearDef.await() + dWideDef.await()).distinctBy { it.id }
            val fList = fDef.await()

            val merged = mutableListOf<NearbyStationCandidate>()
            val usedFmIds = mutableSetOf<String>()

            for (d in dList) {
                val bestFm = fList
                    .filterNot { it.id in usedFmIds }
                    .mapNotNull { fm ->
                        val sc = GeoMatchUtils.matchConfidenceScore(
                            d.lat, d.lon, d.brand, d.address,
                            fm.lat, fm.lon, fm.brand, fm.address
                        )
                        if (sc != null) fm to sc else null
                    }
                    .minByOrNull { it.second }
                    ?.first

                if (bestFm != null) usedFmIds.add(bestFm.id)
                val distKm = GeoMatchUtils.haversineMeters(lat, lon, d.lat, d.lon) / 1000.0
                val srcLabel = if (bestFm != null) "2 πηγές" else "deixto.gr"

                merged.add(
                    NearbyStationCandidate(
                        key = "dx_${d.id}",
                        deixtoId = d.id,
                        fuelmapId = bestFm?.id,
                        brand = d.brand,
                        address = d.address,
                        lat = d.lat,
                        lon = d.lon,
                        previewPrice95 = d.previewPrice95 ?: bestFm?.previewPrice,
                        previewSourcesLabel = srcLabel,
                        distanceKm = if (distKm < 900) distKm else null
                    )
                )
            }

            for (fm in fList) {
                if (fm.id in usedFmIds) continue
                val distKm = GeoMatchUtils.haversineMeters(lat, lon, fm.lat, fm.lon) / 1000.0
                merged.add(
                    NearbyStationCandidate(
                        key = "fm_${fm.id}",
                        deixtoId = null,
                        fuelmapId = fm.id,
                        brand = fm.brand,
                        address = fm.address,
                        lat = fm.lat,
                        lon = fm.lon,
                        previewPrice95 = fm.previewPrice,
                        previewSourcesLabel = "fuelmap.gr",
                        distanceKm = if (distKm < 900) distKm else null
                    )
                )
            }

            merged.sortedWith(
                compareBy<NearbyStationCandidate> { it.distanceKm ?: 999.0 }
                    .thenBy { it.previewPrice95 ?: 99.0 }
            ).take(200)
        }
}
