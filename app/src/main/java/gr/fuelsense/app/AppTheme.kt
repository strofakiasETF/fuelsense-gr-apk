package gr.fuelsense.app

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

enum class AppViewMode(
    val storageKey: String,
    val shortTitle: String,
    val description: String
) {
    SIMPLE(
        storageKey = "simple",
        shortTitle = "Απλή",
        description = "Μόνο τα βασικά: συμβουλή, πρόβλεψη ημερών, ρεζερβουάρ & πρατήρια"
    ),
    FULL(
        storageKey = "full",
        shortTitle = "Πλήρης",
        description = "Όλα τα γραφήματα, διεθνείς τιμές, δείκτες & αναλυτικά στοιχεία"
    );

    companion object {
        fun fromKey(raw: String?): AppViewMode {
            return entries.firstOrNull { it.storageKey == raw } ?: SIMPLE
        }
    }
}

enum class ForegroundRefreshMode(
    val storageKey: String,
    val label: String,
    val minutes: Int
) {
    MANUAL("manual", "Χειροκίνητα", 0),
    MIN_30("30m", "30λ", 30),
    MIN_60("60m", "60λ", 60),
    MIN_180("180m", "3ώ", 180);

    companion object {
        fun fromKey(raw: String?): ForegroundRefreshMode {
            return entries.firstOrNull { it.storageKey == raw } ?: MIN_60
        }
    }
}

enum class FuelSenseThemeId(
    val storageKey: String,
    val displayName: String,
    val subtitle: String,
    val tag: String
) {
    LIQUID_GLASS_MIDNIGHT(
        storageKey = "liquid_glass_midnight",
        displayName = "Liquid Glass Midnight",
        subtitle = "Βαθύ νυχτερινό γυαλί με παγωμένες κυανές αντανακλάσεις",
        tag = "DEFAULT"
    ),
    PORCELAIN_FROST_DAY(
        storageKey = "porcelain_frost_day",
        displayName = "Porcelain Frost (Day)",
        subtitle = "Φωτεινή πορσελάνη ημέρας με καθαρό παγωμένο γυαλί",
        tag = "DAY"
    ),
    TITANIUM_PRO_EXECUTIVE(
        storageKey = "titanium_pro_executive",
        displayName = "Titanium Pro Executive",
        subtitle = "Σκούρο βουρτσισμένο τιτάνιο με σαμπανιζέ μεταλλικές λεπτομέρειες",
        tag = "PRO"
    ),
    SPATIAL_AURORA_GLASS(
        storageKey = "spatial_aurora_glass",
        displayName = "Spatial Aurora Glass",
        subtitle = "Χωρικό γυαλί με απαλές διαβαθμίσεις βόρειου σέλαος",
        tag = "SPATIAL"
    ),
    ADAPTIVE_BENTO_GRID(
        storageKey = "adaptive_bento_grid",
        displayName = "Adaptive Bento Grid",
        subtitle = "Μοντέρνα δομημένη διάταξη πλέγματος 2×2 για γρήγορη ανάγνωση",
        tag = "BENTO"
    );

    companion object {
        fun fromKey(raw: String?): FuelSenseThemeId {
            return entries.firstOrNull { it.storageKey == raw } ?: LIQUID_GLASS_MIDNIGHT
        }
    }
}

data class FuelSenseThemePalette(
    val id: FuelSenseThemeId,
    val isLight: Boolean,
    val isBentoLayout: Boolean,
    val bgTop: Color,
    val bgMid: Color,
    val bgBottom: Color,
    val orbPrimary: Color,
    val orbSecondary: Color,
    val orbTertiary: Color,
    val cardBg: Color,
    val cardBorder: Color,
    val innerSurface: Color,
    val innerBorder: Color,
    val dialogBg: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accentPrimary: Color,
    val accentCyan: Color,
    val accentGreen: Color,
    val accentAmber: Color,
    val accentRed: Color,
    val accentPurple: Color,
    val onAccent: Color,
    val chartGridLine: Color,
    val chartCrosshair: Color,
    val chartDotCore: Color,
    val cardCornerDp: Int
)

