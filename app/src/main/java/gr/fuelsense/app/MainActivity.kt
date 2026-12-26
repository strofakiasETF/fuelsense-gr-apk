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
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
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
    var refreshMode by remember { mutableStateOf(ThemeStore.loadRefreshMode(context)) }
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
        val compactTypography = remember {
            Typography(
                bodyLarge = TextStyle(fontSize = 14.sp, lineHeight = TextUnit.Unspecified),
                bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = TextUnit.Unspecified),
                bodySmall = TextStyle(fontSize = 11.sp, lineHeight = TextUnit.Unspecified),
                titleMedium = TextStyle(fontSize = 15.sp, lineHeight = TextUnit.Unspecified),
                titleSmall = TextStyle(fontSize = 13.sp, lineHeight = TextUnit.Unspecified),
                labelLarge = TextStyle(fontSize = 13.sp, lineHeight = TextUnit.Unspecified),
                labelMedium = TextStyle(fontSize = 11.sp, lineHeight = TextUnit.Unspecified),
                labelSmall = TextStyle(fontSize = 10.sp, lineHeight = TextUnit.Unspecified)
            )
        }
        MaterialTheme(colorScheme = colorScheme, typography = compactTypography) {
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
                },
                currentRefreshMode = refreshMode,
                onSelectRefreshMode = { newRefresh ->
                    refreshMode = newRefresh
                    ThemeStore.saveRefreshMode(context, newRefresh)
                },
                onReloadSettingsFromBackup = {
                    themeId = ThemeStore.loadThemeId(context)
                    viewMode = ThemeStore.loadViewMode(context)
                    refreshMode = ThemeStore.loadRefreshMode(context)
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
    onSelectViewMode: (AppViewMode) -> Unit,
    currentRefreshMode: ForegroundRefreshMode,
    onSelectRefreshMode: (ForegroundRefreshMode) -> Unit,
    onReloadSettingsFromBackup: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val theme = LocalFuelSenseTheme.current

    var selectedFuel by remember { mutableStateOf(StationStore.loadSelectedFuelType(context)) }
    var activeFuelToken by remember { mutableStateOf(0) }
    var stations by remember { mutableStateOf(StationStore.loadStations(context)) }
    var fillSelection by remember { mutableStateOf(StationStore.loadFillSelection(context)) }
    var quotes by remember { mutableStateOf<List<LiveStationQuote>>(emptyList()) }
    var forecast by remember { mutableStateOf<MarketForecastResult?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var showLiveTrackingDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showLimitDialog by remember { mutableStateOf(false) }
    var editingStation by remember { mutableStateOf<LiveStationQuote?>(null) }
    var backupStatusMessage by remember { mutableStateOf<String?>(null) }

    var stationPriceJumps by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    var lastStationsRefreshMs by remember { mutableStateOf(LocalCacheAndBackupStore.loadLastRefreshTimestamp(context, selectedFuel)) }
    var freshnessTick by remember { mutableStateOf(0) }

    // Lightweight foreground-only ticker to keep "Ενημερώθηκε πριν Xλ" accurate while screen is visible
    LaunchedEffect(lastStationsRefreshMs) {
        while (lastStationsRefreshMs > 0L) {
            delay(30_000L)
            freshnessTick++
        }
    }

    fun formatFreshnessText(lastMs: Long): String {
        if (lastMs <= 0L) return "Πρόβλεψη"
        val mins = ((System.currentTimeMillis() - lastMs).coerceAtLeast(0L)) / 60_000L
        return when {
            mins < 1L -> "Ενημερώθηκε μόλις τώρα"
            mins < 60L -> "Ενημερώθηκε πριν ${mins}λ"
            mins < 24L * 60L -> "Ενημερώθηκε πριν ${mins / 60L}ώ"
            else -> "Ενημερώθηκε πριν ${mins / (24L * 60L)}μ"
        }
    }

    fun refreshStationsOnly(
        currentStations: List<SavedStation> = stations,
        fuel: FuelType = selectedFuel,
        forceRefresh: Boolean = true
    ) {
        val reqToken = activeFuelToken
        scope.launch {
            isLoading = true
            try {
                val batch = DualPriceRepository.fetchAllStationsDual(
                    context = context,
                    stations = currentStations,
                    fuelType = fuel,
                    forceRefresh = forceRefresh
                )
                val (jumps, nowTs) = withContext(Dispatchers.IO) {
                    ForecastHistoryStore.recordStationQuotes(context, batch.quotes, fuel)
                    val ts = System.currentTimeMillis()
                    LocalCacheAndBackupStore.saveLastRefreshTimestamp(context, ts, fuel)
                    ForecastHistoryStore.computeAllStationPriceJumps(context, batch.quotes, fuel) to ts
                }
                if (reqToken != activeFuelToken || selectedFuel != fuel) return@launch
                stations = batch.updatedStations
                quotes = batch.quotes
                stationPriceJumps = jumps
                lastStationsRefreshMs = nowTs
                val cheapestLiveEur = batch.quotes.mapNotNull { it.priceEur }.minOrNull()
                forecast = forecast?.let {
                    ForecastEngine.rescaleForFillSelection(it, fillSelection, cheapestLiveEur)
                }
            } finally {
                if (reqToken == activeFuelToken) {
                    isLoading = false
                }
            }
        }
    }

    /**
     * Truly parallel refresh with progressive UI rendering:
     * stations and market forecast run simultaneously and each updates the screen as soon as it completes.
     */
    fun refreshAll(
        currentStations: List<SavedStation> = stations,
        selection: FillSelection = fillSelection,
        fuel: FuelType = selectedFuel,
        forceMarketRefresh: Boolean = false
    ) {
        val reqToken = activeFuelToken
        scope.launch {
            isLoading = true
            try {
                val initialCheapest = quotes.mapNotNull { it.priceEur }.minOrNull()
                var latestLiveCheapest: Double? = initialCheapest

                val quotesDeferred = async {
                    DualPriceRepository.fetchAllStationsDual(
                        context = context,
                        stations = currentStations,
                        fuelType = fuel,
                        forceRefresh = true
                    )
                }
                val forecastDeferred = async {
                    ForecastEngine.computeMarketForecast(
                        context = context,
                        fillSelection = selection,
                        fuelType = fuel,
                        forceRefresh = forceMarketRefresh,
                        cheapestStationPriceEur = initialCheapest
                    )
                }

                val applyQuotesJob = launch {
                    val batch = quotesDeferred.await()
                    val cheapestNow = batch.quotes.mapNotNull { it.priceEur }.minOrNull()
                    latestLiveCheapest = cheapestNow
                    val (jumps, nowTs) = withContext(Dispatchers.IO) {
                        ForecastHistoryStore.recordStationQuotes(context, batch.quotes, fuel)
                        val ts = System.currentTimeMillis()
                        LocalCacheAndBackupStore.saveLastRefreshTimestamp(context, ts, fuel)
                        ForecastHistoryStore.computeAllStationPriceJumps(context, batch.quotes, fuel) to ts
                    }
                    if (reqToken != activeFuelToken || selectedFuel != fuel) return@launch
                    stations = batch.updatedStations
                    quotes = batch.quotes
                    stationPriceJumps = jumps
                    lastStationsRefreshMs = nowTs
                    forecast = forecast?.let { curFc ->
                        ForecastEngine.rescaleForFillSelection(curFc, selection, cheapestNow)
                    }
                }

                val applyForecastJob = launch {
                    val rawFc = forecastDeferred.await()
                    val adjusted = ForecastEngine.rescaleForFillSelection(rawFc, selection, latestLiveCheapest)
                    if (reqToken != activeFuelToken || selectedFuel != fuel) return@launch
                    forecast = adjusted
                }

                applyQuotesJob.join()
                applyForecastJob.join()
            } finally {
                if (reqToken == activeFuelToken) {
                    isLoading = false
                }
            }
        }
    }

    fun switchFuelType(newFuel: FuelType) {
        if (newFuel == selectedFuel) return
        selectedFuel = newFuel
        activeFuelToken++
        StationStore.saveSelectedFuelType(context, newFuel)
        val reqToken = activeFuelToken
        scope.launch {
            val (cachedQuotes, cachedFcPair, cachedJumps, cachedRefreshMs) = withContext(Dispatchers.IO) {
                val cQuotes = LocalCacheAndBackupStore.buildCachedStationQuotes(context, stations, newFuel)
                val cFc = LocalCacheAndBackupStore.loadForecastResult(context, newFuel)
                val cJumps = ForecastHistoryStore.computeAllStationPriceJumps(context, cQuotes, newFuel)
                val cTs = LocalCacheAndBackupStore.loadLastRefreshTimestamp(context, newFuel)
                QuadData(cQuotes, cFc, cJumps, cTs)
            }
            if (reqToken != activeFuelToken || selectedFuel != newFuel) return@launch
            quotes = cachedQuotes
            stationPriceJumps = cachedJumps
            lastStationsRefreshMs = cachedRefreshMs
            val cheapestCached = cachedQuotes.mapNotNull { it.priceEur }.minOrNull()
            forecast = cachedFcPair?.first?.let { fcDisk ->
                ForecastEngine.rescaleForFillSelection(fcDisk, fillSelection, cheapestCached)
            }

            val hasUsableCache = cachedFcPair != null && (stations.isEmpty() || cachedQuotes.any { it.priceEur != null })
            val ageMs = if (cachedRefreshMs > 0L) (System.currentTimeMillis() - cachedRefreshMs).coerceAtLeast(0L) else Long.MAX_VALUE
            val staleForMode = currentRefreshMode != ForegroundRefreshMode.MANUAL &&
                ageMs >= (currentRefreshMode.minutes.toLong() * 60_000L)

            if (!hasUsableCache || staleForMode) {
                refreshAll(currentStations = stations, selection = fillSelection, fuel = newFuel, forceMarketRefresh = false)
            } else {
                isLoading = false
            }
        }
    }

    // SAF Launchers for local JSON Backup & Restore (zero storage permissions needed)
    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val resMsg = withContext(Dispatchers.IO) {
                runCatching {
                    val jsonText = LocalCacheAndBackupStore.exportBackupJson(context)
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(jsonText.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("Αδυναμία εγγραφής αρχείου")
                    "Επιτυχής εξαγωγή backup JSON."
                }.getOrElse { e ->
                    "Αποτυχία εξαγωγής: ${e.message ?: "σφάλμα αρχείου"}"
                }
            }
            backupStatusMessage = resMsg
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val restore = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() }
                        ?: return@runCatching BackupRestoreResult(false, "Αποτυχία ανάγνωσης αρχείου.")
                    LocalCacheAndBackupStore.importBackupJson(context, text)
                }.getOrElse { e ->
                    BackupRestoreResult(false, "Αποτυχία εισαγωγής: ${e.message ?: "σφάλμα"}")
                }
            }
            backupStatusMessage = restore.message
            if (restore.ok) {
                onReloadSettingsFromBackup()
                val loadedFuel = StationStore.loadSelectedFuelType(context)
                val loadedStations = StationStore.loadStations(context)
                val loadedFill = StationStore.loadFillSelection(context)
                selectedFuel = loadedFuel
                activeFuelToken++
                stations = loadedStations
                fillSelection = loadedFill
                val cachedQ = withContext(Dispatchers.IO) {
                    LocalCacheAndBackupStore.buildCachedStationQuotes(context, loadedStations, loadedFuel)
                }
                quotes = cachedQ
                refreshAll(currentStations = loadedStations, selection = loadedFill, fuel = loadedFuel, forceMarketRefresh = false)
            }
        }
    }

    // Startup: Instant disk cache load (<50ms) + foreground-only refresh if stale or missing
    LaunchedEffect(Unit) {
        val initFuel = selectedFuel
        val (cachedQuotes, cachedFcPair, cachedJumps, cachedRefreshMs) = withContext(Dispatchers.IO) {
            val cQuotes = LocalCacheAndBackupStore.buildCachedStationQuotes(context, stations, initFuel)
            val cFc = LocalCacheAndBackupStore.loadForecastResult(context, initFuel)
            val cJumps = ForecastHistoryStore.computeAllStationPriceJumps(context, cQuotes, initFuel)
            val cTs = LocalCacheAndBackupStore.loadLastRefreshTimestamp(context, initFuel)
            QuadData(cQuotes, cFc, cJumps, cTs)
        }
        if (cachedQuotes.isNotEmpty()) {
            quotes = cachedQuotes
            stationPriceJumps = cachedJumps
        }
        val cheapestCached = cachedQuotes.mapNotNull { it.priceEur }.minOrNull()
        cachedFcPair?.first?.let { fcDisk ->
            forecast = ForecastEngine.rescaleForFillSelection(fcDisk, fillSelection, cheapestCached)
        }
        if (cachedRefreshMs > 0L) {
            lastStationsRefreshMs = cachedRefreshMs
        }

        val hasUsableCache = cachedFcPair != null && (stations.isEmpty() || cachedQuotes.any { it.priceEur != null })
        val ageMs = if (cachedRefreshMs > 0L) (System.currentTimeMillis() - cachedRefreshMs).coerceAtLeast(0L) else Long.MAX_VALUE
        val staleForMode = currentRefreshMode != ForegroundRefreshMode.MANUAL &&
            ageMs >= (currentRefreshMode.minutes.toLong() * 60_000L)

        if (!hasUsableCache || staleForMode) {
            refreshAll(forceMarketRefresh = false)
        }
    }

    // Foreground-only resume check respecting user's refresh interval (ZERO background refresh)
    val latestRefreshMode by rememberUpdatedState(currentRefreshMode)
    val latestStations by rememberUpdatedState(stations)
    val latestSelectedFuel by rememberUpdatedState(selectedFuel)
    val latestLastRefreshMs by rememberUpdatedState(lastStationsRefreshMs)
    val latestIsLoading by rememberUpdatedState(isLoading)

    DisposableEffect(context) {
        val owner = context as? LifecycleOwner
        val observer = LifecycleEventObserver { _, event ->
            val mode = latestRefreshMode
            if (event == Lifecycle.Event.ON_RESUME &&
                mode != ForegroundRefreshMode.MANUAL &&
                !latestIsLoading &&
                latestStations.isNotEmpty() &&
                latestLastRefreshMs > 0L &&
                (System.currentTimeMillis() - latestLastRefreshMs) >= (mode.minutes.toLong() * 60_000L)
            ) {
                refreshStationsOnly(latestStations, fuel = latestSelectedFuel, forceRefresh = true)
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
            containerColor = Color.Transparent
        ) { padding ->
            val freshnessLabel = remember(lastStationsRefreshMs, freshnessTick) {
                formatFreshnessText(lastStationsRefreshMs)
            }
            PullToRefreshContainerBox(
                isRefreshing = isLoading,
                onRefresh = { refreshAll(forceMarketRefresh = true) },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 20.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = "FuelSense GR",
                                fontSize = 22.sp,
                                lineHeight = 25.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Text(
                                text = "@strofakias",
                                fontSize = 11.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = AccentBlue.copy(alpha = 0.85f)
                            )
                            Text(
                                text = "${selectedFuel.fullLabel} · $freshnessLabel",
                                fontSize = 11.5.sp,
                                lineHeight = 14.sp,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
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
                    FuelTypeToggleBar(
                        selectedFuel = selectedFuel,
                        onSelect = { newFuel -> switchFuelType(newFuel) }
                    )
                }

                item {
                    FillAmountBar(
                        selection = fillSelection,
                        onSelect = { newSel ->
                            fillSelection = newSel
                            StationStore.saveFillSelection(context, newSel)
                            val cheapestNow = quotes.mapNotNull { it.priceEur }.minOrNull()
                            forecast = forecast?.let {
                                ForecastEngine.rescaleForFillSelection(it, newSel, cheapestNow)
                            }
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
                            ForecastGlassCard(
                                f = fc,
                                isSimpleMode = isSimpleMode,
                                onOpenLiveTracking = { showLiveTrackingDialog = true }
                            )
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "ΤΑ ΠΡΑΤΗΡΙΑ ΜΟΥ (${stations.size}/${StationStore.MAX_STATIONS})",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextSecondary,
                                letterSpacing = 0.8.sp
                            )
                            if (isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = AccentBlue
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = AccentBlue.copy(alpha = 0.18f),
                            border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    if (stations.size >= StationStore.MAX_STATIONS) {
                                        showLimitDialog = true
                                    } else {
                                        showAddDialog = true
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "Προσθήκη πρατηρίου",
                                    tint = AccentBlue,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Προσθήκη",
                                    color = AccentBlue,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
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
                        onEditManual = { editingStation = quote },
                        onDelete = {
                            val updated = stations.filterNot { it.id == quote.station.id }
                            stations = updated
                            StationStore.saveStations(context, updated)
                            StationStore.clearAllManualQuotesForStation(context, quote.station.id)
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
                    val trackedDaysBadge = forecast?.liveScorecard?.trackedDays ?: 0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            modifier = Modifier
                                .weight(1.1f)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { showLiveTrackingDialog = true },
                            shape = RoundedCornerShape(14.dp),
                            color = GlassCard,
                            border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Live Έλεγχος ($trackedDaysBadge/21μ)",
                                    color = AccentBlue,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        Surface(
                            modifier = Modifier
                                .weight(0.9f)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { showInfoDialog = true },
                            shape = RoundedCornerShape(14.dp),
                            color = GlassCard,
                            border = BorderStroke(1.dp, GlassBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = "Πληροφορίες",
                                    tint = AccentBlue,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Info & Οδηγός",
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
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
        }
    }

    if (showAddDialog) {
        AddStationDialog(
            existingStations = stations,
            fuelType = selectedFuel,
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
            fuelType = selectedFuel,
            onDismiss = { editingStation = null },
            onSave = { priceEur ->
                StationStore.saveManualQuote(
                    context = context,
                    stationId = quote.station.id,
                    priceEur = priceEur,
                    updatedAtEpochMs = System.currentTimeMillis(),
                    fuelType = selectedFuel
                )
                editingStation = null
                refreshStationsOnly(stations, fuel = selectedFuel)
            },
            onClear = {
                StationStore.clearManualQuote(context, quote.station.id, selectedFuel)
                editingStation = null
                refreshStationsOnly(stations, fuel = selectedFuel)
            }
        )
    }

    if (showInfoDialog) {
        AppInfoDialog(
            versionLabel = "v2.29.0",
            onDismiss = { showInfoDialog = false }
        )
    }

    if (showLiveTrackingDialog) {
        val effTank = if (fillSelection.mode == FillInputMode.EUROS) {
            val refP = forecast?.latestRetailAvgEur?.takeIf { it > 0.5 } ?: 1.85
            fillSelection.euros / refP
        } else {
            fillSelection.liters
        }
        LiveTrackingDialog(
            tankLiters = effTank,
            fuelType = selectedFuel,
            onDismiss = { showLiveTrackingDialog = false }
        )
    }

    if (showSettingsDialog) {
        SettingsDialog(
            selectedViewMode = currentViewMode,
            onSelectViewMode = onSelectViewMode,
            selectedThemeId = currentThemeId,
            onSelectTheme = onSelectTheme,
            selectedRefreshMode = currentRefreshMode,
            onSelectRefreshMode = onSelectRefreshMode,
            onExportBackup = {
                backupStatusMessage = null
                val tsName = java.time.LocalDate.now().toString()
                exportBackupLauncher.launch("fuelsense-backup-$tsName.json")
            },
            onImportBackup = {
                backupStatusMessage = null
                importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            },
            backupStatusMessage = backupStatusMessage,
            onDismiss = {
                backupStatusMessage = null
                showSettingsDialog = false
            }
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
private fun FuelTypeToggleBar(
    selectedFuel: FuelType,
    onSelect: (FuelType) -> Unit
) {
    val theme = LocalFuelSenseTheme.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(13.dp),
        color = GlassCard,
        border = BorderStroke(1.dp, GlassBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FuelType.entries.forEach { fuel ->
                val active = fuel == selectedFuel
                val accent = if (fuel == FuelType.DIESEL) theme.accentAmber else AccentBlue
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelect(fuel) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (active) accent.copy(alpha = 0.22f) else Color.Transparent,
                    border = if (active) BorderStroke(1.dp, accent.copy(alpha = 0.85f)) else null
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (fuel == FuelType.DIESEL) "Πετρέλαιο Κίνησης" else "Βενζίνη 95",
                            color = if (active) accent else TextSecondary,
                            fontSize = 12.5.sp,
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

@Composable
private fun FillAmountBar(
    selection: FillSelection,
    onSelect: (FillSelection) -> Unit
) {
    val theme = LocalFuelSenseTheme.current
    val literOptions = listOf(20.0, 30.0, 40.0, 50.0, 60.0, 70.0, 80.0)
    val euroOptions = listOf(20.0, 30.0, 40.0, 50.0, 60.0, 70.0, 80.0, 100.0, 120.0)
    val chipCorner = if (theme.isBentoLayout) 10.dp else 8.dp
    val isLitersMode = selection.mode == FillInputMode.LITERS
    val isEurosMode = selection.mode == FillInputMode.EUROS

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape((theme.cardCornerDp - 2).coerceAtLeast(12).dp),
        color = GlassCard,
        border = BorderStroke(1.dp, GlassBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            // Row 1: Tank volume in Liters (20-80L in 1 row)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = if (isLitersMode) "Ρεζερβουάρ (${selection.liters.toInt()}L)" else "Ρεζερβουάρ (λίτρα)",
                    color = if (isLitersMode) AccentBlue else TextSecondary,
                    fontSize = 11.sp,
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
                            color = if (active) AccentBlue.copy(alpha = 0.24f) else theme.innerSurface,
                            border = BorderStroke(1.dp, if (active) AccentBlue else theme.innerBorder),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(chipCorner))
                                .clickable {
                                    onSelect(selection.copy(mode = FillInputMode.LITERS, liters = liters))
                                }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(vertical = 4.5.dp)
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

            // Row 2: Fill budget in Euros (20-120€ in 1 row)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = if (isEurosMode) "ή Ποσό γεμίσματος (${selection.euros.toInt()}€)" else "ή Ποσό γεμίσματος (€)",
                    color = if (isEurosMode) AccentBlue else TextSecondary,
                    fontSize = 11.sp,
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
                            color = if (active) AccentBlue.copy(alpha = 0.24f) else theme.innerSurface,
                            border = BorderStroke(1.dp, if (active) AccentBlue else theme.innerBorder),
                            modifier = Modifier
                                .weight(if (isThreeDigit) 1.28f else 1f)
                                .clip(RoundedCornerShape(chipCorner))
                                .clickable {
                                    onSelect(selection.copy(mode = FillInputMode.EUROS, euros = euros))
                                }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(vertical = 4.5.dp)
                            ) {
                                Text(
                                    text = "${euros.toInt()}€",
                                    color = if (active) AccentBlue else TextSecondary,
                                    fontSize = if (isThreeDigit) 9.sp else 10.sp,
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
}

@Composable
private fun ForecastGlassCard(
    f: MarketForecastResult,
    isSimpleMode: Boolean = false,
    onOpenLiveTracking: () -> Unit = {}
) {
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
        border = BorderStroke(1.5.dp, badgeColor.copy(alpha = 0.82f))
    ) {
        Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(end = 8.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(badgeColor.copy(alpha = 0.24f))
                        .border(1.2.dp, badgeColor.copy(alpha = 0.88f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = f.headline,
                        color = badgeColor,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp,
                        lineHeight = 17.sp,
                        letterSpacing = 0.3.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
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
                            fontSize = 10.5.sp,
                            lineHeight = 13.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = f.subline,
                    color = TextPrimary,
                    fontSize = 13.5.sp,
                    lineHeight = 17.5.sp,
                    fontWeight = FontWeight.Medium
                )
                if (!isSimpleMode && f.diagnostics.isNotEmpty()) {
                    Text(
                        text = f.diagnostics.joinToString(" · "),
                        color = if (f.confidenceLevel == ConfidenceLevel.LOW) AccentAmber else TextSecondary,
                        fontSize = 10.5.sp,
                        lineHeight = 14.sp
                    )
                }
            }

            if (f.horizons.isNotEmpty()) {
                HorizontalDivider(color = GlassBorder)
                if (theme.isBentoLayout) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        f.horizons.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                pair.forEach { h ->
                                    val dColor = when {
                                        h.deltaEurPerL <= -0.0005 -> AccentGreen
                                        h.deltaEurPerL >= 0.0005 -> AccentRed
                                        else -> TextSecondary
                                    }
                                    Surface(
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp),
                                        color = theme.innerSurface,
                                        border = BorderStroke(1.dp, theme.innerBorder)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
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
                                                    lineHeight = 13.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (!isSimpleMode) {
                                                    Text(
                                                        text = "${h.dirAccPct.toInt()}% bt",
                                                        color = TextSecondary.copy(alpha = 0.8f),
                                                        fontSize = 9.5.sp,
                                                        lineHeight = 12.sp
                                                    )
                                                }
                                            }
                                            Text(
                                                text = if (f.fillMode == FillInputMode.EUROS) {
                                                    String.format(Locale.US, "%+.2fL/%d€", h.deltaLitersForBudget, f.fillBudgetEur.toInt())
                                                } else {
                                                    String.format(Locale.US, "%+.2f€/%dL", h.deltaForTankEur, f.tankLiters.toInt())
                                                },
                                                color = dColor,
                                                fontSize = 13.5.sp,
                                                lineHeight = 14.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = String.format(Locale.US, "%+.2f%%", h.deltaPct),
                                                color = dColor.copy(alpha = 0.9f),
                                                fontSize = 10.5.sp,
                                                lineHeight = 13.sp,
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
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                                    lineHeight = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(if (isSimpleMode) 1.30f else 1.15f)
                                )
                                Text(
                                    text = String.format(Locale.US, "%+.2f%%", h.deltaPct),
                                    color = dColor,
                                    fontSize = 12.sp,
                                    lineHeight = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(if (isSimpleMode) 0.85f else 0.72f)
                                )
                                Text(
                                    text = if (f.fillMode == FillInputMode.EUROS) {
                                        String.format(Locale.US, "%+.2fL/%d€", h.deltaLitersForBudget, f.fillBudgetEur.toInt())
                                    } else {
                                        String.format(Locale.US, "%+.2f€/%dL", h.deltaForTankEur, f.tankLiters.toInt())
                                    },
                                    color = dColor,
                                    fontSize = 12.sp,
                                    lineHeight = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(if (isSimpleMode) 1.15f else 1.05f)
                                )
                                if (!isSimpleMode) {
                                    Text(
                                        text = "${h.dirAccPct.toInt()}% bt",
                                        color = TextSecondary,
                                        fontSize = 10.5.sp,
                                        lineHeight = 14.sp,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.width(46.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (!isSimpleMode && f.latestBrentUsd > 0) {
                HorizontalDivider(color = GlassBorder)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = String.format(
                            Locale.US,
                            "Brent: $%.2f · %s: $%.2f · EUR/USD: %.4f · Μ.Ο.: %.3f€ (Προ φόρων: %.3f€)",
                            f.latestBrentUsd, f.fuelType.benchmarkShortLabel, f.latestRbobUsd, f.latestEurUsd, f.latestRetailAvgEur, f.netPreTaxRetailEur
                        ),
                        color = TextSecondary,
                        fontSize = 10.5.sp,
                        lineHeight = 14.sp
                    )
                    val scorecardText = f.liveScorecard?.let { sc ->
                        if (sc.evaluatedCount > 0) {
                            String.format(
                                Locale.US,
                                "Live έλεγχος (%d/%dμ · %d προβλ.): %.0f%% φορά · MAE ±%.3f€/L ›",
                                sc.trackedDays, sc.targetWindowDays, sc.evaluatedCount, sc.hitRatePct, sc.realizedMaeEurL
                            )
                        } else {
                            "Live έλεγχος (${sc.trackedDays}/${sc.targetWindowDays}μ): καταγραφή σε εξέλιξη ›"
                        }
                    } ?: "Live έλεγχος: καταγραφή σε εξέλιξη (πρώτη μέτρηση σε 1–3 μέρες) ›"

                    Text(
                        text = "$scorecardText · Μοντέλο ${f.modelVersionLabel} (${f.refDate})",
                        color = AccentBlue.copy(alpha = 0.90f),
                        fontSize = 10.sp,
                        lineHeight = 13.5.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onOpenLiveTracking() }
                            .padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}

private fun formatStationAddress(raw: String): String {
    val cleaned = raw.trim()
        .replace(Regex("""([Α-Ωα-ω])\?"""), "$1'")
        .replace(Regex("""\s+"""), " ")
    if (cleaned.isBlank()) return ""
    val letters = cleaned.filter { it.isLetter() }
    val isMostlyUpper = letters.isNotEmpty() && letters.count { it.isUpperCase() } >= (letters.length * 0.75)
    if (!isMostlyUpper) return cleaned
    val grLocale = Locale("el", "GR")
    return cleaned.split(" ").joinToString(" ") { word ->
        val cleanLetters = word.filter { it.isLetter() }
        when {
            cleanLetters.length <= 1 -> word.uppercase(grLocale)
            word.endsWith(".") && cleanLetters.length <= 3 -> word.replaceFirstChar { it.titlecase(grLocale) }
            else -> word.lowercase(grLocale).replaceFirstChar { it.titlecase(grLocale) }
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
    onEditManual: () -> Unit,
    onDelete: () -> Unit
) {
    val isCheapest = quote.priceEur != null && cheapestPrice != null && quote.priceEur == cheapestPrice
    val borderCol = if (isCheapest) AccentGreen.copy(alpha = 0.6f) else GlassBorder

    val stationCorner = (LocalFuelSenseTheme.current.cardCornerDp - 2).coerceAtLeast(12).dp
    val brandTitle = quote.station.brand.ifBlank { quote.station.label }
    val formattedAddress = remember(quote.station.address) {
        formatStationAddress(quote.station.address)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(stationCorner)),
        shape = RoundedCornerShape(stationCorner),
        color = GlassCard,
        border = BorderStroke(1.dp, borderCol)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                        badgeSize = 40.dp
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = brandTitle,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (formattedAddress.isNotBlank()) {
                            Text(
                                text = formattedAddress,
                                color = TextSecondary,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                        }
                        quote.fuelName?.takeIf { it.isNotBlank() }?.let { productName ->
                            Text(
                                text = productName,
                                color = TextSecondary.copy(alpha = 0.78f),
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = quote.priceEur?.let { String.format(Locale.US, "%.3f €", it) } ?: "—",
                        color = if (isCheapest) AccentGreen else TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        maxLines = 1,
                        softWrap = false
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
                        hasLoss -> "${liters.toInt()}L = ${String.format(Locale.US, "%.2f€", tankCost)} (+${String.format(Locale.US, "%.2f€", diffFromCheapest)} ακριβότερο)"
                        else -> "${liters.toInt()}L = ${String.format(Locale.US, "%.2f€", tankCost)}"
                    }
                }

                val diffLineColor = when {
                    isCheapest -> AccentGreen
                    hasLoss -> AccentRed
                    else -> TextSecondary
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f).padding(end = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = diffText,
                            color = diffLineColor,
                            fontSize = 12.sp,
                            fontWeight = if (isCheapest || hasLoss) FontWeight.SemiBold else FontWeight.Normal
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (quote.winningSource == PriceSource.MANUAL) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(AccentAmber.copy(alpha = 0.16f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = "Χειροκίνητη",
                                        color = AccentAmber,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Text(
                                text = "Ενημέρωση: ${quote.uploadedAtDisplay}",
                                color = TextSecondary.copy(alpha = 0.85f),
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val jumpVal = recentPriceJumpEur
                            if (jumpVal != null && abs(jumpVal) >= 0.002) {
                                val isDrop = jumpVal < 0.0
                                val jColor = if (isDrop) AccentGreen else AccentRed
                                val arrow = if (isDrop) "↓" else "↑"
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(jColor.copy(alpha = 0.14f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = String.format(Locale.US, "%s %+.3f€", arrow, jumpVal),
                                        color = jColor,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onEditManual, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Χειροκίνητη τιμή",
                                tint = if (quote.hasManualOverride) AccentAmber else TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Διαγραφή",
                                tint = TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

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
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = quote.error ?: "Ενημέρωση: ${quote.uploadedAtDisplay}",
                        color = if (quote.error != null) AccentRed else TextSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onEditManual, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Χειροκίνητη τιμή",
                                tint = if (quote.hasManualOverride) AccentAmber else TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Διαγραφή",
                                tint = TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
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
    fuelType: FuelType = FuelType.UNLEADED_95,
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
        title = { Text("Χειροκίνητη Τιμή (${fuelType.shortLabel})", color = TextPrimary, fontWeight = FontWeight.Bold) },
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
    fuelType: FuelType = FuelType.UNLEADED_95,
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
                val res = DualPriceRepository.searchNearbyMerged(lat, lon, fuelType)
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
                        Icon(AppIcons.MyLocation, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(16.dp))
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


private data class QuadData<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)

@Composable
private fun PullToRefreshContainerBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val density = LocalDensity.current
    val triggerPx = with(density) { 74.dp.toPx() }
    val maxPullPx = with(density) { 112.dp.toPx() }
    var pullOffsetPx by remember { mutableStateOf(0f) }

    val latestRefreshing by rememberUpdatedState(isRefreshing)
    val latestOnRefresh by rememberUpdatedState(onRefresh)

    val nestedConnection = remember(triggerPx, maxPullPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.Drag && pullOffsetPx > 0f && available.y < 0f) {
                    val consumedY = available.y.coerceAtLeast(-pullOffsetPx)
                    pullOffsetPx = (pullOffsetPx + consumedY).coerceAtLeast(0f)
                    return Offset(0f, consumedY)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source == NestedScrollSource.Drag && !latestRefreshing && available.y > 0f) {
                    val damped = available.y * 0.45f
                    pullOffsetPx = (pullOffsetPx + damped).coerceAtMost(maxPullPx)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pullOffsetPx >= triggerPx && !latestRefreshing) {
                    latestOnRefresh()
                }
                pullOffsetPx = 0f
                return Velocity.Zero
            }
        }
    }

    LaunchedEffect(isRefreshing) {
        if (!isRefreshing) {
            pullOffsetPx = 0f
        }
    }

    Box(
        modifier = modifier.nestedScroll(nestedConnection)
    ) {
        content()
        if (pullOffsetPx > 6f || isRefreshing) {
            val progress = (pullOffsetPx / triggerPx).coerceIn(0f, 1f)
            val topPadDp = with(density) {
                if (isRefreshing) 8.dp else (pullOffsetPx * 0.45f).toDp().coerceAtLeast(4.dp)
            }
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topPadDp),
                shape = RoundedCornerShape(20.dp),
                color = GlassCard,
                border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.55f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = AccentBlue
                        )
                        Text(
                            text = "Ανανέωση...",
                            color = TextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    } else {
                        CircularProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = AccentBlue
                        )
                        Text(
                            text = if (progress >= 1f) "Άφησε για ανανέωση" else "Τράβηξε για ανανέωση",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
