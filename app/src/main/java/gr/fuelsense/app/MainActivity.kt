package gr.fuelsense.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.util.Locale

private val BgDarkTop = Color(0xFF0B1020)
private val BgDarkBottom = Color(0xFF12182B)
private val GlassCard = Color(0xCC1B2338)
private val GlassBorder = Color(0x33FFFFFF)
private val AccentGreen = Color(0xFF34D399)
private val AccentAmber = Color(0xFFF59E0B)
private val AccentRed = Color(0xFFF87171)
private val AccentBlue = Color(0xFF60A5FA)
private val AccentPurple = Color(0xFFA78BFA)
private val TextPrimary = Color(0xFFF1F5F9)
private val TextSecondary = Color(0xFF94A3B8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = BgDarkTop,
                    surface = GlassCard,
                    primary = AccentBlue,
                    onBackground = TextPrimary,
                    onSurface = TextPrimary
                )
            ) {
                FuelSenseApp()
            }
        }
    }
}

@Composable
fun FuelSenseApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var stations by remember { mutableStateOf(StationStore.loadStations(context)) }
    var tankLiters by remember { mutableStateOf(StationStore.loadTankLiters(context)) }
    var quotes by remember { mutableStateOf<List<LiveStationQuote>>(emptyList()) }
    var forecast by remember { mutableStateOf<MarketForecastResult?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingStation by remember { mutableStateOf<LiveStationQuote?>(null) }

    fun refreshAll(currentStations: List<SavedStation> = stations, liters: Double = tankLiters) {
        scope.launch {
            isLoading = true
            val quotesJob = async { DualPriceRepository.fetchAllStationsDual(context, currentStations) }
            val forecastJob = async { ForecastEngine.computeMarketForecast(context, liters) }
            val batch = quotesJob.await()
            stations = batch.updatedStations
            quotes = batch.quotes
            forecast = forecastJob.await()
            isLoading = false
        }
    }

    LaunchedEffect(Unit) {
        refreshAll()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(BgDarkTop, BgDarkBottom)))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            floatingActionButton = {
                FloatingActionButton(
                    onClick = { showAddDialog = true },
                    containerColor = AccentBlue,
                    contentColor = Color(0xFF08101E)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Προσθήκη πρατηρίου")
                }
            }
        ) { padding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 88.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "FuelSense GR",
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(AccentBlue.copy(alpha = 0.16f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text("v2.0", fontSize = 11.sp, color = AccentBlue, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Text(
                                text = "Απλή Αμόλυβδη 95 · 2 πηγές (πιο πρόσφατη) + Πρόβλεψη",
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }
                        IconButton(
                            onClick = { refreshAll() },
                            enabled = !isLoading
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Ανανέωση",
                                tint = AccentBlue
                            )
                        }
                    }
                }

                item {
                    TankLitersBar(
                        selectedLiters = tankLiters,
                        onSelect = { newL ->
                            tankLiters = newL
                            StationStore.saveTankLiters(context, newL)
                            refreshAll(stations, newL)
                        }
                    )
                }

                item {
                    if (isLoading && forecast == null) {
                        LoadingGlassCard("Υπολογισμός πρόβλεψης αγοράς & διεθνών τιμών...")
                    } else {
                        forecast?.let { ForecastGlassCard(it) }
                    }
                }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "ΤΑ ΠΡΑΤΗΡΙΑ ΜΟΥ (${stations.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextSecondary,
                            letterSpacing = 1.sp
                        )
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = AccentBlue
                            )
                        }
                    }
                }

                val cheapestPrice = quotes.mapNotNull { it.priceEur }.minOrNull()
                items(quotes, key = { it.station.id }) { quote ->
                    StationGlassCard(
                        quote = quote,
                        cheapestPrice = cheapestPrice,
                        tankLiters = tankLiters,
                        forecast2dDelta = forecast?.horizons?.firstOrNull { it.horizonDays == 2 }?.deltaEurPerL,
                        onEditManual = { editingStation = quote },
                        onDelete = {
                            val updated = stations.filterNot { it.id == quote.station.id }
                            stations = updated
                            StationStore.saveStations(context, updated)
                            StationStore.clearManualQuote(context, quote.station.id)
                            quotes = quotes.filterNot { it.station.id == quote.station.id }
                        }
                    )
                }

                if (!isLoading && quotes.isEmpty()) {
                    item {
                        LoadingGlassCard("Δεν υπάρχουν αποθηκευμένα πρατήρια. Πάτα + για προσθήκη.")
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddStationDialog(
            existingStations = stations,
            onDismiss = { showAddDialog = false },
            onAdd = { candidate ->
                val stableId = candidate.deixtoId?.takeIf { it.isNotBlank() }
                    ?: "fm_${candidate.fuelmapId}"
                val newSt = SavedStation(
                    id = stableId,
                    deixtoId = candidate.deixtoId,
                    fuelmapId = candidate.fuelmapId,
                    brand = candidate.brand,
                    label = "${candidate.brand} — ${candidate.address.take(28)}",
                    address = candidate.address,
                    lat = candidate.lat,
                    lon = candidate.lon
                )
                val updated = stations + newSt
                stations = updated
                StationStore.saveStations(context, updated)
                showAddDialog = false
                refreshAll(updated, tankLiters)
            }
        )
    }

    editingStation?.let { quote ->
        ManualPriceDialog(
            quote = quote,
            onDismiss = { editingStation = null },
            onSave = { priceEur ->
                StationStore.saveManualQuote(
                    context,
                    quote.station.id,
                    priceEur,
                    System.currentTimeMillis()
                )
                editingStation = null
                refreshAll(stations, tankLiters)
            },
            onClear = {
                StationStore.clearManualQuote(context, quote.station.id)
                editingStation = null
                refreshAll(stations, tankLiters)
            }
        )
    }
}