object FuelSenseThemes {
    fun paletteFor(id: FuelSenseThemeId): FuelSenseThemePalette = when (id) {
        FuelSenseThemeId.LIQUID_GLASS_MIDNIGHT -> FuelSenseThemePalette(
            id = id,
            isLight = false,
            isBentoLayout = false,
            bgTop = Color(0xFF080E1E),
            bgMid = Color(0xFF0E172C),
            bgBottom = Color(0xFF131E36),
            orbPrimary = Color(0x2A38BDF8),
            orbSecondary = Color(0x206366F1),
            orbTertiary = Color(0x160EA5E9),
            cardBg = Color(0xC4182238),
            cardBorder = Color(0x36FFFFFF),
            innerSurface = Color(0x5A0A1020),
            innerBorder = Color(0x24FFFFFF),
            dialogBg = Color(0xFF11182B),
            textPrimary = Color(0xFFF8FAFC),
            textSecondary = Color(0xFF94A3B8),
            accentPrimary = Color(0xFF60A5FA),
            accentCyan = Color(0xFF38BDF8),
            accentGreen = Color(0xFF34D399),
            accentAmber = Color(0xFFF59E0B),
            accentRed = Color(0xFFF87171),
            accentPurple = Color(0xFFA78BFA),
            onAccent = Color(0xFF08101E),
            chartGridLine = Color(0x22FFFFFF),
            chartCrosshair = Color(0x88FFFFFF),
            chartDotCore = Color(0xFFFFFFFF),
            cardCornerDp = 20
        )

        FuelSenseThemeId.PORCELAIN_FROST_DAY -> FuelSenseThemePalette(
            id = id,
            isLight = true,
            isBentoLayout = false,
            bgTop = Color(0xFFEEF4FC),
            bgMid = Color(0xFFE4ECF8),
            bgBottom = Color(0xFFDCE6F4),
            orbPrimary = Color(0x3A93C5FD),
            orbSecondary = Color(0x2CC4B5FD),
            orbTertiary = Color(0x2867E8F9),
            cardBg = Color(0xEBFFFFFF),
            cardBorder = Color(0x260F172A),
            innerSurface = Color(0xDCEAF1FB),
            innerBorder = Color(0x1E0F172A),
            dialogBg = Color(0xFFF6F9FE),
            textPrimary = Color(0xFF0F172A),
            textSecondary = Color(0xFF475569),
            accentPrimary = Color(0xFF0369A1),
            accentCyan = Color(0xFF0E7490),
            accentGreen = Color(0xFF047857),
            accentAmber = Color(0xFFB45309),
            accentRed = Color(0xFFDC2626),
            accentPurple = Color(0xFF6D28D9),
            onAccent = Color(0xFFFFFFFF),
            chartGridLine = Color(0x1E0F172A),
            chartCrosshair = Color(0x700F172A),
            chartDotCore = Color(0xFFFFFFFF),
            cardCornerDp = 22
        )

        FuelSenseThemeId.TITANIUM_PRO_EXECUTIVE -> FuelSenseThemePalette(
            id = id,
            isLight = false,
            isBentoLayout = false,
            bgTop = Color(0xFF0D0E11),
            bgMid = Color(0xFF15171C),
            bgBottom = Color(0xFF1C1E24),
            orbPrimary = Color(0x22E2BE7F),
            orbSecondary = Color(0x1694A3B8),
            orbTertiary = Color(0x14D4A373),
            cardBg = Color(0xDC22252C),
            cardBorder = Color(0x38E5D3B3),
            innerSurface = Color(0x99121418),
            innerBorder = Color(0x26E5D3B3),
            dialogBg = Color(0xFF16181E),
            textPrimary = Color(0xFFF5F3EE),
            textSecondary = Color(0xFFA8A49D),
            accentPrimary = Color(0xFFE2BE7F),
            accentCyan = Color(0xFF7DD3FC),
            accentGreen = Color(0xFF4ADE80),
            accentAmber = Color(0xFFFBBF24),
            accentRed = Color(0xFFFB7185),
            accentPurple = Color(0xFFC4B5FD),
            onAccent = Color(0xFF14120D),
            chartGridLine = Color(0x20E5D3B3),
            chartCrosshair = Color(0x88F5F3EE),
            chartDotCore = Color(0xFFFFFFFF),
            cardCornerDp = 14
        )

        FuelSenseThemeId.SPATIAL_AURORA_GLASS -> FuelSenseThemePalette(
            id = id,
            isLight = false,
            isBentoLayout = false,
            bgTop = Color(0xFF070918),
            bgMid = Color(0xFF0E112B),
            bgBottom = Color(0xFF091826),
            orbPrimary = Color(0x3810B981),
            orbSecondary = Color(0x388B5CF6),
            orbTertiary = Color(0x2C06B6D4),
            cardBg = Color(0xBA171E36),
            cardBorder = Color(0x42A5F3FC),
            innerSurface = Color(0x70080C1E),
            innerBorder = Color(0x2AA5F3FC),
            dialogBg = Color(0xFF0F142B),
            textPrimary = Color(0xFFF8FAFC),
            textSecondary = Color(0xFFA5B4FC),
            accentPrimary = Color(0xFF38BDF8),
            accentCyan = Color(0xFF2DD4BF),
            accentGreen = Color(0xFF34D399),
            accentAmber = Color(0xFFFBBF24),
            accentRed = Color(0xFFFB7185),
            accentPurple = Color(0xFFC084FC),
            onAccent = Color(0xFF07101E),
            chartGridLine = Color(0x24A5F3FC),
            chartCrosshair = Color(0x99E0F2FE),
            chartDotCore = Color(0xFFFFFFFF),
            cardCornerDp = 24
        )

        FuelSenseThemeId.ADAPTIVE_BENTO_GRID -> FuelSenseThemePalette(
            id = id,
            isLight = false,
            isBentoLayout = true,
            bgTop = Color(0xFF090B10),
            bgMid = Color(0xFF0D1017),
            bgBottom = Color(0xFF121620),
            orbPrimary = Color(0x1E3B82F6),
            orbSecondary = Color(0x168B5CF6),
            orbTertiary = Color(0x1410B981),
            cardBg = Color(0xE4161B26),
            cardBorder = Color(0x2EFFFFFF),
            innerSurface = Color(0xCC0D111A),
            innerBorder = Color(0x22FFFFFF),
            dialogBg = Color(0xFF10141E),
            textPrimary = Color(0xFFF8FAFC),
            textSecondary = Color(0xFF94A3B8),
            accentPrimary = Color(0xFF60A5FA),
            accentCyan = Color(0xFF22D3EE),
            accentGreen = Color(0xFF34D399),
            accentAmber = Color(0xFFF59E0B),
            accentRed = Color(0xFFFB7185),
            accentPurple = Color(0xFFA78BFA),
            onAccent = Color(0xFF08101E),
            chartGridLine = Color(0x1EFFFFFF),
            chartCrosshair = Color(0x88FFFFFF),
            chartDotCore = Color(0xFFFFFFFF),
            cardCornerDp = 18
        )
    }
}

