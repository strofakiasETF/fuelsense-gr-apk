package gr.fuelsense.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
        body = "Παρακολουθεί τις ενημερωμένες τιμές Απλής Αμόλυβδης 95 και Πετρελαίου Κίνησης στα πρατήρια που επιλέγεις (έως 15 πρατήρια) και υπολογίζει ξεχωριστά για κάθε καύσιμο πώς αναμένεται να κινηθεί η ελληνική αγορά τις επόμενες +5 ημέρες από σήμερα. Λειτουργεί με τοπική cache για άμεσο άνοιγμα και μηδέν ανανεώσεις στο παρασκήνιο.",
        accent = InfoAccent.BLUE
    ),
    GuideStep(
        number = "2",
        title = "Απλή & Πλήρης προβολή, Ρυθμίσεις & Backup",
        body = "Από το γρανάζι πάνω δεξιά επιλέγεις:\n" +
            "• Απλή προβολή: Δείχνει καθαρά τη συμβουλή (ΒΑΛΕ ΣΗΜΕΡΑ / ΒΑΛΕ ΑΥΡΙΟ / ΒΑΛΕ ΣΕ X ΜΕΡΕΣ / ΒΑΛΕ ΟΠΟΤΕ ΘΕΣ), την πρόβλεψη ημερών, το ρεζερβουάρ (20L–80L) ή ποσό (20€–120€) και τα πρατήριά σου.\n" +
            "• Πλήρης προβολή: Προσθέτει τα 2 διαδραστικά γραφήματα, τον δείκτη βεβαιότητας, το backtest και τους διεθνείς δείκτες.\n" +
            "• Θέμα, συχνότητα ανανέωσης στο άνοιγμα (Χειροκίνητα / 30λ / 60λ / 3ώ) και Εξαγωγή/Εισαγωγή Backup σε JSON.",
        accent = InfoAccent.CYAN
    ),
    GuideStep(
        number = "3",
        title = "Πώς εκπαιδεύεται το μοντέλο στο κινητό σου",
        body = "Η εφαρμογή δεν «μαντεύει» το πετρέλαιο — μαθαίνει πόσο γρήγορα και σε τι ποσοστό περνούν οι ήδη γνωστές κινήσεις των διεθνών αγορών στην ελληνική αντλία. Κάθε 7 ημέρες εκπαιδεύεται τοπικά σε 2 χρόνια ιστορικών δεδομένων (σε 1–3 δευτερόλεπτα) με 6 βήματα:\n" +
            "1. Συλλογή 2ετίας: Ημερήσιος Μ.Ο. Ελλάδας (95 ή Diesel Κίνησης), αργό Brent, διεθνής χονδρική (RBOB για 95, ULSD/HO για Πετρέλαιο) και ισοτιμία EUR/USD.\n" +
            "2. Καθαρισμός: Αφαιρεί τεχνητά «σκαλοπάτια» αλλαγής συμβολαίων (rollovers) και υπολογίζει κυλιόμενο μέσο όρο 4 εργάσιμων ημερών σε €/L.\n" +
            "3. Αφαίρεση φόρων (Net-of-Tax): Αφαιρεί ΦΠΑ (24%) και τον αντίστοιχο ΕΦΚ (0,700 €/L για Βενζίνη 95, 0,410 €/L για Πετρέλαιο Κίνησης) ώστε να εκπαιδεύεται μόνο στο καθαρό κόστος καυσίμου.\n" +
            "4. 32 ενδείξεις ανά ημέρα: Ορμή λιανικής, ξεχωριστές άνοδοι vs πτώσεις σε Brent/RBOB (Rockets & Feathers), χάσμα ισορροπίας (ECM gap 180 ημερών), EUR/USD και περιθώριο διύλισης.\n" +
            "5. 5 μοντέλα (+1, +2, +3, +5, +7 ημέρες): Εκπαίδευση με Huber IRLS Ridge που μειώνει αυτόματα την επίδραση ακραίων ημερών (outliers).\n" +
            "6. Έλεγχος Walk-Forward: Δοκιμάζεται στις τελευταίες ~180 ημέρες πριν εγκριθεί και αποθηκευτεί τοπικά.",
        accent = InfoAccent.PURPLE
    ),
    GuideStep(
        number = "4",
        title = "Πώς μαθαίνει από τα λάθη του",
        body = "Το μοντέλο προσαρμόζεται συνεχώς με 3 ελεγχόμενους μηχανισμούς (χωρίς να αποσταθεροποιείται από 1–2 τυχαίες μέρες):\n" +
            "• Μεγαλύτερο βάρος στο πρόσφατο παρελθόν (Recency Weighting): Κατά την εκπαίδευση, οι τελευταίοι 2–3 μήνες έχουν πολλαπλάσιο βάρος από δεδομένα προηγούμενων ετών, ώστε να ακολουθεί γρήγορα αλλαγές στην αγορά.\n" +
            "• Αυτόματη διόρθωση συστηματικού λάθους (Bias Correction): Μόλις μαζευτούν τουλάχιστον 5 αξιολογημένες Live προβλέψεις σε έναν ορίζοντα, αν το μοντέλο «χάνει» συστηματικά προς μία πλευρά, διορθώνει αυτόματα ένα ασφαλές ποσοστό της απόκλισης (έως ±0,008 €/L).\n" +
            "• Προσαρμογή σήματος από το Live MAE: Όταν υπάρχουν αρκετές Live μετρήσεις, το κατώφλι απόφασης και η ζώνη αβεβαιότητας προσαρμόζονται στο πραγματικό σφάλμα που μετριέται τώρα.",
        accent = InfoAccent.GREEN
    ),
    GuideStep(
        number = "5",
        title = "Πώς βγαίνει η σημερινή πρόβλεψη & το σήμα",
        body = "Κάθε φορά που ανοίγεις την εφαρμογή, υπολογίζονται οι 32 σημερινές ενδείξεις (με προστασία από ακραία σοκ), προστίθεται ξανά ο ΦΠΑ 24% και τα βήματα ευθυγραμμίζονται στο ημερολογιακό ΣΗΜΕΡΑ (αν ο επίσημος Μ.Ο. έχει καθυστέρηση L ημερών, διαβάζει το βήμα h+L).\n\n" +
            "Η απόφαση αξιολογεί όλους τους ορίζοντες (+1, +2, +3 και +5 ημέρες): εμφανίζει «ΒΑΛΕ ΣΗΜΕΡΑ» μόνο σε ουσιαστική αναμενόμενη άνοδο, «ΒΑΛΕ ΑΥΡΙΟ / ΒΑΛΕ ΣΕ X ΜΕΡΕΣ» στην πιο πρακτική ημέρα ουσιαστικής πτώσης (χωρίς να σε καθυστερεί επιπλέον μέρες για αμελητέο όφελος) και «ΒΑΛΕ ΟΠΟΤΕ ΘΕΣ» σε σταθερές τιμές, μικρή τάση ή μικτά σήματα.",
        accent = InfoAccent.BLUE
    ),
    GuideStep(
        number = "6",
        title = "Πρατήρια, Έλεγχος Ακρίβειας & Όρια",
        body = "Μπορείς να αποθηκεύσεις έως 15 πρατήρια (περιοχή, οδό, GPS «Κοντά μου» ή χειροκίνητη τιμή με το μολύβι). Από το κουμπί «Live Έλεγχος» στο κάτω μέρος βλέπεις τόσο τις πραγματικές σου καταγραφές (21μ / 30μ / 90μ) όσο και τον αναδρομικό έλεγχο 30 ημερών (Backtest 30μ).\n\n" +
            "Όρια πρόβλεψης: Η πρόβλεψη αφορά τον πανελλαδικό μέσο όρο και δεν μπορεί να προβλέψει αιφνίδια γεωπολιτικά γεγονότα, αλλαγές φόρων ή μια ξαφνική τοπική προσφορά μεμονωμένου πρατηρίου.",
        accent = InfoAccent.AMBER
    )
)

