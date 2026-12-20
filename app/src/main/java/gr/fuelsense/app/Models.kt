package gr.fuelsense.app

enum class PriceSource(val displayLabel: String) {
    DEIXTO("deixto.gr"),
    FUELMAP("fuelmap.gr"),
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

enum class ForecastSignal {
    WAIT, FILL_NOW, NEUTRAL
}

data class HorizonForecast(
    val horizonDays: Int,
    val label: String,
    val deltaEurPerL: Double,
    val deltaPct: Double,
    val deltaForTankEur: Double,
    val dirAccPct: Double,
    val signal: ForecastSignal
)

data class MarketForecastResult(
    val refDate: String,
    val latestRetailAvgEur: Double,
    val latestBrentUsd: Double,
    val latestRbobUsd: Double,
    val latestEurUsd: Double,
    val tankLiters: Double,
    val overallSignal: ForecastSignal,
    val headline: String,
    val subline: String,
    val bestActionGainEur: Double,
    val horizons: List<HorizonForecast>,
    val error: String? = null
)