val LocalFuelSenseTheme = staticCompositionLocalOf {
    FuelSenseThemes.paletteFor(FuelSenseThemeId.LIQUID_GLASS_MIDNIGHT)
}

object ThemeStore {
    private const val PREFS = "fuelsense_prefs_v1"
    private const val KEY_THEME_ID = "selected_theme_id"
    private const val KEY_VIEW_MODE = "selected_view_mode"

    fun loadThemeId(context: Context): FuelSenseThemeId {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return FuelSenseThemeId.fromKey(prefs.getString(KEY_THEME_ID, null))
    }

    fun saveThemeId(context: Context, id: FuelSenseThemeId) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_THEME_ID, id.storageKey).apply()
    }

    fun loadViewMode(context: Context): AppViewMode {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return AppViewMode.fromKey(prefs.getString(KEY_VIEW_MODE, null))
    }

    fun saveViewMode(context: Context, mode: AppViewMode) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_VIEW_MODE, mode.storageKey).apply()
    }

    private const val KEY_REFRESH_MODE = "foreground_refresh_mode"

    fun loadRefreshMode(context: Context): ForegroundRefreshMode {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return ForegroundRefreshMode.fromKey(prefs.getString(KEY_REFRESH_MODE, null))
    }

    fun saveRefreshMode(context: Context, mode: ForegroundRefreshMode) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_REFRESH_MODE, mode.storageKey).apply()
    }
}

/**
 * Lightweight static ambient liquid-glass backdrop (zero continuous animation, zero FPS impact).
 */
@Composable
fun FuelSenseAmbientBackground(
    theme: FuelSenseThemePalette,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(theme.bgTop, theme.bgMid, theme.bgBottom)
            )
        )
        val w = size.width
        val h = size.height
        val r1 = w * 0.72f
        val r2 = w * 0.68f
        val r3 = w * 0.62f

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(theme.orbPrimary, Color.Transparent),
                center = Offset(w * 0.88f, h * 0.09f),
                radius = r1
            ),
            radius = r1,
            center = Offset(w * 0.88f, h * 0.09f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(theme.orbSecondary, Color.Transparent),
                center = Offset(w * 0.12f, h * 0.42f),
                radius = r2
            ),
            radius = r2,
            center = Offset(w * 0.12f, h * 0.42f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(theme.orbTertiary, Color.Transparent),
                center = Offset(w * 0.65f, h * 0.84f),
                radius = r3
            ),
            radius = r3,
            center = Offset(w * 0.65f, h * 0.84f)
        )
    }
}