private val GLOSSARY_ITEMS = listOf(
    GlossaryItem(
        term = "Απλή / Πλήρης",
        shortTitle = "Δύο λειτουργίες προβολής (Ρυθμίσεις ⚙)",
        explanation = "Η Απλή προβολή δείχνει τον ίδιο πίνακα πρόβλεψης και τη συμβουλή γεμίσματος χωρίς τα τεχνικά στοιχεία (Μ.Ο. Ελλάδας, φόρους, Brent/RBOB) και χωρίς τα γραφήματα. Η Πλήρης προβολή προσθέτει τα διαδραστικά γραφήματα και όλους τους τεχνικούς δείκτες.",
        accent = InfoAccent.BLUE
    ),
    GlossaryItem(
        term = "RBOB",
        shortTitle = "Διεθνής χονδρική τιμή βενζίνης",
        explanation = "Συμβόλαιο χρηματιστηριακής βενζίνης (Reformulated Blendstock for Oxygenate Blending). Είναι ο πιο ακριβής δείκτης για το πού θα κινηθεί η αμόλυβδη 95, γιατί περιλαμβάνει και το κόστος διύλισης. Στην Πλήρη προβολή μετατρέπεται σε €/L (προ φόρων) βάσει της ισοτιμίας EUR/USD.",
        accent = InfoAccent.CYAN
    ),
    GlossaryItem(
        term = "ULSD (HO)",
        shortTitle = "Διεθνής χονδρική τιμή πετρελαίου κίνησης",
        explanation = "Χρηματιστηριακό συμβόλαιο αποσταγμάτων (Ultra-Low Sulfur Diesel / Heating Oil, HO=F). Αποτελεί τον βασικό διεθνή δείκτη για το πετρέλαιο κίνησης, αντίστοιχα με το RBOB για τη βενζίνη, και μετατρέπεται σε €/L (προ φόρων) βάσει της ισοτιμίας EUR/USD.",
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
        explanation = "Δείχνει πόσο «έξω» πέφτει κατά μέσο όρο η πρόβλεψη σε ευρώ ανά λίτρο. Π.χ. MAE ±0,004 €/L σημαίνει τυπική απόκλιση περίπου ±0,12€ σε ένα γέμισμα 30L. Η διακριτική σκίαση στο γράφημα («Εύρος ±0.85 MAE») δείχνει το τυπικό εύρος αβεβαιότητας για τις επόμενες 5 ημέρες.",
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
        explanation = "Η μέση τιμή πώλησης σε όλη την Ελλάδα. Όταν εμφανίζεται «ΤΕΛ. Μ.Ο.» με ένδειξη π.χ. (-2μ), σημαίνει ότι η τελευταία διαθέσιμη επίσημη δημοσίευση έχει καθυστέρηση 2 ημερών.",
        accent = InfoAccent.BLUE
    ),
    GlossaryItem(
        term = "Προ φόρων (ΕΦΚ & ΦΠΑ)",
        shortTitle = "Καθαρή τιμή καυσίμου χωρίς φόρους",
        explanation = "Η τιμή της αντλίας αφού αφαιρεθεί ο ΦΠΑ (24%) και ο Ειδικός Φόρος Κατανάλωσης (0,700 €/L για Αμόλυβδη 95, 0,410 €/L για Πετρέλαιο Κίνησης). Αυτό είναι το τμήμα της τιμής που επηρεάζεται πραγματικά από τις διεθνείς αγορές.",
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
        explanation = "Δείκτης εμπιστοσύνης της πρόβλεψης στην Πλήρη προβολή. Υπολογίζεται δυναμικά από το αν συμφωνούν οι ορίζοντες (+2μ και +3μ), την καθυστέρηση του Μ.Ο., την ένταση της μεταβολής και τη μεταβλητότητα της αγοράς.",
        accent = InfoAccent.GREEN
    ),
    GlossaryItem(
        term = "Live έλεγχος",
        shortTitle = "Αυτόματη αυτο-αξιολόγηση της εφαρμογής",
        explanation = "Η εφαρμογή αποθηκεύει τοπικά τις προβλέψεις κάθε ημέρας και τις συγκρίνει με τον πραγματικό Μ.Ο. μόλις δημοσιευτεί (21μ/30μ/90μ + καρτέλα Backtest 30μ). Μόλις μαζευτούν αρκετές μετρήσεις, τροφοδοτεί αυτόματα τη διόρθωση συστηματικού λάθους και το κατώφλι MAE.",
        accent = InfoAccent.BLUE
    ),
    GlossaryItem(
        term = "Μοντέλο v6 (κινητό) / v5",
        shortTitle = "Έκδοση αλγορίθμου πρόβλεψης",
        explanation = "Το «v6 (κινητό)» εκπαιδεύεται τοπικά στη συσκευή σου με τα τελευταία 2 έτη δεδομένων και δίνει άμεσες προβλέψεις ευθυγραμμισμένες στο ημερολογιακό σήμερα (+1..+5 ημέρες, με αυτόματη μετατόπιση αν ο Μ.Ο. έχει καθυστέρηση). Το «v5» είναι το ενσωματωμένο εφεδρικό μοντέλο αν αποτύχει η λήψη ιστορικού.",
        accent = InfoAccent.PURPLE
    ),
    GlossaryItem(
        term = "Όριο 15 πρατηρίων",
        shortTitle = "Μέγιστος αριθμός αποθηκευμένων πρατηρίων",
        explanation = "Μπορείς να παρακολουθείς ταυτόχρονα έως 15 πρατήρια ώστε η ανανέωση τιμών να μένει γρήγορη και αξιόπιστη. Αν θέλεις να προσθέσεις νέο ενώ έχεις 15, απλώς διέγραψε ένα υπάρχον.",
        accent = InfoAccent.AMBER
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
                    verticalArrangement = Arrangement.spacedBy(7.dp)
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
                                        lineHeight = 15.5.sp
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
                                        lineHeight = 15.sp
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
