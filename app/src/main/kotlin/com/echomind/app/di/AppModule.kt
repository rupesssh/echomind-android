package com.echomind.app.di

import android.content.Context
import com.echomind.core.data.backup.PausedSessionStore
import com.echomind.core.data.content.OfflineContentBank
import com.echomind.core.data.db.EchoMindDatabase
import com.echomind.core.data.prefs.SettingsDataStore
import com.echomind.core.engine.adaptive.AdaptiveEngine
import com.echomind.core.engine.analytics.InsightGenerator
import com.echomind.core.engine.calibrator.LevelCalibrator
import com.echomind.core.engine.drills.DrillRegistry
import com.echomind.core.engine.fsrs.FsrsScheduler
import com.echomind.core.engine.grader.AnswerGrader
import com.echomind.core.engine.planner.SessionPlanner
import com.echomind.core.aisemantic.MiniLmModelManager
import com.echomind.core.aisemantic.OnDeviceSemanticMatcher
import com.echomind.core.model.AiModelManager
import com.echomind.core.model.AsrEngine
import com.echomind.core.model.ContentProvider
import com.echomind.core.model.SemanticMatcher
import com.echomind.core.model.TtsEngine
import com.echomind.core.model.VadEngine
import com.echomind.core.voice.AdaptiveEnergyVadEngine
import com.echomind.core.voice.AmbientAndSpatialAudioEngine
import com.echomind.core.voice.AndroidAsrEngine
import com.echomind.core.voice.AndroidTtsEngine
import com.echomind.core.voice.VoiceFeedbackController
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Central dependency graph wiring swappable offline voice engines,
 * on-device MiniLM AI semantic matcher, pure Kotlin engines, and local Room storage.
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): EchoMindDatabase =
        EchoMindDatabase.create(context)

    @Provides
    @Singleton
    fun provideSettingsDataStore(@ApplicationContext context: Context): SettingsDataStore =
        SettingsDataStore(context)

    @Provides
    @Singleton
    fun providePausedSessionStore(@ApplicationContext context: Context): PausedSessionStore =
        PausedSessionStore(context)

    @Provides
    @Singleton
    fun provideContentProvider(bank: OfflineContentBank): ContentProvider = bank

    @Provides
    @Singleton
    fun provideMiniLmModelManager(@ApplicationContext context: Context): MiniLmModelManager =
        MiniLmModelManager(context)

    @Provides
    @Singleton
    fun provideAiModelManager(manager: MiniLmModelManager): AiModelManager = manager

    @Provides
    @Singleton
    fun provideSemanticMatcher(manager: MiniLmModelManager): SemanticMatcher =
        OnDeviceSemanticMatcher(manager)

    @Provides
    @Singleton
    fun provideAnswerGrader(semanticMatcher: SemanticMatcher): AnswerGrader =
        AnswerGrader(semanticMatcher = semanticMatcher)

    @Provides
    @Singleton
    fun provideAdaptiveEngine(): AdaptiveEngine = AdaptiveEngine()

    @Provides
    @Singleton
    fun provideFsrsScheduler(): FsrsScheduler = FsrsScheduler()

    @Provides
    @Singleton
    fun provideLevelCalibrator(): LevelCalibrator = LevelCalibrator()

    @Provides
    @Singleton
    fun provideInsightGenerator(): InsightGenerator = InsightGenerator()

    @Provides
    @Singleton
    fun provideDrillRegistry(
        contentProvider: ContentProvider,
        grader: AnswerGrader,
        adaptiveEngine: AdaptiveEngine
    ): DrillRegistry = DrillRegistry.createDefault(contentProvider, grader, adaptiveEngine)

    @Provides
    @Singleton
    fun provideSessionPlanner(
        registry: DrillRegistry,
        adaptiveEngine: AdaptiveEngine,
        contentProvider: ContentProvider
    ): SessionPlanner = SessionPlanner(registry, adaptiveEngine, contentProvider)

    @Provides
    @Singleton
    fun provideAsrEngine(@ApplicationContext context: Context): AsrEngine =
        AndroidAsrEngine(context)

    @Provides
    @Singleton
    fun provideTtsEngine(@ApplicationContext context: Context): TtsEngine =
        AndroidTtsEngine(context)

    @Provides
    @Singleton
    fun provideVadEngine(): VadEngine = AdaptiveEnergyVadEngine()

    @Provides
    @Singleton
    fun provideAmbientSpatialAudio(): AmbientAndSpatialAudioEngine = AmbientAndSpatialAudioEngine()

    @Provides
    @Singleton
    fun provideVoiceFeedback(@ApplicationContext context: Context): VoiceFeedbackController =
        VoiceFeedbackController(context)
}