@Composable
private fun TankLitersBar(selectedLiters: Double, onSelect: (Double) -> Unit) {
    val options = listOf(20.0, 30.0, 40.0, 50.0)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Ρεζερβουάρ:", color = TextSecondary, fontSize = 13.sp)
        options.forEach { liters ->
            val active = liters == selectedLiters
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (active) AccentBlue.copy(alpha = 0.22f) else GlassCard,
                border = BorderStroke(1.dp, if (active) AccentBlue else GlassBorder),
                modifier = Modifier.clickable { onSelect(liters) }
            ) {
                Text(
                    text = "${liters.toInt()}L",
                    color = if (active) AccentBlue else TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun ForecastGlassCard(f: MarketForecastResult) {
    val badgeColor = when (f.overallSignal) {
        ForecastSignal.WAIT -> AccentGreen
        ForecastSignal.FILL_NOW -> AccentAmber
        ForecastSignal.NEUTRAL -> AccentBlue
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = GlassCard,
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(badgeColor.copy(alpha = 0.18f))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = f.headline,
                        color = badgeColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
                Text(
                    text = "Δεδομένα: ${f.refDate}",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }

            Text(
                text = f.subline,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )

            if (f.horizons.isNotEmpty()) {
                HorizontalDivider(color = GlassBorder)
                f.horizons.forEach { h ->
                    val dColor = when {
                        h.deltaEurPerL <= -0.004 -> AccentGreen
                        h.deltaEurPerL >= 0.004 -> AccentRed
                        else -> TextSecondary
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(h.label, color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1.1f))
                        Text(
                            text = String.format(Locale.US, "%+.2f%%", h.deltaPct),
                            color = dColor,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(0.75f)
                        )
                        Text(
                            text = String.format(Locale.US, "%+.2f€/%dL", h.deltaForTankEur, f.tankLiters.toInt()),
                            color = dColor,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1.0f)
                        )
                        Text(
                            text = "${h.dirAccPct.toInt()}% βεβ.",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            if (f.latestBrentUsd > 0) {
                Text(
                    text = String.format(
                        Locale.US,
                        "Brent: $%.2f · RBOB: $%.2f · EUR/USD: %.4f · Μ.Ο. Ελλάδας: %.3f €/L",
                        f.latestBrentUsd, f.latestRbobUsd, f.latestEurUsd, f.latestRetailAvgEur
                    ),
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun StationGlassCard(
    quote: LiveStationQuote,
    cheapestPrice: Double?,
    tankLiters: Double,
    forecast2dDelta: Double?,
    onEditManual: () -> Unit,
    onDelete: () -> Unit
) {
    val isCheapest = quote.priceEur != null && cheapestPrice != null && quote.priceEur == cheapestPrice
    val borderCol = if (isCheapest) AccentGreen.copy(alpha = 0.6f) else GlassBorder

    val sourceBadgeColor = when (quote.winningSource) {
        PriceSource.DEIXTO -> AccentBlue
        PriceSource.FUELMAP -> AccentPurple
        PriceSource.MANUAL -> AccentAmber
        PriceSource.CACHE -> TextSecondary
        null -> TextSecondary
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = GlassCard,
        border = BorderStroke(1.dp, borderCol)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.LocalGasStation,
                        contentDescription = null,
                        tint = if (isCheapest) AccentGreen else AccentBlue,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = quote.station.label,
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = quote.fuelName ?: quote.station.address,
                            color = TextSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = quote.priceEur?.let { String.format(Locale.US, "%.3f €", it) } ?: "—",
                        color = if (isCheapest) AccentGreen else TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp
                    )
                    Text(
                        text = quote.uploadedAtDisplay,
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    quote.winningSource?.let { src ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(sourceBadgeColor.copy(alpha = 0.16f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = src.displayLabel,
                                color = sourceBadgeColor,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    if (quote.sourceStatusNote.isNotBlank()) {
                        Text(
                            text = quote.sourceStatusNote,
                            color = TextSecondary,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onEditManual, modifier = Modifier.size(30.dp)) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Χειροκίνητη τιμή",
                            tint = if (quote.hasManualOverride) AccentAmber else TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Διαγραφή",
                            tint = TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            if (quote.priceEur != null) {
                val tankCost = quote.priceEur * tankLiters
                val diffFromCheapest = if (cheapestPrice != null) (quote.priceEur - cheapestPrice) * tankLiters else 0.0
                val diffText = if (isCheapest) {
                    "Φθηνότερο · ${tankLiters.toInt()}L = ${String.format(Locale.US, "%.2f€", tankCost)}"
                } else {
                    "${tankLiters.toInt()}L = ${String.format(Locale.US, "%.2f€", tankCost)} (+${String.format(Locale.US, "%.2f€", diffFromCheapest)} ακριβότερο)"
                }

                Text(
                    text = diffText,
                    color = if (isCheapest) AccentGreen else TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = if (isCheapest) FontWeight.Medium else FontWeight.Normal
                )

                if ((quote.ageHours ?: 0.0) >= 24.0 && (forecast2dDelta ?: 0.0) >= 0.004) {
                    Text(
                        text = "Ευκαιρία: παλιά τιμή (>24ώ) ενώ η αγορά ανεβαίνει — πρόλαβέ την σήμερα.",
                        color = AccentAmber,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            } else if (quote.error != null) {
                Text(text = quote.error, color = AccentRed, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun LoadingGlassCard(message: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = GlassCard,
        border = BorderStroke(1.dp, GlassBorder)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = AccentBlue)
            Text(message, color = TextSecondary, fontSize = 13.sp)
        }
    }
}

@Composable
private fun ManualPriceDialog(
    quote: LiveStationQuote,
    onDismiss: () -> Unit,
    onSave: (Double) -> Unit,
    onClear: () -> Unit
) {
    var text by remember {
        mutableStateOf(quote.priceEur?.let { String.format(Locale.US, "%.3f", it) } ?: "")
    }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF151C2F),
        title = { Text("Χειροκίνητη Τιμή 95", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(quote.station.label, color = TextSecondary, fontSize = 12.sp)
                Text(
                    "Χρησιμοποιείται με την τωρινή ώρα και κερδίζει μέχρι να ανέβει νεότερη online τιμή.",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; errorMsg = null },
                    label = { Text("Τιμή (€/L), π.χ. 1.799", fontSize = 12.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                errorMsg?.let { Text(it, color = AccentRed, fontSize = 11.sp) }
            }
        },
        dismissButton = {
            if (quote.hasManualOverride) {
                TextButton(onClick = onClear) {
                    Text("Καθαρισμός", color = AccentRed)
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("Άκυρο", color = TextSecondary)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val parsed = text.trim().replace(",", ".").toDoubleOrNull()
                if (parsed == null || parsed !in 0.8..3.5) {
                    errorMsg = "Βάλε έγκυρη τιμή μεταξύ 0.800 και 3.500 €/L"
                } else {
                    onSave(parsed)
                }
            }) {
                Text("Αποθήκευση")
            }
        }
    )
}

@Composable
private fun AddStationDialog(
    existingStations: List<SavedStation>,
    onDismiss: () -> Unit,
    onAdd: (NearbyStationCandidate) -> Unit
) {
    val scope = rememberCoroutineScope()
    var inputText by remember { mutableStateOf("38.114, 23.754") }
    var filterText by remember { mutableStateOf("") }
    var candidates by remember { mutableStateOf<List<NearbyStationCandidate>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("Επικόλλησε Google Maps link (και σύντομο maps.app.goo.gl) ή συντεταγμένες.") }

    val existingDeixto = existingStations.mapNotNull { it.deixtoId }.toSet()
    val existingFm = existingStations.mapNotNull { it.fuelmapId }.toSet()

    fun doSearch() {
        scope.launch {
            searching = true
            statusMsg = "Ανάλυση τοποθεσίας..."
            val coords = FuelGrClient.resolveGoogleMapsInput(inputText)
            if (coords == null) {
                statusMsg = "Δεν βρέθηκαν συντεταγμένες. Δοκίμασε Google Maps link ή '38.114, 23.754'."
                searching = false
                return@launch
            }
            statusMsg = "Αναζήτηση σε deixto.gr + fuelmap.gr (${String.format(Locale.US, "%.4f, %.4f", coords.first, coords.second)})..."
            try {
                val res = DualPriceRepository.searchNearbyMerged(coords.first, coords.second)
                    .filterNot { c ->
                        (c.deixtoId != null && c.deixtoId in existingDeixto) ||
                            (c.fuelmapId != null && c.fuelmapId in existingFm)
                    }
                candidates = res
                statusMsg = "Βρέθηκαν ${res.size} διαθέσιμα πρατήρια. Πάτα ένα για προσθήκη."
            } catch (e: Exception) {
                statusMsg = "Σφάλμα αναζήτησης: ${e.message}"
            }
            searching = false
        }
    }

    LaunchedEffect(Unit) { doSearch() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF151C2F),
        title = { Text("Προσθήκη Πρατηρίου", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    label = { Text("Google Maps link ή lat, lon", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { doSearch() }, enabled = !searching) {
                        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Αναζήτηση")
                    }
                    OutlinedTextField(
                        value = filterText,
                        onValueChange = { filterText = it },
                        label = { Text("Φίλτρο οδού/μάρκας", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(statusMsg, color = TextSecondary, fontSize = 11.sp)

                val filtered = candidates.filter {
                    filterText.isBlank() ||
                        it.brand.contains(filterText, ignoreCase = true) ||
                        it.address.contains(filterText, ignoreCase = true)
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filtered, key = { it.key }) { c ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = GlassCard,
                            border = BorderStroke(1.dp, GlassBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onAdd(c) }
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(c.brand, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text(c.address, color = TextSecondary, fontSize = 11.sp, maxLines = 2)
                                    val metaParts = listOfNotNull(
                                        c.distanceKm?.let { String.format(Locale.US, "%.1f km", it) },
                                        c.previewSourcesLabel
                                    ).joinToString(" · ")
                                    Text(metaParts, color = AccentBlue, fontSize = 10.sp)
                                }
                                Text(
                                    text = c.previewPrice95?.let { String.format(Locale.US, "%.3f€", it) } ?: "—",
                                    color = AccentGreen,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Κλείσιμο", color = AccentBlue) }
        }
    )
}
