# FuelSense GR (Android App v2.2.1)

Android εφαρμογή παρακολούθησης τιμών **Απλής Αμόλυβδης 95** από **2 live πηγές** (`deixto.gr` + `fuelmap.gr`) με επιλογή **μόνο της πιο πρόσφατης τιμής**, λογότυπα εταιρειών, άμεσο άνοιγμα στο Google Maps, εικονίδιο εφαρμογής #5 και τοπική πρόβλεψη αγοράς (`D_AECM_Robust_IRLS`, v5).

## Τι νέο έχει η v2.2 (`versionCode = 5`)
- **Διόρθωση build error (`BrandLogoBadge.kt`):** Αφαιρέθηκε το `this.size` μέσα στα `Path().apply { ... }` blocks που προκαλούσε σφάλμα μεταγλώττισης Kotlin.
- **Άνοιγμα πρατηρίου στο Google Maps:** Με πάτημα πάνω σε οποιαδήποτε κάρτα πρατηρίου στην κεντρική οθόνη (ή στο εικονίδιο pin), ανοίγει απευθείας το πρατήριο στο Google Maps (με fallback στον browser αν δεν υπάρχει η εφαρμογή).
- **Νέο εικονίδιο εφαρμογής (#5):** Πλήρες Android Adaptive Icon (`mipmap-anydpi-v26` + `mdpi` έως `xxxhdpi` + round icon).
