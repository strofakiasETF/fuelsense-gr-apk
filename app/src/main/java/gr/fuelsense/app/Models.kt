package gr.fuelsense.app

data class SavedStation(
    val id: String,
    val brand: String,
    val label: String,
    val address: String,
    val lat: Double,
    val lon: Double
)

data class LiveStationQuote(
    val station: SavedStation,
    val priceEur: Double?,
    val fuelName: String?,
    val uploadedAtRaw: String?,
    val uploadedAtDisplay: String,
    val ageHours: Double?,
    val isRegular95: Boolean = true,
    val error: String? = null
)

data class NearbyStationCandidate(
    val id: String,
    val brand: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    val previewPrice95: Double?,
    val previewDate: String?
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
