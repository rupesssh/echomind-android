# Keep Room entities & DAOs
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keepclassmembers @androidx.room.Entity class * { *; }

# Keep Hilt generated classes & DI modules
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }

# Keep EchoMind pure domain enums used in Room CSV/name serialization
-keep enum com.echomind.core.model.** { *; }

# Keep ONNX Runtime JNI-bound classes for on-device MiniLM AI
-keep class ai.onnxruntime.** { *; }

# Silence harmless optional warnings
-dontwarn kotlin.reflect.**
