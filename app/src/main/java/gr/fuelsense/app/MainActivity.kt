package gr.fuelsense.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.util.Locale

private val GlassCard: Color @Composable get() = LocalFuelSenseTheme.current.cardBg
private val GlassBorder: Color @Composable get() = LocalFuelSenseTheme.current.cardBorder
private val AccentGreen: Color @Composable get() = LocalFuelSenseTheme.current.accentGreen
private val AccentAmber: Color @Composable get() = LocalFuelSenseTheme.current.accentAmber
private val AccentRed: Color @Composable get() = LocalFuelSenseTheme.current.accentRed
private val AccentBlue: Color @Composable get() = LocalFuelSenseTheme.current.accentPrimary
private val AccentPurple: Color @Composable get() = LocalFuelSenseTheme.current.accentPurple
private val TextPrimary: Color @Composable get() = LocalFuelSenseTheme.current.textPrimary
private val TextSecondary: Color @Composable get() = LocalFuelSenseTheme.current.textSecondary

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            FuelSenseThemedRoot()
        }
    }
}

@Composable
private fun FuelSenseThemedRoot() {
    val context = LocalContext.current
    var themeId by remember { mutableStateOf(ThemeStore.loadThemeId(context)) }
    var viewMode by remember { mutableStateOf(ThemeStore.loadViewMode(context)) }
    val theme = FuelSenseThemes.paletteFor(themeId)

    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window
        if (window != null) {
            @Suppress("DEPRECATION")
            window.statusBarColor = theme.bgTop.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = theme.bgBottom.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = theme.isLight
            controller.isAppearanceLightNavigationBars = theme.isLight
        }
    }

    val colorScheme = if (theme.isLight) {
        lightColorScheme(
            primary = theme.accentPrimary,
            onPrimary = theme.onAccent,
            background = theme.bgTop,
            onBackground = theme.textPrimary,
            surface = theme.dialogBg,
            onSurface = theme.textPrimary,
            surfaceVariant = theme.innerSurface,
            onSurfaceVariant = theme.textSecondary,
            outline = theme.cardBorder
        )
    } else {
        darkColorScheme(
            primary = theme.accentPrimary,
            onPrimary = theme.onAccent,
            background = theme.bgTop,
            onBackground = theme.textPrimary,
            surface = theme.dialogBg,
            onSurface = theme.textPrimary,
            surfaceVariant = theme.innerSurface,
            onSurfaceVariant = theme.textSecondary,
            outline = theme.cardBorder
        )
    }

    CompositionLocalProvider(LocalFuelSenseTheme provides theme) {
        MaterialTheme(colorScheme = colorScheme) {
            FuelSenseApp(
                currentThemeId = themeId,
                onSelectTheme = { newId ->
                    themeId = newId
                    ThemeStore.saveThemeId(context, newId)
                },
                currentViewMode = viewMode,
                onSelectViewMode = { newMode ->
                    viewMode = newMode
                    ThemeStore.saveViewMode(context, newMode)
                }
            )
        }
    }
}

