# EchoMind — Offline Voice-Based Memory & Cognitive Fitness App (Android)

A modular, **100% offline**, English, voice-first Android app built with Kotlin, Jetpack Compose, Material 3, Room, and Hilt.

## Modules
- **`:app`** — Entry point, Hilt DI wiring, top-level navigation
- **`:core:model`** — Pure Kotlin models, enums, and swappable contracts (`DrillModule`, `AsrEngine`, `TtsEngine`, `VadEngine`)
- **`:core:engine`** — Pure JVM Kotlin (no Android deps, fast unit tests): `LevelCalibrator`, `AdaptiveEngine`, `SessionPlanner` (`5 / 10 / 15 / 20 min`, default `5 min`), `AnswerGrader`, `FsrsScheduler`, `InsightGenerator`, and 12 plugin drills
- **`:core:data`** — Room DB, DAOs, DataStore settings, offline English `OfflineContentBank`, `ProgressBackupManager` (JSON export/import), `PausedSessionStore`, `ReminderScheduler` (default `8:00 AM`), `EchoMindRepository`
- **`:core:voice`** — Offline `AndroidAsrEngine`, `AndroidTtsEngine` (curated 4 US + 2 UK voices), `VoiceFeedbackController` (chimes & haptics), `VoiceController` (half-duplex echo guard), `AmbientAndSpatialAudioEngine`
- **`:core:ui`** — Calm Light/Dark Material 3 theme and shared Compose components (`VoiceOrb`, `DurationSelector`, `DomainProgressBar`, `MinimalTrendChart`, `SerialPositionMiniChart`)
- **`:feature:home`** · **`:feature:session`** · **`:feature:report`** · **`:feature:vault`** — Isolated feature screens

## Build & Test
```bash
# Run pure Kotlin engine tests & voice tests
gradle :core:engine:test :core:voice:testDebugUnitTest

# Assemble debug APK
gradle :app:assembleDebug
```
