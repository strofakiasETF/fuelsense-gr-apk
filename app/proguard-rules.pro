# Keep FuelSenseGR classes (activity, enums, models, JSON cache & backup helpers)
-keep class gr.fuelsense.app.** { *; }

# Preserve enum values()/valueOf() for safe persistence and deserialization
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
