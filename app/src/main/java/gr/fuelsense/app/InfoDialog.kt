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
        title = "Τι κάνει το FuelSense GR (95 & Πετρέλαιο Κίνησης)",
        body = "Παρακολουθεί τις ενημερωμένες τιμές Απλής Αμόλυβδης 95 και Πετρελαίου Κίνησης στα πρατήρια που επιλέγεις (έως 15 κοινά πρατήρια) και υπολογίζει ανεξάρτητα για κάθε καύσιμο την πορεία της ελληνικής αγοράς για τις επόμενες +5 ημέρες από σήμερα.\n\n" +
            "• Επιλογέας καυσίμου στην κορυφή: Άλλαξε στιγμιαία μεταξύ «Βενζίνη 95» και «Πετρέλαιο Κίνησης». Κάθε καύσιμο έχει δικό του μοντέλο πρόβλεψης, φόρους, διεθνή δείκτη, ιστορικό τιμών πρατηρίων, χειροκίνητες τιμές και Live Έλεγχο.\n" +
            "• Άμεσο άνοιγμα & 0 παρασκήνιο: Όλα αποθηκεύονται σε τοπική cache δίσκου για άμεση εμφάνιση, με παράλληλη ανανέωση πρατηρίων/αγοράς και τράβηγμα προς τα κάτω (Pull-to-Refresh). Δεν τρέχει καμία διεργασία στο παρασκήνιο.",
        accent = InfoAccent.BLUE
    ),
    GuideStep(
        number = "2",
        title = "Προβολές, Ρυθμίσεις (⚙) & Backup JSON",
        body = "Από το εικονίδιο ρυθμίσεων πάνω δεξιά επιλέγεις:\n" +
            "• Απλή προβολή: Καθαρή εμφάνιση με τη συμβουλή γεμίσματος, τον πίνακα πρόβλεψης ημερών, την επιλογή ποσότητας (20L–80L) ή ποσού (20€–120€) και τα πρατήριά σου.\n" +
            "• Πλήρης προβολή: Προσθέτει τα 2 διαδραστικά γραφήματα (πορεία τιμής 30 ημερών & διεθνής τιμή 30 ημερών με αφή/σύρσιμο), τον δείκτη βεβαιότητας, το backtest (% bt), τους διεθνείς δείκτες και έξυπνες ειδοποιήσεις ανά πρατήριο.\n" +
            "• 5 θέματα εμφάνισης & συχνότητα ανανέωσης στο άνοιγμα (Χειροκίνητα / 30λ / 60λ / 3ώ).\n" +
            "• Εξαγωγή & Εισαγωγή Backup (JSON): Αποθηκεύει και επαναφέρει πρατήρια, χειροκίνητες τιμές (95 & Πετρέλαιο), επιλεγμένο καύσιμο, ποσότητα/ποσό, ρυθμίσεις και ιστορικό Live Ελέγχου χωρίς ειδικές άδειες αποθήκευσης.",
        accent = InfoAccent.CYAN
    ),
    GuideStep(
        number = "3",
        title = "Πώς εκπαιδεύεται το μοντέλο στο κινητό σου",
        body = "Η εφαρμογή δεν «μαντεύει» το πετρέλαιο — μαθαίνει πόσο γρήγορα και σε τι ποσοστό περνούν οι ήδη γνωστές κινήσεις των διεθνών αγορών στην ελληνική αντλία. Κάθε 7 ημέρες εκπαιδεύεται τοπικά σε 2 χρόνια ιστορικών δεδομένων (σε 1–3 δευτερόλεπτα) με 6 βήματα:\n" +
            "1. Συλλογή 2ετίας: Ημερήσιος Μ.Ο. Ελλάδας (95 ή Πετρέλαιο Κίνησης), αργό Brent, διεθνής χονδρική (RBOB για 95, ULSD/HO για Πετρέλαιο) και ισοτιμία EUR/USD.\n" +
            "2. Καθαρισμός: Αφαιρεί τεχνητά «σκαλοπάτια» αλλαγής συμβολαίων (rollovers) και υπολογίζει κυλιόμενο μέσο όρο 4 εργάσιμων ημερών σε €/L.\n" +
            "3. Αφαίρεση φόρων (Net-of-Tax): Αφαιρεί ΦΠΑ (24%) και τον αντίστοιχο ΕΦΚ (0,700 €/L για Βενζίνη 95, 0,410 €/L για Πετρέλαιο Κίνησης) ώστε να εκπαιδεύεται μόνο στο καθαρό κόστος καυσίμου.\n" +
            "4. 32 ενδείξεις ανά ημέρα: Ορμή λιανικής, ξεχωριστές άνοδοι vs πτώσεις σε Brent και RBOB/ULSD (Rockets & Feathers), χάσμα ισορροπίας (ECM gap 180 ημερών), EUR/USD και περιθώριο διύλισης.\n" +
            "5. 5 μοντέλα (+1, +2, +3, +5, +7 ημέρες): Εκπαίδευση με Huber IRLS Ridge που μειώνει αυτόματα την επίδραση ακραίων ημερών (outliers).\n" +
            "6. Έλεγχος Walk-Forward: Δοκιμάζεται στις τελευταίες ~180 ημέρες πριν εγκριθεί και αποθηκευτεί τοπικά.",
        accent = InfoAccent.PURPLE
    ),
    GuideStep(
        number = "4",
        title = "Πώς μαθαίνει από τα λάθη του",
        body = "Το μοντέλο προσαρμόζεται συνεχώς με 3 ελεγχόμενους μηχανισμούς (χωρίς να αποσταθεροποιείται από 1–2 τυχαίες μέρες):\n" +
            "• Μεγαλύτερο βάρος στο πρόσφατο παρελθόν (Recency Weighting): Εκθετική βαρύτητα χρόνου (ημιζωή 180 ημερών) ώστε οι τελευταίοι 2–3 μήνες να μετρούν πολύ περισσότερο από παλαιότερα έτη.\n" +
            "• Αυτόματη διόρθωση συστηματικού λάθους (Bias Correction): Μόλις μαζευτούν τουλάχιστον 5 καθαρές Live αξιολογήσεις σε έναν ορίζοντα (αυστηρά σε ημέρες με δημοσιευμένο Μ.Ο. τόσο στη βάση όσο και στον στόχο, χωρίς θόρυβο αργιών), διορθώνει ένα ασφαλές ποσοστό τυχόν μόνιμης απόκλισης (έως ±0,008 €/L).\n" +
            "• Προσαρμογή σήματος από το Live MAE: Μόλις υπάρξουν αρκετές Live μετρήσεις, το κατώφλι απόφασης και η ζώνη αβεβαιότητας στο γράφημα προσαρμόζονται στο πραγματικό σφάλμα που μετριέται τώρα.",
        accent = InfoAccent.GREEN
    ),
    GuideStep(
        number = "5",
        title = "Πώς βγαίνει η σημερινή πρόβλεψη & το σήμα",
        body = "Κάθε φορά που ανανεώνεις, υπολογίζονται οι 32 σημερινές ενδείξεις (με προστασία από ακραία σοκ), προστίθεται ξανά ο ΦΠΑ 24% και τα βήματα ευθυγραμμίζονται στο ημερολογιακό ΣΗΜΕΡΑ με αγκύρωση στην πιο πρόσφατη διαθέσιμη ημερομηνία αγοράς και ήπια προσαύξηση αβεβαιότητας (+8% ανά ημέρα καθυστέρησης).\n\n" +
            "Η απόφαση αξιολογεί όλους τους ορίζοντες (+1, +2, +3 και +5 ημέρες) πάνω στην εκτιμώμενη σημερινή τιμή:\n" +
            "• ΒΑΛΕ ΣΗΜΕΡΑ: Εμφανίζεται αποκλειστικά σε ουσιαστική αναμενόμενη άνοδο (δείχνοντας και σε πόσες μέρες έρχεται).\n" +
            "• ΒΑΛΕ ΑΥΡΙΟ / ΒΑΛΕ ΣΕ 2, 3 ή 5 ΜΕΡΕΣ: Επιλέγει την πιο πρακτική ημέρα ουσιαστικής πτώσης (αν π.χ. το +3μ πιάνει ήδη ≥80% της πτώσης του +5μ, δεν σε καθυστερεί 2 μέρες παραπάνω για ελάχιστο όφελος).\n" +
            "• ΒΑΛΕ ΟΠΟΤΕ ΘΕΣ: Εμφανίζεται σε σταθερές τιμές, μικρή επιπλέον πτώση, μικρή ανοδική τάση, μικτά σήματα ή χαμηλή βεβαιότητα.",
        accent = InfoAccent.BLUE
    ),
    GuideStep(
        number = "6",
        title = "Τα πρατήριά σου & έξυπνες ενδείξεις",
        body = "Μπορείς να αποθηκεύσεις έως 15 πρατήρια μέσω αναζήτησης περιοχής, διεύθυνσης, συνδέσμου Google Maps ή GPS («Κοντά μου»), με άτονο φίλτρο και ταξινόμηση ανά απόσταση ή τιμή.\n\n" +
            "• Σε κάθε κάρτα βλέπεις την απλή τιμή του ενεργού καυσίμου (αποκλείοντας premium εκδόσεις όταν υπάρχει απλή, καθώς και πετρέλαιο θέρμανσης/ναυτιλίας), το συνολικό κόστος (€) ή λίτρα (L) και τη διαφορά από το «Φθηνότερο».\n" +
            "• Badge μεταβολής 72ώ (↓/↑): Δείχνει αν το πρατήριο ανέβασε ή κατέβασε τιμή τις τελευταίες 3 ημέρες.\n" +
            "• Χειροκίνητη τιμή (μολύβι): Καταχωρείς δική σου τιμή για το ενεργό καύσιμο, η οποία υπερισχύει μέχρι να ανέβει νεότερη online τιμή.\n" +
            "• Έξυπνες ειδοποιήσεις (Πλήρης προβολή): Επισημαίνουν ευκαιρίες (παλιά τιμή >24ώ ενώ η αγορά ανεβαίνει) ή πρατήρια που ήδη προεξόφλησαν πρόσφατη άνοδο.",
        accent = InfoAccent.CYAN
    ),
    GuideStep(
        number = "7",
        title = "Έλεγχος Ακρίβειας (Live & Backtest 30μ) & Όρια",
        body = "Από το κουμπί «Live Έλεγχος» στο κάτω μέρος (ή από τη γραμμή Live ελέγχου στην κάρτα πρόβλεψης) ανοίγει το παράθυρο «ΕΛΕΓΧΟΣ ΑΚΡΙΒΕΙΑΣ» ξεχωριστά για Βενζίνη 95 και Πετρέλαιο Κίνησης:\n" +
            "• Καρτέλα Live Έλεγχος: Αξιολογεί τις πραγματικές σου καταγραφές σε περίοδο 21μ / 30μ / 90μ με μπάρα προόδου, φίλτρα ορίζοντα (Όλοι/+1/+2/+3/+5μ) και σύγκριση Live MAE vs Backtest.\n" +
            "• Καρτέλα Backtest 30μ: Εκτελεί τοπικά αυστηρό αναδρομικό έλεγχο (out-of-sample με embargo, χωρίς χρήση μελλοντικών τιμών) για κάθε ημέρα του τελευταίου μήνα — ακόμα και τις μέρες που δεν άνοιξες την εφαρμογή.\n" +
            "• Κουμπί «Αντιγραφή αναφοράς»: Αντιγράφει έτοιμη σύνοψη στο πρόχειρο.\n\n" +
            "Όρια πρόβλεψης: Η πρόβλεψη αφορά τον πανελλαδικό μέσο όρο και δεν μπορεί να προβλέψει αιφνίδια γεωπολιτικά γεγονότα, αλλαγές φόρων/επιδοτήσεων ή μια ξαφνική τοπική προσφορά μεμονωμένου πρατηρίου.",
        accent = InfoAccent.AMBER
    )
)