@Composable
fun FuelSenseApp(
    currentThemeId: FuelSenseThemeId,
    onSelectTheme: (FuelSenseThemeId) -> Unit,
    currentViewMode: AppViewMode,
    onSelectViewMode: (AppViewMode) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val theme = LocalFuelSenseTheme.current

    var stations by remember { mutableStateOf(StationStore.loadStations(context)) }
    var fillSelection by remember { mutableStateOf(StationStore.loadFillSelection(context)) }
    var quotes by remember { mutableStateOf<List<LiveStationQuote>>(emptyList()) }
    var forecast by remember { mutableStateOf<MarketForecastResult?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showLimitDialog by remember { mutableStateOf(false) }
    var editingStation by remember { mutableStateOf<LiveStationQuote?>(null) }

    var stationPriceJumps by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }

    fun computeStationJumps(liveQuotes: List<LiveStationQuote>): Map<String, Double> {
        val map = linkedMapOf<String, Double>()
        liveQuotes.forEach { q ->
            ForecastHistoryStore.getRecentStationPriceJump(context, q.station.id, q.priceEur)?.let { jump ->
                map[q.station.id] = jump
            }
        }
        return map
    }

    var lastStationsRefreshMs by remember { mutableStateOf(0L) }

    fun refreshStationsOnly(
        currentStations: List<SavedStation> = stations,
        forceRefresh: Boolean = true
    ) {
        scope.launch {
            isLoading = true
            val batch = DualPriceRepository.fetchAllStationsDual(
                context, currentStations, forceRefresh = forceRefresh
            )
            ForecastHistoryStore.recordStationQuotes(context, batch.quotes)
            stations = batch.updatedStations
            quotes = batch.quotes
            stationPriceJumps = computeStationJumps(batch.quotes)
            lastStationsRefreshMs = System.currentTimeMillis()
            isLoading = false
        }
    }

    fun refreshAll(
        currentStations: List<SavedStation> = stations,
        selection: FillSelection = fillSelection,
        forceMarketRefresh: Boolean = false
    ) {
        scope.launch {
            isLoading = true
            val quotesJob = async {
                DualPriceRepository.fetchAllStationsDual(
                    context, currentStations, forceRefresh = true
                )
            }
            val forecastJob = async {
                ForecastEngine.computeMarketForecast(context, selection, forceRefresh = forceMarketRefresh)
            }
            val batch = quotesJob.await()
            ForecastHistoryStore.recordStationQuotes(context, batch.quotes)
            stations = batch.updatedStations
            quotes = batch.quotes
            stationPriceJumps = computeStationJumps(batch.quotes)
            lastStationsRefreshMs = System.currentTimeMillis()
            forecast = forecastJob.await()
            isLoading = false
        }
    }

    LaunchedEffect(Unit) {
        refreshAll(forceMarketRefresh = false)
    }

    // Auto-refresh live station prices when returning to the app after >2 minutes
    DisposableEffect(context) {
        val owner = context as? LifecycleOwner
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME &&
                !isLoading &&
                stations.isNotEmpty() &&
                lastStationsRefreshMs > 0L &&
                (System.currentTimeMillis() - lastStationsRefreshMs) > 120_000L
            ) {
                refreshStationsOnly(stations, forceRefresh = true)
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose {
            owner?.lifecycle?.removeObserver(observer)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        FuelSenseAmbientBackground(theme = theme)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
        Scaffold(
            containerColor = Color.Transparent,
            floatingActionButton = {
                FloatingActionButton(
                    onClick = {
                        if (stations.size >= StationStore.MAX_STATIONS) {
                            showLimitDialog = true
                        } else {
                            showAddDialog = true
                        }
                    },
                    containerColor = theme.accentPrimary,
                    contentColor = theme.onAccent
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
                contentPadding = PaddingValues(top = 12.dp, bottom = 96.dp)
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
                                    Text("v2.11.0", fontSize = 11.sp, color = AccentBlue, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Text(
                                text = "@strofakias",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = AccentBlue.copy(alpha = 0.85f)
                            )
                            Text(
                                text = "Απλή Αμόλυβδη 95 · Πρόβλεψη",
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = GlassCard,
                                border = BorderStroke(1.dp, GlassBorder)
                            ) {
                                IconButton(
                                    onClick = { refreshAll(forceMarketRefresh = true) },
                                    enabled = !isLoading,
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = "Ανανέωση",
                                        tint = AccentBlue,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = GlassCard,
                                border = BorderStroke(1.dp, GlassBorder)
                            ) {
                                IconButton(
                                    onClick = { showSettingsDialog = true },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Settings,
                                        contentDescription = "Επιλογή θέματος",
                                        tint = AccentBlue,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    FillAmountBar(
                        selection = fillSelection,
                        onSelect = { newSel ->
                            fillSelection = newSel
                            StationStore.saveFillSelection(context, newSel)
                            forecast = forecast?.let { ForecastEngine.rescaleForFillSelection(it, newSel) }
                        }
                    )
                }

                val isSimpleMode = currentViewMode == AppViewMode.SIMPLE

                item {
                    if (isLoading && forecast == null) {
                        LoadingGlassCard(
                            if (isSimpleMode) "Ενημέρωση τιμών & πρόβλεψης..."
                            else "Υπολογισμός πρόβλεψης & εκπαίδευση μοντέλου..."
                        )
                    } else {
                        forecast?.let { fc ->
                            if (isSimpleMode) {
                                SimpleForecastGlassCard(
                                    f = fc,
                                    onOpenSettings = { showSettingsDialog = true }
                                )
                            } else {
                                ForecastGlassCard(fc)
                            }
                        }
                    }
                }

                if (!isSimpleMode) {
                    forecast?.takeIf { it.error == null && it.chartPoints.size >= 20 }?.let { fc ->
                        item {
                            PriceForecastChartCard(fc)
                        }
                    }

                    forecast?.takeIf { it.error == null && it.internationalPoints30d.size >= 5 }?.let { fc ->
                        item {
                            InternationalPriceChartCard(fc)
                        }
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
                            text = "ΤΑ ΠΡΑΤΗΡΙΑ ΜΟΥ (${stations.size}/${StationStore.MAX_STATIONS})",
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
                        fillSelection = fillSelection,
                        forecast = forecast,
                        recentPriceJumpEur = stationPriceJumps[quote.station.id],
                        isSimpleMode = isSimpleMode,
                        onOpenMaps = { openStationInGoogleMaps(context, quote.station) },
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

                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { showInfoDialog = true },
                        shape = RoundedCornerShape(14.dp),
                        color = GlassCard,
                        border = BorderStroke(1.dp, GlassBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = "Πληροφορίες",
                                tint = AccentBlue,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Info · Πώς δουλεύει & Συντομογραφίες",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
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
                if (stations.size >= StationStore.MAX_STATIONS) {
                    showAddDialog = false
                    showLimitDialog = true
                    return@AddStationDialog
                }
                val stableId = candidate.deixtoId?.takeIf { it.isNotBlank() }
                    ?: "fm_${candidate.fuelmapId}"
                val newSt = SavedStation(
                    id = stableId,
                    deixtoId = candidate.deixtoId,
                    fuelmapId = candidate.fuelmapId,
                    brand = candidate.brand,
                    label = "${candidate.brand} — ${candidate.address}",
                    address = candidate.address,
                    lat = candidate.lat,
                    lon = candidate.lon
                )
                val updated = (stations + newSt).take(StationStore.MAX_STATIONS)
                stations = updated
                StationStore.saveStations(context, updated)
                showAddDialog = false
                refreshStationsOnly(updated)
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
                refreshStationsOnly(stations)
            },
            onClear = {
                StationStore.clearManualQuote(context, quote.station.id)
                editingStation = null
                refreshStationsOnly(stations)
            }
        )
    }

    if (showInfoDialog) {
        AppInfoDialog(
            versionLabel = "v2.11.0",
            onDismiss = { showInfoDialog = false }
        )
    }

    if (showSettingsDialog) {
        SettingsDialog(
            selectedViewMode = currentViewMode,
            onSelectViewMode = onSelectViewMode,
            selectedThemeId = currentThemeId,
            onSelectTheme = onSelectTheme,
            onDismiss = { showSettingsDialog = false }
        )
    }

    if (showLimitDialog) {
        AlertDialog(
            onDismissRequest = { showLimitDialog = false },
            containerColor = LocalFuelSenseTheme.current.dialogBg,
            title = {
                Text(
                    text = "Όριο ${StationStore.MAX_STATIONS} πρατηρίων",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Έχεις φτάσει το μέγιστο όριο των ${StationStore.MAX_STATIONS} αποθηκευμένων πρατηρίων. Διέγραψε κάποιο από τη λίστα σου για να προσθέσεις νέο.",
                    color = TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                Button(onClick = { showLimitDialog = false }) {
                    Text("Εντάξει")
                }
            }
        )
    }
}

@Composable
private fun FillAmountBar(
    selection: FillSelection,
    onSelect: (FillSelection) -> Unit
) {
    val theme = LocalFuelSenseTheme.current
    val literOptions = listOf(20.0, 30.0, 40.0, 50.0, 60.0, 70.0, 80.0)
    val euroOptions = listOf(20.0, 30.0, 40.0, 50.0, 60.0, 70.0, 80.0, 90.0, 100.0)
    val chipCorner = if (theme.isBentoLayout) 11.dp else 9.dp
    val isLitersMode = selection.mode == FillInputMode.LITERS
    val isEurosMode = selection.mode == FillInputMode.EUROS

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Row 1: Tank volume in Liters (20-80L in 1 row)
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                text = if (isLitersMode) "Ποσότητα ρεζερβουάρ (${selection.liters.toInt()}L):" else "Ποσότητα ρεζερβουάρ (λίτρα):",
                color = if (isLitersMode) AccentBlue else TextSecondary,
                fontSize = 12.sp,
                fontWeight = if (isLitersMode) FontWeight.SemiBold else FontWeight.Medium
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                literOptions.forEach { liters ->
                    val active = isLitersMode && liters == selection.liters
                    Surface(
                        shape = RoundedCornerShape(chipCorner),
                        color = if (active) AccentBlue.copy(alpha = 0.22f) else GlassCard,
                        border = BorderStroke(1.dp, if (active) AccentBlue else GlassBorder),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(chipCorner))
                            .clickable {
                                onSelect(selection.copy(mode = FillInputMode.LITERS, liters = liters))
                            }
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(vertical = 7.dp)
                        ) {
                            Text(
                                text = "${liters.toInt()}L",
                                color = if (active) AccentBlue else TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }

        // Row 2: Fill budget in Euros (20-100€ in 1 row)
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                text = if (isEurosMode) "ή Ποσό γεμίσματος (${selection.euros.toInt()}€):" else "ή Ποσό γεμίσματος (€):",
                color = if (isEurosMode) AccentBlue else TextSecondary,
                fontSize = 12.sp,
                fontWeight = if (isEurosMode) FontWeight.SemiBold else FontWeight.Medium
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                euroOptions.forEach { euros ->
                    val active = isEurosMode && euros == selection.euros
                    val isThreeDigit = euros >= 100.0
                    Surface(
                        shape = RoundedCornerShape(chipCorner),
                        color = if (active) AccentBlue.copy(alpha = 0.22f) else GlassCard,
                        border = BorderStroke(1.dp, if (active) AccentBlue else GlassBorder),
                        modifier = Modifier
                            .weight(if (isThreeDigit) 1.24f else 1f)
                            .clip(RoundedCornerShape(chipCorner))
                            .clickable {
                                onSelect(selection.copy(mode = FillInputMode.EUROS, euros = euros))
                            }
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(vertical = 7.dp)
                        ) {
                            Text(
                                text = "${euros.toInt()}€",
                                color = if (active) AccentBlue else TextSecondary,
                                fontSize = if (isThreeDigit) 9.5.sp else 10.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SimpleForecastGlassCard(
    f: MarketForecastResult,
    onOpenSettings: () -> Unit
) {
    val theme = LocalFuelSenseTheme.current
    val badgeColor = when (f.overallSignal) {
        ForecastSignal.WAIT -> AccentGreen
        ForecastSignal.FILL_NOW -> AccentRed
        ForecastSignal.NEUTRAL -> AccentBlue
    }

    val isEurosMode = f.fillMode == FillInputMode.EUROS
    val simpleAdviceText = when {
        f.error != null -> f.subline
        f.overallSignal == ForecastSignal.WAIT -> if (isEurosMode) {
            String.format(
                Locale.US,
                "Οι τιμές αναμένεται να πέσουν — με %d€ θα πάρεις ~+%.2fL παραπάνω (~%.2f€).",
                f.fillBudgetEur.toInt(),
                f.bestActionGainLiters,
                f.bestActionGainEur
            )
        } else {
            String.format(
                Locale.US,
                "Οι τιμές αναμένεται να πέσουν — μπορείς να κερδίσεις ~%.2f€ στα %dL.",
                f.bestActionGainEur,
                f.tankLiters.toInt()
            )
        }
        f.overallSignal == ForecastSignal.FILL_NOW -> if (isEurosMode) {
            String.format(
                Locale.US,
                "Οι τιμές αναμένεται να ανέβουν — συμφέρει να γεμίσεις σήμερα (γλιτώνεις ~%.2fL / ~%.2f€ στα %d€).",
                f.bestActionGainLiters,
                f.bestActionGainEur,
                f.fillBudgetEur.toInt()
            )
        } else {
            String.format(
                Locale.US,
                "Οι τιμές αναμένεται να ανέβουν — συμφέρει να γεμίσεις σήμερα (~%.2f€ όφελος στα %dL).",
                f.bestActionGainEur,
                f.tankLiters.toInt()
            )
        }
        else -> "Δεν αναμένεται αξιόλογη αλλαγή τις επόμενες μέρες — βάλε όποτε σε βολεύει στο φθηνότερο πρατήριο."
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(theme.cardCornerDp.dp),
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
                    text = "Απλή προβολή",
                    color = TextSecondary,
                    fontSize = 10.5.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(theme.innerSurface)
                        .clickable { onOpenSettings() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            Text(
                text = simpleAdviceText,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 19.sp
            )

            if (f.horizons.isNotEmpty()) {
                HorizontalDivider(color = GlassBorder)
                Text(
                    text = "Τι αναμένεται τις επόμενες ημέρες",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (theme.isBentoLayout) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        f.horizons.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { h ->
                                    val simpleLabel = when (h.horizonDays) {
                                        1 -> "Αύριο"
                                        2 -> "Μεθαύριο"
                                        else -> "Σε ${h.horizonDays} μέρες"
                                    }
                                    val (trendWord, dColor) = when {
                                        h.deltaEurPerL <= -h.thresholdEurL -> "Πτώση" to AccentGreen
                                        h.deltaEurPerL >= h.thresholdEurL -> "Άνοδος" to AccentRed
                                        else -> "Σταθερή" to TextSecondary
                                    }
                                    Surface(
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(13.dp),
                                        color = theme.innerSurface,
                                        border = BorderStroke(1.dp, theme.innerBorder)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text(
                                                text = simpleLabel,
                                                color = TextSecondary,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = trendWord,
                                                color = dColor,
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            val numColor = when {
                                                h.deltaEurPerL <= -0.0005 -> AccentGreen
                                                h.deltaEurPerL >= 0.0005 -> AccentRed
                                                else -> TextSecondary
                                            }
                                            Text(
                                                text = if (isEurosMode) {
                                                    String.format(Locale.US, "%+.2fL / %d€", h.deltaLitersForBudget, f.fillBudgetEur.toInt())
                                                } else {
                                                    String.format(Locale.US, "%+.2f€ / %dL", h.deltaForTankEur, f.tankLiters.toInt())
                                                },
                                                color = numColor.copy(alpha = 0.92f),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        f.horizons.forEach { h ->
                            val simpleLabel = when (h.horizonDays) {
                                1 -> "Αύριο"
                                2 -> "Μεθαύριο"
                                else -> "Σε ${h.horizonDays} μέρες"
                            }
                            val (trendText, dColor) = when {
                                h.deltaEurPerL <= -h.thresholdEurL -> (if (isEurosMode) {
                                    String.format(Locale.US, "Πτώση (%+.2fL στα %d€)", h.deltaLitersForBudget, f.fillBudgetEur.toInt())
                                } else {
                                    String.format(Locale.US, "Πτώση (%+.2f€ στα %dL)", h.deltaForTankEur, f.tankLiters.toInt())
                                }) to AccentGreen
                                h.deltaEurPerL >= h.thresholdEurL -> (if (isEurosMode) {
                                    String.format(Locale.US, "Άνοδος (%+.2fL στα %d€)", h.deltaLitersForBudget, f.fillBudgetEur.toInt())
                                } else {
                                    String.format(Locale.US, "Άνοδος (%+.2f€ στα %dL)", h.deltaForTankEur, f.tankLiters.toInt())
                                }) to AccentRed
                                else -> "Σταθερή τιμή" to TextSecondary
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = simpleLabel,
                                    color = TextPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = trendText,
                                    color = dColor,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ForecastGlassCard(f: MarketForecastResult) {
    val badgeColor = when (f.overallSignal) {
        ForecastSignal.WAIT -> AccentGreen
        ForecastSignal.FILL_NOW -> AccentRed
        ForecastSignal.NEUTRAL -> AccentBlue
    }
    val confColor = when (f.confidenceLevel) {
        ConfidenceLevel.HIGH -> AccentGreen
        ConfidenceLevel.MEDIUM -> AccentAmber
        ConfidenceLevel.LOW -> AccentRed
    }

    val theme = LocalFuelSenseTheme.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(theme.cardCornerDp.dp),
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
                if (f.error == null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(confColor.copy(alpha = 0.16f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "${f.confidenceLevel.label} ${f.confidenceScore}%",
                            color = confColor,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            Text(
                text = f.subline,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )

            if (f.diagnostics.isNotEmpty()) {
                Text(
                    text = f.diagnostics.joinToString(" · "),
                    color = if (f.confidenceLevel == ConfidenceLevel.LOW) AccentAmber else TextSecondary,
                    fontSize = 11.sp
                )
            }

            if (f.horizons.isNotEmpty()) {
                HorizontalDivider(color = GlassBorder)
                if (theme.isBentoLayout) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        f.horizons.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { h ->
                                    val dColor = when {
                                        h.deltaEurPerL <= -0.0005 -> AccentGreen
                                        h.deltaEurPerL >= 0.0005 -> AccentRed
                                        else -> TextSecondary
                                    }
                                    Surface(
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(13.dp),
                                        color = theme.innerSurface,
                                        border = BorderStroke(1.dp, theme.innerBorder)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = h.label,
                                                    color = TextSecondary,
                                                    fontSize = 10.5.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    text = "${h.dirAccPct.toInt()}% bt",
                                                    color = TextSecondary.copy(alpha = 0.8f),
                                                    fontSize = 9.5.sp
                                                )
                                            }
                                            Text(
                                                text = if (f.fillMode == FillInputMode.EUROS) {
                                                    String.format(Locale.US, "%+.2fL/%d€", h.deltaLitersForBudget, f.fillBudgetEur.toInt())
                                                } else {
                                                    String.format(Locale.US, "%+.2f€/%dL", h.deltaForTankEur, f.tankLiters.toInt())
                                                },
                                                color = dColor,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = String.format(Locale.US, "%+.2f%%", h.deltaPct),
                                                color = dColor.copy(alpha = 0.9f),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                } else {
                    f.horizons.forEach { h ->
                        val dColor = when {
                            h.deltaEurPerL <= -0.0005 -> AccentGreen
                            h.deltaEurPerL >= 0.0005 -> AccentRed
                            else -> TextSecondary
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = h.label,
                                color = TextPrimary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1.25f)
                            )
                            Text(
                                text = String.format(Locale.US, "%+.2f%%", h.deltaPct),
                                color = dColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(0.70f)
                            )
                            Text(
                                text = if (f.fillMode == FillInputMode.EUROS) {
                                    String.format(Locale.US, "%+.2fL/%d€", h.deltaLitersForBudget, f.fillBudgetEur.toInt())
                                } else {
                                    String.format(Locale.US, "%+.2f€/%dL", h.deltaForTankEur, f.tankLiters.toInt())
                                },
                                color = dColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1.05f)
                            )
                            Text(
                                text = "${h.dirAccPct.toInt()}% bt",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            if (f.latestBrentUsd > 0) {
                HorizontalDivider(color = GlassBorder)
                Text(
                    text = String.format(
                        Locale.US,
                        "Brent: $%.2f · RBOB: $%.2f · EUR/USD: %.4f · Μ.Ο.: %.3f€ (Προ φόρων: %.3f€)",
                        f.latestBrentUsd, f.latestRbobUsd, f.latestEurUsd, f.latestRetailAvgEur, f.netPreTaxRetailEur
                    ),
                    color = TextSecondary,
                    fontSize = 11.sp
                )
                val scorecardText = f.liveScorecard?.let { sc ->
                    String.format(
                        Locale.US,
                        "Live έλεγχος (%d προβλ.): %.0f%% φορά · MAE ±%.3f€/L",
                        sc.evaluatedCount, sc.hitRatePct, sc.realizedMaeEurL
                    )
                } ?: "Live έλεγχος: καταγραφή σε εξέλιξη (πρώτη μέτρηση σε 2-3 μέρες)"

                Text(
                    text = "$scorecardText · Μοντέλο ${f.modelVersionLabel} (${f.refDate})",
                    color = TextSecondary.copy(alpha = 0.85f),
                    fontSize = 10.sp
                )
            }
        }
    }
}

private fun openStationInGoogleMaps(context: Context, station: SavedStation) {
    val label = Uri.encode("${station.brand} ${station.address}".trim())
    val hasCoords = station.lat != 0.0 && station.lon != 0.0
    val geoUri = if (hasCoords) {
        Uri.parse("geo:${station.lat},${station.lon}?q=${station.lat},${station.lon}($label)")
    } else {
        Uri.parse("geo:0,0?q=$label")
    }
    val mapsIntent = Intent(Intent.ACTION_VIEW, geoUri).apply {
        setPackage("com.google.android.apps.maps")
    }
    try {
        context.startActivity(mapsIntent)
    } catch (_: ActivityNotFoundException) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, geoUri))
        } catch (_: Exception) {
            val webUrl = if (hasCoords) {
                "https://www.google.com/maps/search/?api=1&query=${station.lat},${station.lon}"
            } else {
                "https://www.google.com/maps/search/?api=1&query=$label"
            }
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)))
            } catch (_: Exception) {
                // No browser or maps app available
            }
        }
    }
}

@Composable
private fun StationGlassCard(
    quote: LiveStationQuote,
    cheapestPrice: Double?,
    fillSelection: FillSelection,
    forecast: MarketForecastResult?,
    recentPriceJumpEur: Double?,
    isSimpleMode: Boolean,
    onOpenMaps: () -> Unit,
    onEditManual: () -> Unit,
    onDelete: () -> Unit
) {
    val isCheapest = quote.priceEur != null && cheapestPrice != null && quote.priceEur == cheapestPrice
    val borderCol = if (isCheapest) AccentGreen.copy(alpha = 0.6f) else GlassBorder

    val stationCorner = (LocalFuelSenseTheme.current.cardCornerDp - 2).coerceAtLeast(12).dp
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(stationCorner))
            .clickable { onOpenMaps() },
        shape = RoundedCornerShape(stationCorner),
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
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BrandLogoBadge(
                        brand = quote.station.brand,
                        badgeSize = 42.dp
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        val fullTitle = if (quote.station.address.isNotBlank()) {
                            "${quote.station.brand} — ${quote.station.address}"
                        } else {
                            quote.station.label
                        }
                        Text(
                            text = fullTitle,
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            lineHeight = 18.sp
                        )
                        quote.fuelName?.takeIf { it.isNotBlank() }?.let { productName ->
                            Text(
                                text = productName,
                                color = TextSecondary,
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = quote.priceEur?.let { String.format(Locale.US, "%.3f €", it) } ?: "—",
                        color = if (isCheapest) AccentGreen else TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp
                    )
                    if (isCheapest) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(AccentGreen.copy(alpha = 0.16f))
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = "Φθηνότερο",
                                color = AccentGreen,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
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
                    if (quote.winningSource == PriceSource.MANUAL) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(AccentAmber.copy(alpha = 0.16f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Χειροκίνητη",
                                color = AccentAmber,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    } else if (quote.winningSource == PriceSource.CACHE) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(TextSecondary.copy(alpha = 0.16f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Αποθηκευμένη",
                                color = TextSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Text(
                        text = "Ενημέρωση: ${quote.uploadedAtDisplay}",
                        color = TextSecondary,
                        fontSize = 10.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onOpenMaps, modifier = Modifier.size(30.dp)) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = "Άνοιγμα στο Google Maps",
                            tint = AccentBlue,
                            modifier = Modifier.size(16.dp)
                        )
                    }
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
                val diffFromCheapestPerL = if (cheapestPrice != null) (quote.priceEur - cheapestPrice) else 0.0
                val hasLoss: Boolean
                val diffText = if (fillSelection.mode == FillInputMode.EUROS) {
                    val budget = fillSelection.euros
                    val litersReceived = if (quote.priceEur > 0.0) budget / quote.priceEur else 0.0
                    val maxLiters = if (cheapestPrice != null && cheapestPrice > 0.0) budget / cheapestPrice else litersReceived
                    val litersLost = (maxLiters - litersReceived).coerceAtLeast(0.0)
                    hasLoss = !isCheapest && litersLost >= 0.01
                    when {
                        isCheapest -> String.format(Locale.US, "Φθηνότερο · %d€ = %.2fL", budget.toInt(), litersReceived)
                        hasLoss -> String.format(
                            Locale.US,
                            "%d€ = %.2fL (-%.2fL λιγότερα)",
                            budget.toInt(),
                            litersReceived,
                            litersLost
                        )
                        else -> String.format(Locale.US, "%d€ = %.2fL", budget.toInt(), litersReceived)
                    }
                } else {
                    val liters = fillSelection.liters
                    val tankCost = quote.priceEur * liters
                    val diffFromCheapest = diffFromCheapestPerL * liters
                    hasLoss = !isCheapest && diffFromCheapest >= 0.01
                    when {
                        isCheapest -> "Φθηνότερο · ${liters.toInt()}L = ${String.format(Locale.US, "%.2f€", tankCost)}"
                        hasLoss -> "${liters.toInt()}L = ${String.format(Locale.US, "%.2f€", tankCost)} (+${String.format(Locale.US, "%.2f€", diffFromCheapest)} ακριβότερο)"
                        else -> "${liters.toInt()}L = ${String.format(Locale.US, "%.2f€", tankCost)}"
                    }
                }

                val diffLineColor = when {
                    isCheapest -> AccentGreen
                    hasLoss -> AccentRed
                    else -> TextSecondary
                }

                Text(
                    text = diffText,
                    color = diffLineColor,
                    fontSize = 12.sp,
                    fontWeight = if (isCheapest || hasLoss) FontWeight.Medium else FontWeight.Normal
                )

                // Έξυπνες ενδείξεις ανά πρατήριο (μόνο στην Πλήρη προβολή για να μένει καθαρή η Απλή)
                if (!isSimpleMode) {
                    val isCompetitive = cheapestPrice == null || diffFromCheapestPerL <= 0.015
                    val risingMarket = forecast?.overallSignal == ForecastSignal.FILL_NOW
                    val fallingMarket = forecast?.overallSignal == ForecastSignal.WAIT &&
                        forecast?.confidenceLevel != ConfidenceLevel.LOW
                    val ageH = quote.ageHours

                    when {
                        isCompetitive && risingMarket && (ageH ?: 0.0) >= 24.0 -> {
                            Text(
                                text = "Ευκαιρία: παλιά τιμή (>24ώ) ενώ η αγορά ανεβαίνει — πρόλαβέ την σήμερα.",
                                color = AccentGreen,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        risingMarket && (ageH ?: 99.0) < 12.0 && (recentPriceJumpEur ?: 0.0) >= 0.008 -> {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Προσοχή: ανέβασε ήδη +%.3f€/L πρόσφατα (πιθανόν προεξόφλησε την άνοδο).",
                                    recentPriceJumpEur!!
                                ),
                                color = AccentRed,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        isCompetitive && fallingMarket -> {
                            Text(
                                text = "Πρόβλεψη πτώσης αγοράς — αν δεν βιάζεσαι, συμφέρει αναμονή.",
                                color = AccentGreen,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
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
        containerColor = LocalFuelSenseTheme.current.dialogBg,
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

@SuppressLint("MissingPermission")
private fun getLastKnownDeviceLocation(context: Context): Pair<Double, Double>? {
    val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    if (!hasFine && !hasCoarse) return null

    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val providers = listOf(
        LocationManager.GPS_PROVIDER,
        LocationManager.NETWORK_PROVIDER,
        LocationManager.PASSIVE_PROVIDER
    )
    var best: Location? = null
    for (p in providers) {
        val loc = try {
            lm.getLastKnownLocation(p)
        } catch (_: Exception) {
            null
        }
        if (loc != null && (best == null || loc.time > best.time)) {
            best = loc
        }
    }
    return best?.let { it.latitude to it.longitude }
}

private enum class SearchSortMode { DISTANCE, PRICE }

@Composable
private fun AddStationDialog(
    existingStations: List<SavedStation>,
    onDismiss: () -> Unit,
    onAdd: (NearbyStationCandidate) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val defaultCenterLat = existingStations.map { it.lat }.filter { it != 0.0 }.average().takeIf { !it.isNaN() } ?: 37.9838
    val defaultCenterLon = existingStations.map { it.lon }.filter { it != 0.0 }.average().takeIf { !it.isNaN() } ?: 23.7275

    var inputText by remember { mutableStateOf("") }
    var filterText by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(SearchSortMode.DISTANCE) }
    var candidates by remember { mutableStateOf<List<NearbyStationCandidate>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("Αναζήτηση κοντά στα αποθηκευμένα πρατήριά σου...") }

    val existingDeixto = existingStations.mapNotNull { it.deixtoId }.toSet()
    val existingFm = existingStations.mapNotNull { it.fuelmapId }.toSet()

    fun runNearbySearch(lat: Double, lon: Double, areaLabel: String) {
        scope.launch {
            searching = true
            statusMsg = "Αναζήτηση πρατηρίων ($areaLabel)..."
            try {
                val res = DualPriceRepository.searchNearbyMerged(lat, lon)
                    .filterNot { c ->
                        (c.deixtoId != null && c.deixtoId in existingDeixto) ||
                            (c.fuelmapId != null && c.fuelmapId in existingFm)
                    }
                candidates = res
                statusMsg = "Περιοχή: $areaLabel · βρέθηκαν ${res.size} πρατήρια."
            } catch (e: Exception) {
                statusMsg = "Σφάλμα αναζήτησης: ${e.message}"
            }
            searching = false
        }
    }

    fun doSmartSearch(queryOverride: String? = null) {
        val q = (queryOverride ?: inputText).trim()
        if (q.isBlank()) {
            runNearbySearch(defaultCenterLat, defaultCenterLon, "Κοντά στα δικά μου")
            return
        }
        scope.launch {
            searching = true
            statusMsg = "Εύρεση τοποθεσίας για «$q»..."
            val resolved = PlaceGeocoder.resolveInput(q)
            if (resolved == null) {
                statusMsg = "Δεν βρέθηκε η τοποθεσία. Δοκίμασε περιοχή (π.χ. «Αθήνα»), Google Maps link ή «37.9838, 23.7275»."
                searching = false
                return@launch
            }
            runNearbySearch(resolved.lat, resolved.lon, resolved.label)
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            val loc = getLastKnownDeviceLocation(context)
            if (loc != null) {
                inputText = String.format(Locale.US, "%.4f, %.4f", loc.first, loc.second)
                runNearbySearch(loc.first, loc.second, "Η τοποθεσία μου")
            } else {
                statusMsg = "Δεν βρέθηκε πρόσφατο σήμα GPS. Ενεργοποίησε την Τοποθεσία ή γράψε περιοχή."
            }
        } else {
            statusMsg = "Δεν δόθηκε άδεια τοποθεσίας. Μπορείς να γράψεις απλώς περιοχή ή διεύθυνση."
        }
    }

    fun searchNearMe() {
        val loc = getLastKnownDeviceLocation(context)
        if (loc != null) {
            inputText = String.format(Locale.US, "%.4f, %.4f", loc.first, loc.second)
            runNearbySearch(loc.first, loc.second, "Η τοποθεσία μου")
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION
                )
            )
        }
    }

    LaunchedEffect(Unit) {
        if (existingStations.isNotEmpty()) {
            runNearbySearch(defaultCenterLat, defaultCenterLon, "Κοντά στα δικά μου")
        } else {
            statusMsg = "Γράψε περιοχή/διεύθυνση ή πάτα «Κοντά μου» (GPS) για να βρεις πρατήρια."
        }
    }

    val filtered = remember(candidates, filterText, sortMode) {
        val matched = candidates.filter { c ->
            GeoMatchUtils.matchesSearchQuery(filterText, c.brand, c.address)
        }
        when (sortMode) {
            SearchSortMode.DISTANCE -> matched.sortedWith(
                compareBy<NearbyStationCandidate> { it.distanceKm ?: 999.0 }
                    .thenBy { it.previewPrice95 ?: 99.0 }
            )
            SearchSortMode.PRICE -> matched.sortedWith(
                compareBy<NearbyStationCandidate> { it.previewPrice95 ?: 99.0 }
                    .thenBy { it.distanceKm ?: 999.0 }
            )
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(22.dp),
            color = LocalFuelSenseTheme.current.dialogBg,
            border = BorderStroke(1.dp, GlassBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Προσθήκη Πρατηρίου",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                        Text(
                            text = "Αποθηκευμένα: ${existingStations.size}/${StationStore.MAX_STATIONS}",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Κλείσιμο", tint = TextSecondary)
                    }
                }

                // 1. Smart search field (Area / Address / Maps link / Coords)
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    label = { Text("Περιοχή, διεύθυνση ή Google Maps link", fontSize = 12.sp) },
                    placeholder = { Text("π.χ. Αθήνα, Σταδίου 10 ή Maps link...", fontSize = 12.sp, color = TextSecondary) },
                    singleLine = true,
                    trailingIcon = {
                        if (inputText.isNotBlank()) {
                            IconButton(onClick = { inputText = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "Καθαρισμός", tint = TextSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { doSmartSearch() }),
                    modifier = Modifier.fillMaxWidth()
                )

                // 2. Search + GPS buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { doSmartSearch() },
                        enabled = !searching,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Αναζήτηση", fontSize = 13.sp)
                    }
                    OutlinedButton(
                        onClick = { searchNearMe() },
                        enabled = !searching,
                        border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.6f))
                    ) {
                        Icon(Icons.Default.MyLocation, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Κοντά μου", color = AccentBlue, fontSize = 13.sp)
                    }
                }

                // 4. Full-width accent-insensitive filter field
                OutlinedTextField(
                    value = filterText,
                    onValueChange = { filterText = it },
                    label = { Text("Φίλτρο οδού, αριθμού ή μάρκας (αγνοεί τόνους)", fontSize = 11.sp) },
                    placeholder = { Text("π.χ. οδός, αριθμός ή eko", fontSize = 12.sp, color = TextSecondary) },
                    singleLine = true,
                    trailingIcon = {
                        if (filterText.isNotBlank()) {
                            IconButton(onClick = { filterText = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "Καθαρισμός φίλτρου", tint = TextSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                // 5. Status + Sort toggle row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val countText = if (filterText.isBlank()) {
                        statusMsg
                    } else {
                        "Εμφάνιση ${filtered.size} από ${candidates.size} πρατήρια"
                    }
                    Text(
                        text = countText,
                        color = if (filterText.isNotBlank() && filtered.isEmpty()) AccentAmber else TextSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f),
                        maxLines = 2
                    )
                    Spacer(Modifier.width(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(
                            SearchSortMode.DISTANCE to "Απόσταση",
                            SearchSortMode.PRICE to "Τιμή"
                        ).forEach { (mode, lbl) ->
                            val active = sortMode == mode
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (active) AccentBlue.copy(alpha = 0.22f) else GlassCard,
                                border = BorderStroke(1.dp, if (active) AccentBlue else GlassBorder),
                                modifier = Modifier.clickable { sortMode = mode }
                            ) {
                                Text(
                                    text = lbl,
                                    color = if (active) AccentBlue else TextSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                // 6. Results list
                if (searching) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = AccentBlue)
                        Spacer(Modifier.width(10.dp))
                        Text("Φόρτωση πρατηρίων...", color = TextSecondary, fontSize = 12.sp)
                    }
                } else if (filtered.isEmpty() && candidates.isNotEmpty()) {
                    Text(
                        text = "Κανένα από τα ${candidates.size} πρατήρια δεν ταιριάζει με «$filterText». Δοκίμασε λιγότερες λέξεις ή καθάρισε το φίλτρο.",
                        color = AccentAmber,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(min = 120.dp, max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filtered, key = { it.key }) { c ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = GlassCard,
                                border = BorderStroke(1.dp, GlassBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onAdd(c) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    BrandLogoBadge(brand = c.brand, badgeSize = 36.dp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(c.brand, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text(c.address, color = TextSecondary, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        c.distanceKm?.let { dist ->
                                            Text(
                                                text = String.format(Locale.US, "%.1f km", dist),
                                                color = AccentBlue,
                                                fontSize = 10.sp
                                            )
                                        }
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
            }
        }
    }
}
