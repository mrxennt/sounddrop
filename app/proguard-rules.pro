# Room generates implementations reflectively; keep the schema classes intact.
-keep class com.sounddrop.app.data.** { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase {
    public <init>(...);
}

# Kotlin coroutines service loader metadata (harmless but noisy without it).
-dontwarn kotlinx.coroutines.**
-dontwarn org.jetbrains.annotations.**
