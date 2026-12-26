package gr.fuelsense.app

enum class FuelType(
    val storageKey: String,
    val shortLabel: String,
    val fullLabel: String,
    val upperShortLabel: String,
    val efkEurPerL: Double,
    val yahooBenchmark: String,
    val benchmarkShortLabel: String,
    val deixtoCode: String,
    val fuelmapCode: String
) {
    UNLEADED_95(
        storageKey = "u95",
        shortLabel = "Βενζίνη 95",
        fullLabel = "Απλή Αμόλυβδη 95",
        upperShortLabel = "ΒΕΝΖΙΝΗ 95",
        efkEurPerL = 0.700,
        yahooBenchmark = "RB=F",
        benchmarkShortLabel = "RBOB",
        deixtoCode = "1",
        fuelmapCode = "1"
    ),
    DIESEL(
        storageKey = "diesel",
        shortLabel = "Πετρέλαιο",
        fullLabel = "Πετρέλαιο Κίνησης",
        upperShortLabel = "ΠΕΤΡΕΛΑΙΟ",
        efkEurPerL = 0.410,
        yahooBenchmark = "HO=F",
        benchmarkShortLabel = "ULSD",
        deixtoCode = "4",
        fuelmapCode = "4"
    );

    companion object {
        fun fromKey(raw: String?): FuelType {
            return entries.firstOrNull { it.storageKey == raw } ?: UNLEADED_95
        }
    }
}

enum class PriceSource(val displayLabel: String) {
    DEIXTO("Live"),
    FUELMAP("Live"),
    MANUAL("Χειροκίνητη"),
    CACHE("Αποθηκευμένη")
}

data class SavedStation(
    val id: String,
    val deixtoId: String? = null,
    val fuelmapId: String? = null,
    val brand: String,
    val label: String,
    val address: String,
    val lat: Double,
    val lon: Double
)

data class SourcePriceQuote(
    val source: PriceSource,
    val priceEur: Double,
    val fuelName: String,
    val declaredAtEpochMs: Long?,
    val uploadedAtRaw: String?,
    val isRegular95: Boolean = true,
    val isTimestampEstimated: Boolean = false
)

data class ManualPriceEntry(
    val stationId: String,
    val priceEur: Double,
    val updatedAtEpochMs: Long
)

data class CachedStationQuote(
    val stationId: String,
    val source: PriceSource,
    val priceEur: Double,
    val fuelName: String,
    val declaredAtEpochMs: Long?,
    val isRegular95: Boolean = true
)

data class LiveStationQuote(
    val station: SavedStation,
    val priceEur: Double?,
    val fuelName: String?,
    val winningSource: PriceSource?,
    val declaredAtEpochMs: Long?,
    val uploadedAtDisplay: String,
    val ageHours: Double?,
    val isRegular95: Boolean = true,
    val sourcesChecked: Int = 0,
    val sourceStatusNote: String = "",
    val hasManualOverride: Boolean = false,
    val sourceDebugLine: String = "",
    val error: String? = null
)

data class NearbyStationCandidate(
    val key: String,
    val deixtoId: String?,
    val fuelmapId: String?,
    val brand: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    val previewPrice95: Double?,
    val previewSourcesLabel: String,
    val distanceKm: Double?
)

enum class FillInputMode(val storageKey: String) {
    LITERS("liters"),
    EUROS("euros");

    companion object {
        fun fromKey(raw: String?): FillInputMode {
            return entries.firstOrNull { it.storageKey == raw } ?: LITERS
        }
    }
}

data class FillSelection(
    val mode: FillInputMode = FillInputMode.LITERS,
    val liters: Double = 30.0,
    val euros: Double = 30.0
)

enum class ForecastSignal {
    WAIT, FILL_NOW, NEUTRAL
}

enum class ConfidenceLevel(val label: String) {
    HIGH("ΥΨΗΛΗ"),
    MEDIUM("ΜΕΤΡΙΑ"),
    LOW("ΧΑΜΗΛΗ")
}

data class LiveScorecard(
    val evaluatedCount: Int,
    val directionHits: Int,
    val hitRatePct: Double,
    val realizedMaeEurL: Double,
    val directionEvaluated: Int = 0,
    val trackedDays: Int = 0,
    val targetWindowDays: Int = 21
)