@Composable
fun SettingsDialog(
    selectedViewMode: AppViewMode,
    onSelectViewMode: (AppViewMode) -> Unit,
    selectedThemeId: FuelSenseThemeId,
    onSelectTheme: (FuelSenseThemeId) -> Unit,
    selectedRefreshMode: ForegroundRefreshMode,
    onSelectRefreshMode: (ForegroundRefreshMode) -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    backupStatusMessage: String?,
    onDismiss: () -> Unit
) {
    val activeTheme = LocalFuelSenseTheme.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.88f),
            shape = RoundedCornerShape(24.dp),
            color = activeTheme.dialogBg,
            border = BorderStroke(1.dp, activeTheme.cardBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(activeTheme.accentPrimary.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = null,
                                tint = activeTheme.accentPrimary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Ρυθμίσεις",
                                color = activeTheme.textPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Προβολή, ανανέωση, backup & θέμα",
                                color = activeTheme.textSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }

                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Κλείσιμο",
                            tint = activeTheme.textSecondary
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    // Section 1: View Mode (Simple vs Full)
                    item {
                        Text(
                            text = "ΤΡΟΠΟΣ ΠΡΟΒΟΛΗΣ",
                            color = activeTheme.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AppViewMode.entries.forEach { mode ->
                                val isSelected = mode == selectedViewMode
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { onSelectViewMode(mode) },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isSelected) {
                                        activeTheme.accentPrimary.copy(alpha = 0.15f)
                                    } else {
                                        activeTheme.cardBg
                                    },
                                    border = BorderStroke(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) activeTheme.accentPrimary else activeTheme.cardBorder
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier.padding(11.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = mode.shortTitle,
                                                color = if (isSelected) activeTheme.accentPrimary else activeTheme.textPrimary,
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (isSelected) activeTheme.accentPrimary else Color.Transparent
                                                    )
                                                    .border(
                                                        width = 1.5.dp,
                                                        color = if (isSelected) activeTheme.accentPrimary else activeTheme.cardBorder,
                                                        shape = CircleShape
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (isSelected) {
                                                    Icon(
                                                        imageVector = Icons.Default.Check,
                                                        contentDescription = null,
                                                        tint = activeTheme.onAccent,
                                                        modifier = Modifier.size(12.dp)
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = mode.description,
                                            color = activeTheme.textSecondary,
                                            fontSize = 10.5.sp,
                                            lineHeight = 13.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "ΘΕΜΑ ΕΜΦΑΝΙΣΗΣ",
                            color = activeTheme.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                    }

                    // Section 2: 5 Themes with guaranteed non-truncating badges
                    items(FuelSenseThemeId.entries) { itemId ->
                        val preview = FuelSenseThemes.paletteFor(itemId)
                        val isSelected = itemId == selectedThemeId
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onSelectTheme(itemId) },
                            shape = RoundedCornerShape(16.dp),
                            color = if (isSelected) {
                                activeTheme.accentPrimary.copy(alpha = 0.14f)
                            } else {
                                activeTheme.cardBg
                            },
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) activeTheme.accentPrimary else activeTheme.cardBorder
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ThemeMiniPreviewSwatch(preview)

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = itemId.displayName,
                                        color = activeTheme.textPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(preview.accentPrimary.copy(alpha = 0.20f))
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = itemId.tag,
                                            color = if (activeTheme.isLight && !preview.isLight) {
                                                activeTheme.accentPrimary
                                            } else {
                                                preview.accentPrimary
                                            },
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    Text(
                                        text = itemId.subtitle,
                                        color = activeTheme.textSecondary,
                                        fontSize = 11.sp,
                                        lineHeight = 13.5.sp
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isSelected) activeTheme.accentPrimary else Color.Transparent
                                        )
                                        .border(
                                            width = 1.5.dp,
                                            color = if (isSelected) activeTheme.accentPrimary else activeTheme.cardBorder,
                                            shape = CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "Επιλεγμένο",
                                            tint = activeTheme.onAccent,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Section 3: Foreground-only refresh interval (ZERO background refresh)
                    item {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "ΑΝΑΝΕΩΣΗ ΣΤΟ ΑΝΟΙΓΜΑ (ΜΟΝΟ ΑΝΟΙΧΤΗ)",
                            color = activeTheme.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ForegroundRefreshMode.entries.forEach { mode ->
                                    val active = mode == selectedRefreshMode
                                    Surface(
                                        modifier = Modifier
                                            .weight(if (mode == ForegroundRefreshMode.MANUAL) 1.45f else 1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { onSelectRefreshMode(mode) },
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (active) activeTheme.accentPrimary.copy(alpha = 0.18f) else activeTheme.cardBg,
                                        border = BorderStroke(
                                            if (active) 1.5.dp else 1.dp,
                                            if (active) activeTheme.accentPrimary else activeTheme.cardBorder
                                        )
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)
                                        ) {
                                            Text(
                                                text = mode.label,
                                                color = if (active) activeTheme.accentPrimary else activeTheme.textSecondary,
                                                fontSize = 11.sp,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = "Καμία ανανέωση στο παρασκήνιο — ελέγχει μόνο όταν ανοίγεις την εφαρμογή ή τραβάς προς τα κάτω.",
                                color = activeTheme.textSecondary,
                                fontSize = 10.sp,
                                lineHeight = 13.sp
                            )
                        }
                    }

                    // Section 4: Local JSON Backup & Restore
                    item {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "BACKUP & ΕΠΑΝΑΦΟΡΑ (JSON)",
                            color = activeTheme.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onExportBackup() },
                                    shape = RoundedCornerShape(12.dp),
                                    color = activeTheme.accentPrimary.copy(alpha = 0.15f),
                                    border = BorderStroke(1.dp, activeTheme.accentPrimary.copy(alpha = 0.6f))
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp)
                                    ) {
                                        Text(
                                            text = "Εξαγωγή JSON",
                                            color = activeTheme.accentPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onImportBackup() },
                                    shape = RoundedCornerShape(12.dp),
                                    color = activeTheme.cardBg,
                                    border = BorderStroke(1.dp, activeTheme.cardBorder)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp)
                                    ) {
                                        Text(
                                            text = "Εισαγωγή JSON",
                                            color = activeTheme.textPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                            if (!backupStatusMessage.isNullOrBlank()) {
                                Text(
                                    text = backupStatusMessage,
                                    color = if (backupStatusMessage.startsWith("Αποτυχία") || backupStatusMessage.startsWith("Μη έγκυρο")) {
                                        activeTheme.accentRed
                                    } else {
                                        activeTheme.accentGreen
                                    },
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            } else {
                                Text(
                                    text = "Αποθηκεύει πρατήρια, χειροκίνητες τιμές, ρυθμίσεις και ιστορικό ελέγχου.",
                                    color = activeTheme.textSecondary,
                                    fontSize = 10.sp,
                                    lineHeight = 13.sp
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = activeTheme.cardBorder)
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Οι επιλογές αποθηκεύονται αυτόματα στη συσκευή σου",
                        color = activeTheme.textSecondary,
                        fontSize = 10.sp,
                        lineHeight = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = onDismiss,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = activeTheme.accentPrimary,
                            contentColor = activeTheme.onAccent
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "Έτοιμο",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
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
private fun ThemeMiniPreviewSwatch(preview: FuelSenseThemePalette) {
    Box(
        modifier = Modifier
            .size(width = 52.dp, height = 62.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.verticalGradient(
                    listOf(preview.bgTop, preview.bgMid, preview.bgBottom)
                )
            )
            .border(1.dp, preview.cardBorder, RoundedCornerShape(12.dp))
            .padding(5.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(16.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(preview.cardBg)
                    .border(0.6.dp, preview.cardBorder, RoundedCornerShape(5.dp))
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 18.dp, height = 5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(preview.accentPrimary)
                )
            }

            if (preview.isBentoLayout) {
                Row(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(preview.cardBg)
                            .border(0.5.dp, preview.accentGreen.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(preview.cardBg)
                            .border(0.5.dp, preview.accentCyan.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(preview.cardBg)
                            .border(0.5.dp, preview.accentAmber.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(preview.cardBg)
                            .border(0.5.dp, preview.accentPurple.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(preview.cardBg)
                        .border(0.6.dp, preview.cardBorder, RoundedCornerShape(6.dp))
                        .padding(4.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.75f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(preview.textPrimary.copy(alpha = 0.75f))
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(preview.accentCyan))
                            Box(Modifier.size(6.dp).clip(CircleShape).background(preview.accentGreen))
                            Box(Modifier.size(6.dp).clip(CircleShape).background(preview.accentAmber))
                        }
                    }
                }
            }
        }
    }
}
