# MotionCues release rules. Components named in the manifest are kept by the default rules;
# the app uses no reflection or serialization of its own.

# Enum names are stored in SharedPreferences (settings) — keep them stable.
-keepclassmembers enum app.motioncues.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    **[] $VALUES;
    public *;
}

# Readable stack traces in the event log.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