data class HorizonLiveMetric(
    val horizonDays: Int,
    val evaluatedCount: Int,
    val directionEvaluated: Int,
    val directionHits: Int,
    val hitRatePct: Double,
    val realizedMaeEurL: Double,
    val backtestMaeEurL: Double
)

data class LiveEvalEntry(
    val refDateIso: String,
    val targetDateIso: String,
    val horizonDays: Int,
    val predictedDeltaEurL: Double,
    val actualDeltaEurL: Double,
    val absErrorEurL: Double,
    val directionHit: Boolean?
)

data class LiveTrackingReport(
    val trackedDays: Int,
    val targetDays: Int = 21,
    val minDecisionDays: Int = 14,
    val firstRecordDateIso: String?,
    val lastRecordDateIso: String?,
    val decisionEvaluatedCount: Int,
    val decisionDirectionEvaluated: Int,
    val decisionDirectionHits: Int,
    val decisionHitRatePct: Double,
    val decisionMaeEurL: Double,
    val pendingCount: Int,
    val horizonMetrics: List<HorizonLiveMetric>,
    val recentEntries: List<LiveEvalEntry>
)

data class HorizonCalibration(
    val horizonDays: Int,
    val sampleCount: Int,
    val biasCorrectionEurL: Double,
    val realizedMaeEurL: Double
)

data class LiveCalibrationFeedback(
    val byHorizon: Map<Int, HorizonCalibration>,
    val decisionSampleCount: Int,
    val decisionRealizedMaeEurL: Double,
    val biasApplied: Boolean,
    val liveMaeApplied: Boolean
)

data class HorizonForecast(
    val horizonDays: Int,
    val label: String,
    val deltaEurPerL: Double,
    val deltaPct: Double,
    val deltaForTankEur: Double,
    val deltaLitersForBudget: Double = 0.0,
    val dirAccPct: Double,
    val signal: ForecastSignal,
    val maeEurL: Double = 0.004,
    val thresholdEurL: Double = 0.004
)

data class MarketForecastResult(
    val refDate: String,
    val latestRetailAvgEur: Double,
    val latestBrentUsd: Double,
    val latestRbobUsd: Double,
    val latestEurUsd: Double,
    val tankLiters: Double,
    val fillMode: FillInputMode = FillInputMode.LITERS,
    val fillBudgetEur: Double = 30.0,
    val overallSignal: ForecastSignal,
    val headline: String,
    val subline: String,
    val bestActionGainEur: Double,
    val bestActionGainLiters: Double = 0.0,
    val horizons: List<HorizonForecast>,
    val error: String? = null,
    val retailDataDate: String = "—",
    val retailLagDays: Int = 0,
    val modelVersionLabel: String = "v5",
    val modelTrainedUntil: String = "—",
    val confidenceLevel: ConfidenceLevel = ConfidenceLevel.MEDIUM,
    val confidenceScore: Int = 70,
    val diagnostics: List<String> = emptyList(),
    val rolloverCleanedRecent: Boolean = false,
    val wholesaleSourceUsed: Boolean = false,
    val netPreTaxRetailEur: Double = 0.0,
    val liveScorecard: LiveScorecard? = null,
    val refThresholdEurL: Double = 0.004,
    val chartPoints: List<PriceChartPoint> = emptyList(),
    val hasDirect10dModel: Boolean = false,
    val internationalPoints30d: List<InternationalPricePoint> = emptyList(),
    val fuelType: FuelType = FuelType.UNLEADED_95,
    val todayEstPriceEur: Double = 0.0
)

data class PriceChartPoint(
    val dateIso: String,
    val shortLabel: String,
    val dayOffset: Int,
    val priceEur: Double,
    val isForecast: Boolean,
    val isDirectModel: Boolean = true,
    val bandHalfWidthEur: Double = 0.0
)

data class InternationalPricePoint(
    val dateIso: String,
    val shortLabel: String,
    val rbobEurPerL: Double,
    val brentEurPerL: Double,
    val eurUsd: Double,
    val brentUsdPerBbl: Double = 0.0
)
