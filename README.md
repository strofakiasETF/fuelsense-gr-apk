# FuelSense GR (Android App v2.0.0)

Android εφαρμογή παρακολούθησης τιμών **Απλής Αμόλυβδης 95** από **2 live πηγές** (`deixto.gr` + `fuelmap.gr`) με επιλογή **μόνο της πιο πρόσφατης τιμής**, αυτόματο fallback, τοπικό cache/χειροκίνητη τιμή και τοπική πρόβλεψη αγοράς (`D_AECM_Robust_IRLS`, v5).

## Τι νέο έχει η v2.0 (`versionCode = 2`)
- **Διπλή πηγή live τιμών:** Παράλληλη κλήση σε `deixto.gr` + `fuelmap.gr`, σύγκριση πραγματικού timestamp ενημέρωσης σε UTC (`Europe/Athens` για `<du>` και `declared_at_utc` για `fuelmap.gr`) και εμφάνιση **μόνο της πιο πρόσφατης**.
- **Προστασία Απλής 95:** Επιβεβαιωμένη Απλή 95 δεν αντικαθίσταται ποτέ από Premium 95 (`Ultimate`, `V-Power`, `ACTION`, `100` κ.λπ.).
- **Ανθεκτικότητα για όλους:** Αυτόματο fallback αν πέσει η μία πηγή, local cache για offline χρήση, χειροκίνητη τιμή ανά πρατήριο (εικονίδιο μολυβιού) και αυτόματη αντιστοίχιση IDs ανάμεσα στις 2 πηγές για οποιοδήποτε πρατήριο στην Ελλάδα.
- **Google Maps Share Links:** Υποστήριξη και σύντομων share links (`maps.app.goo.gl`, `goo.gl/maps`) στην αναζήτηση `+`.
- **Αναβάθμιση «από πάνω»:** Ίδιο `applicationId` (`gr.fuelsense.app`), `versionCode = 2`, διατήρηση αποθηκευμένων πρατηρίων και έτοιμο release signing μέσω GitHub Secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`). Αν δεν έχουν οριστεί secrets, το workflow χτίζει fallback `debug` APK.

## Προεγκατεστημένα πρατήρια (με επαληθευμένα IDs και στις 2 πηγές)
1. **AVIN — Λεωφ. Θρακομακεδόνων 125** (`deixto: 11902` | `fuelmap: 58389a9bfd99c606bbec84b54f0e2fd8`)
2. **BP — Θρακομακεδόνων 250, Αχαρνές** (`deixto: 13060` | `fuelmap: ef167732ba11ce3b97ec58d7fd7285f5`)
3. **AVIN — Ν. Λεωφ. Κύμης, Ολυμπιακό Χωριό** (`deixto: 11927` | `fuelmap: 7a7660e12f0d785e755755b03f23d72c`)
