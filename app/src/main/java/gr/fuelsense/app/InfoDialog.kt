package gr.fuelsense.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private enum class InfoTab {
    HOW_IT_WORKS,
    GLOSSARY
}

private enum class InfoAccent {
    BLUE, CYAN, GREEN, AMBER, PURPLE
}

private fun FuelSenseThemePalette.colorFor(role: InfoAccent): Color = when (role) {
    InfoAccent.BLUE -> accentPrimary
    InfoAccent.CYAN -> accentCyan
    InfoAccent.GREEN -> accentGreen
    InfoAccent.AMBER -> accentAmber
    InfoAccent.PURPLE -> accentPurple
}

private data class GuideStep(
    val number: String,
    val title: String,
    val body: String,
    val accent: InfoAccent
)

private data class GlossaryItem(
    val term: String,
    val shortTitle: String,
    val explanation: String,
    val accent: InfoAccent
)

private val GUIDE_STEPS = listOf(
    GuideStep(
        number = "1",
        title = "Τι κάνει το FuelSense GR",
        body = "Παρακολουθεί τις ζωντανές τιμές Απλής Αμόλυβδης 95 στα πρατήρια που σε ενδιαφέρουν και ταυτόχρονα υπολογίζει αν η ελληνική αγορά ετοιμάζεται να ανέβει, να πέσει ή να μείνει σταθερή τις επόμενες ημέρες. Έτσι αποφασίζεις αν συμφέρει να γεμίσεις σήμερα ή να περιμένεις 2–3 μέρες.",
        accent = InfoAccent.BLUE
    ),
    GuideStep(
        number = "2",
        title = "Από πού παίρνει δεδομένα",
        body = "• Διεθνείς αγορές (Yahoo Finance): Καθημερινές τιμές για RBOB (διεθνής χονδρική βενζίνη), Brent (αργό πετρέλαιο) και ισοτιμία EUR/USD.\n" +
            "• Ελληνικός Μ.Ο. (iMEdD / Υπ. Ανάπτυξης): Ο επίσημος πανελλαδικός μέσος όρος Αμόλυβδης 95. Επειδή δημοσιεύεται απολογιστικά, έχει συνήθως καθυστέρηση 1–2 ημερών — γι\' αυτό το γράφημα δείχνει «ΤΕΛ. Μ.Ο.» με την ακριβή ημερομηνία αντί για «ΣΗΜΕΡΑ».\n" +
            "• Τα δικά σου πρατήρια (deixto.gr & fuelmap.gr): Κάθε πρατήριο ελέγχεται παράλληλα και από τις 2 πηγές και εμφανίζεται αυτόματα η πιο πρόσφατη τιμή.",
        accent = InfoAccent.CYAN
    ),
    GuideStep(
        number = "3",
        title = "Πώς βγάζει την πρόβλεψη & το σήμα",
        body = "Οι κινήσεις των διεθνών αγορών περνούν στην ελληνική αντλία με καθυστέρηση λίγων ημερών. Ο αλγόριθμος αφαιρεί τους σταθερούς φόρους (ΕΦΚ + ΦΠΑ 24%), μετράει το «κενό» ανάμεσα στο διεθνές κόστος σε ευρώ και την ελληνική τιμή και λαμβάνει υπόψη ότι οι τιμές συνήθως ανεβαίνουν πιο γρήγορα απ\' ό,τι πέφτουν.\n\n" +
            "Το σήμα «ΒΑΛΕ ΣΗΜΕΡΑ» ή «ΠΕΡΙΜΕΝΕ» εμφανίζεται μόνο όταν η αναμενόμενη μεταβολή ξεπερνά το τυπικό σφάλμα (MAE) και δίνει ουσιαστικό κέρδος στο ρεζερβουάρ που επέλεξες (20L–50L). Αλλιώς δείχνει «ΣΤΑΘΕΡΕΣ ΤΙΜΕΣ».",
        accent = InfoAccent.GREEN
    ),
    GuideStep(
        number = "4",
        title = "Εκπαίδευση απευθείας στο κινητό σου",
        body = "Κάθε 7 ημέρες (ή στην ανανέωση όταν υπάρχουν νεότερα στοιχεία) η εφαρμογή εκπαιδεύει μόνη της το μοντέλο v6 πάνω στα τελευταία 2 χρόνια δεδομένων, απευθείας στο κινητό σε 1–3 δευτερόλεπτα. Έτσι προσαρμόζεται στην εποχικότητα και στις τρέχουσες συνθήκες αγοράς, χωρίς να στέλνει κανένα προσωπικό δεδομένο σε τρίτους.",
        accent = InfoAccent.PURPLE
    ),
    GuideStep(
        number = "5",
        title = "Τι ΔΕΝ μπορεί να προβλέψει",
        body = "Η πρόβλεψη αφορά τον πανελλαδικό μέσο όρο και βασίζεται σε ιστορικές σχέσεις τιμών. Κανένα στατιστικό μοντέλο δεν μπορεί να προβλέψει αιφνίδια γεωπολιτικά γεγονότα, αλλαγές φόρων/επιδοτήσεων ή μια ξαφνική τοπική προσφορά ενός μεμονωμένου πρατηρίου.",
        accent = InfoAccent.AMBER
    )
)

