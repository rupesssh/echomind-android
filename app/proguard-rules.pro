# Keep Room entities & DAOs
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keepclassmembers @androidx.room.Entity class * { *; }

# Keep Hilt generated classes & DI modules
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }

# Keep EchoMind pure domain enums used in Room CSV/name serialization
-keep enum com.echomind.core.model.** { *; }

# Silence harmless optional warnings
-dontwarn kotlin.reflect.**