private val GLOSSARY_ITEMS = listOf(
    GlossaryItem(
        term = "95 / Πετρέλαιο",
        shortTitle = "Δύο ανεξάρτητα καύσιμα στην κορυφή",
        explanation = "Ο επιλογέας πάνω-πάνω εναλλάσσει στιγμιαία μεταξύ Απλής Αμόλυβδης 95 και Πετρελαίου Κίνησης (αποκλείοντας θέρμανσης/ναυτιλίας). Κάθε καύσιμο διατηρεί ξεχωριστό μοντέλο, φόρους, cache, τιμές πρατηρίων και Έλεγχο Ακρίβειας.",
        accent = InfoAccent.BLUE
    ),
    GlossaryItem(
        term = "Απλή / Πλήρης",
        shortTitle = "Δύο λειτουργίες προβολής (Ρυθμίσεις ⚙)",
        explanation = "Η Απλή προβολή δείχνει καθαρά τη συμβουλή γεμίσματος, τον πίνακα πρόβλεψης και τα πρατήριά σου. Η Πλήρης προβολή προσθέτει τα 2 διαδραστικά γραφήματα, τους διεθνείς δείκτες (Brent, RBOB/ULSD, EUR/USD), τη βεβαιότητα, το backtest και τις έξυπνες ειδοποιήσεις πρατηρίων.",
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
        explanation = "Η τιμή αναφοράς του αργού πετρελαίου για την Ευρώπη, σε δολάρια ανά βαρέλι (1 βαρέλι ≈ 159 λίτρα). Αποτελεί τη βασική πρώτη ύλη, αλλά μπορεί να διαφέρει βραχυπρόθεσμα από τη βενζίνη και το diesel λόγω του περιθωρίου διύλισης.",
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
        term = "Backtest 30μ",
        shortTitle = "Αναδρομικός έλεγχος τελευταίου μήνα",
        explanation = "Καρτέλα μέσα στον Έλεγχο Ακρίβειας που εκτελεί τοπικά αυστηρό out-of-sample walk-forward έλεγχο (με embargo h ημερών, χωρίς χρήση μελλοντικών τιμών) για κάθε ημέρα του τελευταίου μήνα, ακόμα και για μέρες που δεν άνοιξες την εφαρμογή.",
        accent = InfoAccent.GREEN
    ),
    GlossaryItem(
        term = "Live έλεγχος",
        shortTitle = "Πραγματική αυτο-αξιολόγηση (21μ / 30μ / 90μ)",
        explanation = "Αποθηκεύει τοπικά τις προβλέψεις κάθε ημέρας που ανοίγεις την εφαρμογή και τις συγκρίνει με τον πραγματικό Μ.Ο. μόλις δημοσιευτεί. Μόλις μαζευτούν αρκετές μετρήσεις, τροφοδοτεί αυτόματα το Bias Correction και το κατώφλι MAE.",
        accent = InfoAccent.BLUE
    ),
    GlossaryItem(
        term = "Μ.Ο. / ΤΕΛ. Μ.Ο.",
        shortTitle = "Πανελλαδικός Μέσος Όρος (95 / Diesel)",
        explanation = "Η μέση τιμή πώλησης σε όλη την Ελλάδα για το επιλεγμένο καύσιμο. Όταν εμφανίζεται ένδειξη π.χ. «Μ.Ο. -2μ», σημαίνει ότι η τελευταία διαθέσιμη επίσημη δημοσίευση έχει καθυστέρηση 2 ημερών.",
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
        explanation = "Error Correction Model: ο αλγόριθμος που μετράει το χάσμα (ECM gap 180 ημερών) ανάμεσα στο διεθνές κόστος (RBOB ή ULSD & Brent σε €/L) και την ελληνική καθαρή τιμή, ώστε να προβλέψει τη διόρθωση των επόμενων ημερών.",
        accent = InfoAccent.PURPLE
    ),
    GlossaryItem(
        term = "Huber IRLS Ridge",
        shortTitle = "Ανθεκτική εκπαίδευση με προστασία από ακραίες μέρες",
        explanation = "Η μαθηματική μέθοδος που χρησιμοποιεί το μοντέλο στο κινητό σου: μειώνει αυτόματα το βάρος ακραίων ημερών (outliers) και εφαρμόζει φρένο (regularization) ώστε να μην υπεραντιδρά στον θόρυβο.",
        accent = InfoAccent.PURPLE
    ),
    GlossaryItem(
        term = "Rockets & Feathers",
        shortTitle = "Ασύμμετρη ταχύτητα ανόδου vs πτώσης",
        explanation = "Το φαινόμενο όπου οι τιμές αντλίας ανεβαίνουν γρήγορα σαν «πύραυλος» όταν ακριβαίνει το πετρέλαιο, αλλά πέφτουν πιο αργά σαν «φτερό» όταν φθηναίνει. Το μοντέλο το μαθαίνει χωρίζοντας τις ανόδους από τις πτώσεις.",
        accent = InfoAccent.CYAN
    ),
    GlossaryItem(
        term = "Recency Weighting",
        shortTitle = "Μεγαλύτερο βάρος στο πρόσφατο παρελθόν",
        explanation = "Εκθετική βαρύτητα χρόνου (ημιζωή 180 ημερών) κατά την εκπαίδευση, ώστε οι τελευταίοι 2–3 μήνες να επηρεάζουν περισσότερο το μοντέλο από ό,τι δεδομένα προηγούμενων ετών.",
        accent = InfoAccent.GREEN
    ),
    GlossaryItem(
        term = "Bias Correction",
        shortTitle = "Αυτόματη διόρθωση συστηματικού λάθους",
        explanation = "Μηχανισμός που ελέγχει αν ο Live Έλεγχος δείχνει μόνιμη απόκλιση προς μία κατεύθυνση σε ≥5 καθαρές δημοσιευμένες αξιολογήσεις και εφαρμόζει ήπια διόρθωση έως ±0,008 €/L.",
        accent = InfoAccent.GREEN
    ),
    GlossaryItem(
        term = "Rollover",
        shortTitle = "Αλλαγή μηνιαίου συμβολαίου futures",
        explanation = "Στο τέλος κάθε μήνα τα χρηματιστηριακά συμβόλαια αργού, βενζίνης ή diesel αλλάζουν μήνα παράδοσης, δημιουργώντας μερικές φορές τεχνητό «άλμα» τιμής (ιδίως άνοιξη & φθινόπωρο). Η εφαρμογή το φιλτράρει αυτόματα ώστε να μη δίνει ψεύτικα σήματα.",
        accent = InfoAccent.CYAN
    ),
    GlossaryItem(
        term = "Βεβαιότητα",
        shortTitle = "ΥΨΗΛΗ / ΜΕΤΡΙΑ / ΧΑΜΗΛΗ (0–100%)",
        explanation = "Δείκτης εμπιστοσύνης της πρόβλεψης στην Πλήρη προβολή. Υπολογίζεται δυναμικά από το αν συμφωνούν οι ορίζοντες (+1μ, +2μ, +3μ), την ένταση της μεταβολής ως προς το MAE, την καθυστέρηση του Μ.Ο., τυχόν rollover και τη μεταβλητότητα.",
        accent = InfoAccent.GREEN
    ),
    GlossaryItem(
        term = "↓ / ↑ Μεταβολή 72ώ",
        shortTitle = "Πρόσφατη αλλαγή τιμής πρατηρίου",
        explanation = "Το πράσινο (↓) ή κόκκινο (↑) badge δίπλα στην ώρα ενημέρωσης ενός πρατηρίου δείχνει πόσο κατέβασε ή ανέβασε την τιμή του μέσα στις τελευταίες 72 ώρες.",
        accent = InfoAccent.AMBER
    ),
    GlossaryItem(
        term = "Μοντέλο v6 (κινητό) / v5",
        shortTitle = "Έκδοση αλγορίθμου πρόβλεψης",
        explanation = "Το «v6 (κινητό)» εκπαιδεύεται τοπικά στη συσκευή σου με τα τελευταία 2 έτη δεδομένων (ξεχωριστά για 95 & Πετρέλαιο Κίνησης) και δίνει άμεσες προβλέψεις ευθυγραμμισμένες στο ημερολογιακό σήμερα (+1..+5 ημέρες). Το «v5» είναι το ενσωματωμένο εφεδρικό μοντέλο για 95 αν αποτύχει η λήψη ιστορικού.",
        accent = InfoAccent.PURPLE
    ),
    GlossaryItem(
        term = "Backup JSON & Όριο 15",
        shortTitle = "Αντίγραφο ασφαλείας & μέγιστος αριθμός πρατηρίων",
        explanation = "Μπορείς να παρακολουθείς έως 15 πρατήρια για γρήγορη ανανέωση. Μέσα από τις Ρυθμίσεις (⚙) κάνεις εξαγωγή/εισαγωγή όλων των πρατηρίων, χειροκίνητων τιμών, ρυθμίσεων και ιστορικού Live Ελέγχου σε ένα αρχείο JSON.",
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