private val GLOSSARY_ITEMS = listOf(
    GlossaryItem(
        term = "RBOB",
        shortTitle = "Διεθνής χονδρική τιμή βενζίνης",
        explanation = "Συμβόλαιο χρηματιστηριακής βενζίνης (Reformulated Blendstock for Oxygenate Blending). Είναι ο πιο ακριβής δείκτης για το πού θα κινηθεί η αμόλυβδη 95, γιατί περιλαμβάνει και το κόστος διύλισης. Στην εφαρμογή μετατρέπεται σε €/L (προ φόρων) βάσει της ισοτιμίας EUR/USD.",
        accent = InfoAccent.CYAN
    ),
    GlossaryItem(
        term = "Brent ($/bbl)",
        shortTitle = "Διεθνής τιμή αργού πετρελαίου",
        explanation = "Η τιμή αναφοράς του αργού πετρελαίου για την Ευρώπη, σε δολάρια ανά βαρέλι (1 βαρέλι ≈ 159 λίτρα). Αποτελεί τη βασική πρώτη ύλη, αλλά μπορεί να διαφέρει βραχυπρόθεσμα από τη βενζίνη λόγω του περιθωρίου διύλισης.",
        accent = InfoAccent.AMBER
    ),
    GlossaryItem(
        term = "EUR/USD",
        shortTitle = "Ισοτιμία Ευρώ / Δολαρίου",
        explanation = "Τα καύσιμα αγοράζονται διεθνώς σε δολάρια και πωλούνται στην Ελλάδα σε ευρώ. Όταν το ευρώ πέφτει έναντι του δολαρίου, το κόστος σε ευρώ ανεβαίνει ακόμα κι αν το πετρέλαιο μείνει αμετάβλητο.",
        accent = InfoAccent.BLUE
    ),
    GlossaryItem(
        term = "MAE (±€/L)",
        shortTitle = "Μέσο Απόλυτο Σφάλμα (Mean Absolute Error)",
        explanation = "Δείχνει πόσο «έξω» πέφτει κατά μέσο όρο η πρόβλεψη σε ευρώ ανά λίτρο. Π.χ. MAE ±0,004 €/L σημαίνει τυπική απόκλιση περίπου ±0,12€ σε ένα γέμισμα 30L. Η πορτοκαλί σκίαση στο γράφημα («Ζώνη ±MAE») δείχνει αυτό το εύρος αβεβαιότητας.",
        accent = InfoAccent.AMBER
    ),
    GlossaryItem(
        term = "bt (π.χ. 94% bt)",
        shortTitle = "Backtest (Ιστορικός έλεγχος κατεύθυνσης)",
        explanation = "Το ποσοστό των φορών που το μοντέλο πέτυχε σωστά την κατεύθυνση της τιμής (άνοδος ή πτώση) σε ιστορικά δεδομένα που δεν είχε ξαναδεί κατά την εκπαίδευση.",
        accent = InfoAccent.GREEN
    ),
    GlossaryItem(
        term = "Μ.Ο. / ΤΕΛ. Μ.Ο.",
        shortTitle = "Πανελλαδικός Μέσος Όρος Αμόλυβδης 95",
        explanation = "Η μέση τιμή πώλησης σε όλη την Ελλάδα. Όταν εμφανίζεται «ΤΕΛ. Μ.Ο.» με ένδειξη π.χ. (-2μ), σημαίνει ότι η τελευταία επίσημη δημοσίευση έχει καθυστέρηση 2 ημερών.",
        accent = InfoAccent.BLUE
    ),
    GlossaryItem(
        term = "Προ φόρων (ΕΦΚ & ΦΠΑ)",
        shortTitle = "Καθαρή τιμή καυσίμου χωρίς φόρους",
        explanation = "Η τιμή της αντλίας αφού αφαιρεθεί ο ΦΠΑ (24%) και ο Ειδικός Φόρος Κατανάλωσης (0,700 €/L). Αυτό είναι το τμήμα της τιμής που επηρεάζεται πραγματικά από τις διεθνείς αγορές.",
        accent = InfoAccent.PURPLE
    ),
    GlossaryItem(
        term = "Net-of-Tax ECM",
        shortTitle = "Μοντέλο Διόρθωσης Σφάλματος προ φόρων",
        explanation = "Error Correction Model: ο αλγόριθμος που μετράει την απόσταση ανάμεσα στο διεθνές κόστος (RBOB & Brent σε €/L) και την ελληνική καθαρή τιμή, ώστε να προβλέψει τη διόρθωση των επόμενων ημερών.",
        accent = InfoAccent.PURPLE
    ),
    GlossaryItem(
        term = "Rollover",
        shortTitle = "Αλλαγή μηνιαίου συμβολαίου futures",
        explanation = "Στο τέλος κάθε μήνα τα χρηματιστηριακά συμβόλαια πετρελαίου/βενζίνης αλλάζουν μήνα παράδοσης, δημιουργώντας μερικές φορές τεχνητό «άλμα» τιμής (ιδίως άνοιξη & φθινόπωρο). Η εφαρμογή το φιλτράρει αυτόματα ώστε να μη δίνει ψεύτικα σήματα.",
        accent = InfoAccent.CYAN
    ),
    GlossaryItem(
        term = "Βεβαιότητα",
        shortTitle = "ΥΨΗΛΗ / ΜΕΤΡΙΑ / ΧΑΜΗΛΗ (0–100%)",
        explanation = "Δείκτης εμπιστοσύνης της πρόβλεψης. Υπολογίζεται δυναμικά από το αν συμφωνούν οι ορίζοντες (+2μ και +3μ), την καθυστέρηση του Μ.Ο., την ένταση της μεταβολής και τη μεταβλητότητα της αγοράς.",
        accent = InfoAccent.GREEN
    ),
    GlossaryItem(
        term = "Live έλεγχος",
        shortTitle = "Αυτόματη αυτο-αξιολόγηση της εφαρμογής",
        explanation = "Η εφαρμογή αποθηκεύει τοπικά τις προβλέψεις που κάνει κάθε μέρα. Μόλις δημοσιευτούν οι πραγματικές τιμές 2–3 ημέρες αργότερα, τις συγκρίνει και σου δείχνει πόσο μέσα έπεσε στην πράξη.",
        accent = InfoAccent.BLUE
    ),
    GlossaryItem(
        term = "Μοντέλο v6 (κινητό) / v5",
        shortTitle = "Έκδοση αλγορίθμου πρόβλεψης",
        explanation = "Το «v6 (κινητό)» εκπαιδεύεται τοπικά στη συσκευή σου με τα τελευταία 2 έτη δεδομένων και δίνει άμεσες προβλέψεις έως +10 ημέρες. Το «v5» είναι το ενσωματωμένο εφεδρικό μοντέλο (έως +5 ημέρες) αν αποτύχει η λήψη ιστορικού.",
        accent = InfoAccent.PURPLE
    ),
    GlossaryItem(
        term = "deixto.gr / fuelmap.gr",
        shortTitle = "Πηγές ζωντανών τιμών πρατηρίων",
        explanation = "Οι δύο ανεξάρτητες πηγές από τις οποίες αντλούνται οι live τιμές για «Τα πρατήριά μου». Η εφαρμογή επιλέγει αυτόματα τη πιο πρόσφατη τιμή ή όποια περάσεις χειροκίνητα με το εικονίδιο του μολυβιού.",
        accent = InfoAccent.BLUE
    )
)

