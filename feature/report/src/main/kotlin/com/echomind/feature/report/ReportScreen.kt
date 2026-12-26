package com.echomind.feature.report

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.echomind.core.data.repository.EchoMindRepository
import com.echomind.core.engine.analytics.InsightGenerator
import com.echomind.core.model.GameSession
import com.echomind.core.model.SerialPositionStats
import com.echomind.core.model.SkillDomain
import com.echomind.core.ui.components.DomainProgressBar
import com.echomind.core.ui.components.MinimalTrendChart
import com.echomind.core.ui.components.SerialPositionMiniChart
import com.echomind.core.ui.theme.EchoColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

enum class ReportRange(val label: String, val days: Int?) {
    WEEK("7D", 7),
    MONTH("30D", 30),
    ALL("All", null)
}

enum class MetricMode(val label: String) {
    ACCURACY("Accuracy"),
    SPEED("Speed"),
    SPAN("Span")
}

data class DomainProgressRow(
    val domain: SkillDomain,
    val currentAccuracy: Float,
    val deltaPct: Int?
)

data class ProgressComparison(
    val label: String,
    val accuracyDeltaPct: Int,
    val speedDeltaSec: Float,
    val spanDelta: Int
)

data class ReportUiState(
    val domainRows: List<DomainProgressRow> = emptyList(),
    val sessions: List<GameSession> = emptyList(),
    val latestSession: GameSession? = null,
    val serialStats: SerialPositionStats = SerialPositionStats(),
    val comparison: ProgressComparison? = null,
    val totalMinutes: Int = 0,
    val streakDays: Int = 0,
    val calibrationPct: Int? = null
)