@Composable
fun AppInfoDialog(
    versionLabel: String,
    onDismiss: () -> Unit
) {
    val theme = LocalFuelSenseTheme.current
    var activeTab by remember { mutableStateOf(InfoTab.HOW_IT_WORKS) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.88f),
            shape = RoundedCornerShape(22.dp),
            color = theme.dialogBg,
            border = BorderStroke(1.dp, theme.cardBorder)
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
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(theme.accentPrimary.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = theme.accentPrimary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Οδηγός & Συντομογραφίες",
                                color = theme.textPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "FuelSense GR $versionLabel · Πλήρης ανάλυση",
                                color = theme.textSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }

                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Κλείσιμο",
                            tint = theme.textSecondary
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Segmented tab selector
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(theme.cardBg)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    InfoTabButton(
                        label = "Πώς δουλεύει",
                        selected = activeTab == InfoTab.HOW_IT_WORKS,
                        modifier = Modifier.weight(1f),
                        onClick = { activeTab = InfoTab.HOW_IT_WORKS }
                    )
                    InfoTabButton(
                        label = "Συντομογραφίες (${GLOSSARY_ITEMS.size})",
                        selected = activeTab == InfoTab.GLOSSARY,
                        modifier = Modifier.weight(1f),
                        onClick = { activeTab = InfoTab.GLOSSARY }
                    )
                }

                Spacer(Modifier.height(12.dp))

                // Scrollable content
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (activeTab == InfoTab.HOW_IT_WORKS) {
                        items(GUIDE_STEPS) { step ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = theme.cardBg,
                                border = BorderStroke(1.dp, theme.cardBorder)
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(theme.colorFor(step.accent).copy(alpha = 0.18f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = step.number,
                                                color = theme.colorFor(step.accent),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Text(
                                            text = step.title,
                                            color = theme.textPrimary,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = step.body,
                                        color = theme.textSecondary,
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp
                                    )
                                }
                            }
                        }
                    } else {
                        items(GLOSSARY_ITEMS) { item ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = theme.cardBg,
                                border = BorderStroke(1.dp, theme.cardBorder)
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(theme.colorFor(item.accent).copy(alpha = 0.16f))
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = item.term,
                                                color = theme.colorFor(item.accent),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Text(
                                            text = item.shortTitle,
                                            color = theme.textPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Text(
                                        text = item.explanation,
                                        color = theme.textSecondary,
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.5.sp
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = theme.cardBorder)
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Μηδενική συλλογή προσωπικών δεδομένων",
                        color = theme.textSecondary.copy(alpha = 0.88f),
                        fontSize = 10.sp,
                        lineHeight = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = onDismiss,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = theme.accentPrimary,
                            contentColor = theme.onAccent
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "Κλείσιμο",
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
private fun InfoTabButton(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val theme = LocalFuelSenseTheme.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) theme.accentPrimary.copy(alpha = 0.20f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) theme.accentPrimary else theme.textSecondary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}