@HiltViewModel
class ReportViewModel @Inject constructor(
    repository: EchoMindRepository,
    insightGenerator: InsightGenerator
) : ViewModel() {

    val uiState: StateFlow<ReportUiState> = combine(
        repository.sessions,
        repository.attempts
    ) { sessions, attempts ->
        val sortedSessions = sessions.sortedBy { it.startedAt }
        val serial = insightGenerator.computeSerialPosition(attempts)
        val cal = insightGenerator.computeCalibrationScore(attempts)
        val totalMin = sessions.sumOf { it.actualDurationSec } / 60

        // Compute pure accuracy-based progress & early-vs-recent delta per domain (no "Level" jargon!)
        val domainRows = SkillDomain.entries.map { domain ->
            val domAttempts = attempts
                .filter { it.domain == domain }
                .sortedBy { it.timestamp }
            if (domAttempts.isEmpty()) {
                DomainProgressRow(domain, 0f, null)
            } else {
                val overall = domAttempts.map { if (it.userOverrodeCorrect) 1f else it.score }.average().toFloat()
                val delta = if (domAttempts.size >= 4) {
                    val split = domAttempts.size / 2
                    val early = domAttempts.take(split).map { if (it.userOverrodeCorrect) 1f else it.score }.average()
                    val recent = domAttempts.drop(split).map { if (it.userOverrodeCorrect) 1f else it.score }.average()
                    ((recent - early) * 100).toInt()
                } else null
                DomainProgressRow(domain, overall, delta)
            }
        }

        // Compute overall progress comparison: First Half vs Recent Half (or Day 1 vs Latest)
        val comparison = if (sortedSessions.size >= 2) {
            val split = (sortedSessions.size / 2).coerceAtLeast(1)
            val earlier = sortedSessions.take(split)
            val recent = sortedSessions.takeLast(split)
            val accDelta = ((recent.map { it.avgAccuracy }.average() - earlier.map { it.avgAccuracy }.average()) * 100).toInt()
            val speedDelta = ((recent.map { it.avgLatencyMs }.average() - earlier.map { it.avgLatencyMs }.average()) / 1000.0).toFloat()
            val spanDelta = (recent.maxOf { it.longestSpan } - earlier.maxOf { it.longestSpan })
            val label = if (sortedSessions.size >= 6) "Recent vs Earlier Sessions" else "Latest vs First Session"
            ProgressComparison(label, accDelta, speedDelta, spanDelta)
        } else null

        ReportUiState(
            domainRows = domainRows,
            sessions = sortedSessions,
            latestSession = sortedSessions.lastOrNull(),
            serialStats = serial,
            comparison = comparison,
            totalMinutes = totalMin,
            streakDays = insightGenerator.computeStreakDays(sessions),
            calibrationPct = cal?.let { (it * 100).toInt() }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ReportUiState())
}

@Composable
fun ReportScreen(
    onBack: () -> Unit,
    viewModel: ReportViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var range by remember { mutableStateOf(ReportRange.MONTH) }
    var metric by remember { mutableStateOf(MetricMode.ACCURACY) }

    val now = remember { System.currentTimeMillis() }
    val filteredSessions = remember(state.sessions, range) {
        val days = range.days ?: return@remember state.sessions
        val cutoff = now - days * 86_400_000L
        state.sessions.filter { it.startedAt >= cutoff }
    }

    val chartValues = remember(filteredSessions, metric) {
        when (metric) {
            MetricMode.ACCURACY -> filteredSessions.map { it.avgAccuracy * 100f }
            MetricMode.SPEED -> filteredSessions.map { (it.avgLatencyMs / 1000f).coerceAtLeast(0.1f) }
            MetricMode.SPAN -> filteredSessions.map { it.longestSpan.toFloat() }
        }
    }

    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text = "Progress Report",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            if (state.sessions.isNotEmpty()) {
                IconButton(
                    onClick = {
                        ReportExporter.shareSummaryCard(
                            context = context,
                            sessionsCount = state.sessions.size,
                            totalMinutes = state.totalMinutes,
                            streakDays = state.streakDays,
                            insightText = state.latestSession?.insightText ?: "Steady daily recall builds lasting memory.",
                            domainRows = state.domainRows
                        )
                    }
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = "Share progress report")
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Summary KPI Trio
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StatCard("Sessions", "${state.sessions.size}", Modifier.weight(1f))
            StatCard("Minutes", "${state.totalMinutes}", Modifier.weight(1f))
            StatCard("Streak", "${state.streakDays}d", Modifier.weight(1f))
        }

        Spacer(Modifier.height(16.dp))

        // Progress Comparison Card (replaces any "Level" talk!)
        state.comparison?.let { comp ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = comp.label,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val accSign = if (comp.accuracyDeltaPct > 0) "+" else ""
                        ComparisonPill(
                            label = "Accuracy",
                            value = "$accSign${comp.accuracyDeltaPct}%",
                            positive = comp.accuracyDeltaPct >= 0,
                            modifier = Modifier.weight(1f)
                        )
                        val spdSign = if (comp.speedDeltaSec > 0f) "+" else ""
                        ComparisonPill(
                            label = "Speed",
                            value = "$spdSign${"%.1f".format(comp.speedDeltaSec)}s",
                            positive = comp.speedDeltaSec <= 0f,
                            modifier = Modifier.weight(1f)
                        )
                        val spnSign = if (comp.spanDelta > 0) "+" else ""
                        ComparisonPill(
                            label = "Best Span",
                            value = "$spnSign${comp.spanDelta}",
                            positive = comp.spanDelta >= 0,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        // Plain-English insight
        state.latestSession?.let { latest ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "Latest Insight",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = latest.insightText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    state.calibrationPct?.let { pct ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Confidence accuracy: $pct% aligned",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        // Trend chart
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Progress Trend", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ReportRange.entries.forEach { opt ->
                            FilterChip(
                                selected = range == opt,
                                onClick = { range = opt },
                                label = { Text(opt.label) }
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MetricMode.entries.forEach { opt ->
                        FilterChip(
                            selected = metric == opt,
                            onClick = { metric = opt },
                            label = { Text(opt.label) }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (chartValues.isEmpty()) {
                    Text(
                        text = "Complete a session to see your progress curve.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                } else {
                    MinimalTrendChart(values = chartValues)
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // 6 Skill Domain Progress Bars (percentages + delta, zero "Lv")
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Skill Areas", style = MaterialTheme.typography.titleMedium)
                state.domainRows.forEach { row ->
                    DomainProgressBar(
                        label = row.domain.displayName,
                        progressFraction = row.currentAccuracy,
                        deltaPct = row.deltaPct
                    )
                }
            }
        }

        if (state.serialStats.sampleCount > 0) {
            Spacer(Modifier.height(16.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text("Sequence Retention", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Where recall holds strongest across a list",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(14.dp))
                    SerialPositionMiniChart(state.serialStats)
                }
            }
        }

        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.padding(vertical = 16.dp, horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ComparisonPill(
    label: String,
    value: String,
    positive: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (positive) EchoColors.Success else EchoColors.SoftCoral
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
