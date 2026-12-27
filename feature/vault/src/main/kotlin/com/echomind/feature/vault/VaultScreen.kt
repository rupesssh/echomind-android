package com.echomind.feature.vault

import android.Manifest
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.echomind.core.data.reminders.ReminderScheduler
import com.echomind.core.data.repository.EchoMindRepository
import com.echomind.core.model.AsrResult
import com.echomind.core.model.ThemePreference
import com.echomind.core.model.TtsVoiceInfo
import com.echomind.core.model.UserSettings
import com.echomind.core.model.VaultNote
import com.echomind.core.voice.OfflineVoicePackHelper
import com.echomind.core.voice.VoiceController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class VaultViewModel @Inject constructor(
    private val repository: EchoMindRepository,
    private val voice: VoiceController,
    private val aiModelManager: com.echomind.core.model.AiModelManager
) : ViewModel() {

    val notes: StateFlow<List<VaultNote>> = repository.vaultNotes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<UserSettings> = repository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    val availableVoices: StateFlow<List<TtsVoiceInfo>> = voice.availableVoices
    val selectedVoiceId: StateFlow<String?> = voice.selectedVoiceId
    val aiModelState: StateFlow<com.echomind.core.model.AiModelState> = aiModelManager.state
    val aiModelSizeMb: Int get() = aiModelManager.estimatedSizeMb
    val aiModelName: String get() = aiModelManager.modelDisplayName

    private val _isListeningForNote = MutableStateFlow(false)
    val isListeningForNote: StateFlow<Boolean> = _isListeningForNote.asStateFlow()

    private val _backupStatus = MutableStateFlow<String?>(null)
    val backupStatus: StateFlow<String?> = _backupStatus.asStateFlow()

    val isOfflinePackReady: Boolean get() = voice.isOfflineAsrAvailable

    fun startAiModelDownload() = aiModelManager.startDownload()
    fun cancelAiModelDownload() = aiModelManager.cancelDownload()
    fun deleteAiModel() = aiModelManager.deleteModel()

    fun addNote(title: String, answer: String, hint: String) {
        if (title.isBlank() || answer.isBlank()) return
        viewModelScope.launch { repository.saveVaultNote(title, answer, hint) }
    }

    fun deleteNote(id: String) {
        viewModelScope.launch { repository.deleteVaultNote(id) }
    }

    fun captureVoiceText(onCaptured: (String) -> Unit) {
        viewModelScope.launch {
            _isListeningForNote.value = true
            val res = voice.listen(9000L, hapticsEnabled = true)
            _isListeningForNote.value = false
            if (res is AsrResult.Final) onCaptured(res.text)
        }
    }

    fun selectVoice(voiceId: String, previewSpeed: Float? = null) {
        voice.stopAll()
        voice.selectVoice(voiceId)
        viewModelScope.launch {
            repository.updateSettings { it.copy(preferredVoiceName = voiceId) }
            if (previewSpeed != null) {
                voice.speak("Hi, I'm ready whenever you are.", rate = previewSpeed)
            }
        }
    }

    fun previewVoice(speed: Float) {
        viewModelScope.launch {
            voice.stopAll()
            voice.speak("Hi, I'm ready whenever you are.", rate = speed)
        }
    }

    suspend fun buildExportJson(): String = repository.exportProgressJson()

    fun importBackupJson(json: String) {
        viewModelScope.launch {
            val result = repository.importProgressJson(json)
            _backupStatus.value = result.fold(
                onSuccess = { summary -> "Restored $summary" },
                onFailure = { err -> err.message ?: "Import failed" }
            )
        }
    }

    fun setBackupStatus(message: String?) {
        _backupStatus.value = message
    }

    fun updateSettings(transform: (UserSettings) -> UserSettings) {
        viewModelScope.launch { repository.updateSettings(transform) }
    }

    fun resetAllData() {
        viewModelScope.launch { repository.resetAllData() }
    }
}

@Composable
fun VaultScreen(
    onOpenSettings: () -> Unit,
    viewModel: VaultViewModel = hiltViewModel()
) {
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val listening by viewModel.isListeningForNote.collectAsStateWithLifecycle()
    var showAddDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 72.dp)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Add personal memory note")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Recall Vault",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = "Personal notes resurfaced via offline spaced repetition.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(20.dp))

            if (notes.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Column(modifier = Modifier.padding(24.dp)) {
                        Text("Your vault is empty", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Tap + to add names, errands, key facts, or exam points to practice by voice.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(notes, key = { it.id }) { note ->
                        VaultNoteCard(note = note, onDelete = { viewModel.deleteNote(note.id) })
                    }
                    item { Spacer(Modifier.height(96.dp)) }
                }
            }
        }
    }

    if (showAddDialog) {
        AddVaultNoteDialog(
            isListening = listening,
            onVoiceCapture = { callback -> viewModel.captureVoiceText(callback) },
            onDismiss = { showAddDialog = false },
            onSave = { title, answer, hint ->
                viewModel.addNote(title, answer, hint)
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun VaultNoteCard(note: VaultNote, onDelete: () -> Unit) {
    val dueDays = remember(note.fsrsState?.dueAt) {
        val due = note.fsrsState?.dueAt ?: return@remember "Due now"
        val diffDays = ((due - System.currentTimeMillis()) / 86_400_000L).toInt()
        when {
            diffDays <= 0 -> "Due today"
            diffDays == 1 -> "Due tomorrow"
            else -> "Due in ${diffDays}d"
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(note.title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                Text(
                    note.answerText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    dueDays,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Outlined.DeleteOutline,
                    contentDescription = "Delete note",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun AddVaultNoteDialog(
    isListening: Boolean,
    onVoiceCapture: ((String) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    val context = LocalContext.current
    var title by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf("") }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onVoiceCapture { captured -> answer = captured }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to Vault") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Question / cue") },
                    placeholder = { Text("e.g., Neighbor's name") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = answer,
                    onValueChange = { answer = it },
                    label = { Text("Answer to recall") },
                    trailingIcon = {
                        IconButton(onClick = {
                            val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                PackageManager.PERMISSION_GRANTED
                            if (ok) onVoiceCapture { captured -> answer = captured }
                            else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }) {
                            Icon(
                                Icons.Outlined.Mic,
                                contentDescription = "Dictate answer",
                                tint = if (isListening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                )
                OutlinedTextField(
                    value = hint,
                    onValueChange = { hint = it },
                    label = { Text("Optional hint") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(title, answer, hint) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsBottomSheet(
    onDismiss: () -> Unit,
    viewModel: VaultViewModel = hiltViewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val voices by viewModel.availableVoices.collectAsStateWithLifecycle()
    val selectedVoice by viewModel.selectedVoiceId.collectAsStateWithLifecycle()
    val backupStatus by viewModel.backupStatus.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val json = viewModel.buildExportJson()
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("Could not open file.")
                }.onSuccess {
                    viewModel.setBackupStatus("Progress backup exported.")
                }.onFailure { err ->
                    viewModel.setBackupStatus(err.message ?: "Export failed.")
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("Could not read file.")
            }.onSuccess { json ->
                viewModel.importBackupJson(json)
            }.onFailure { err ->
                viewModel.setBackupStatus(err.message ?: "Import failed.")
            }
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.updateSettings { it.copy(reminderEnabled = true) }
            ReminderScheduler.scheduleDaily(context, settings.reminderHour, settings.reminderMinute)
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Settings", style = MaterialTheme.typography.titleLarge)

            // Theme
            Column {
                Text("Theme", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemePreference.entries.forEach { pref ->
                        FilterChip(
                            selected = settings.themePreference == pref,
                            onClick = { viewModel.updateSettings { it.copy(themePreference = pref) } },
                            label = { Text(pref.name.lowercase().replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }
            }

            // Default session duration (set once, modify anytime)
            Column {
                Text(
                    "Default session time",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                com.echomind.core.ui.components.DurationSelector(
                    selected = settings.preferredDuration,
                    onSelect = { duration ->
                        viewModel.updateSettings { it.copy(preferredDuration = duration) }
                    }
                )
            }

            // Effortless Voice Picker: strictly 4 American + 2 British voices
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Voice (tap to hear & select)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val usVoices = voices.filter { it.localeTag == "en-US" }.take(4)
                val ukVoices = voices.filter { it.localeTag == "en-GB" }.take(2)
                val activeVoiceId = settings.preferredVoiceName ?: selectedVoice

                if (usVoices.isNotEmpty()) {
                    Text("American", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                    usVoices.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { info ->
                                FilterChip(
                                    selected = info.id == activeVoiceId,
                                    onClick = { viewModel.selectVoice(info.id, previewSpeed = settings.speechSpeedMultiplier) },
                                    label = { Text(info.displayLabel.removePrefix("US · ")) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }

                if (ukVoices.isNotEmpty()) {
                    Text("British", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ukVoices.forEach { info ->
                            FilterChip(
                                selected = info.id == activeVoiceId,
                                onClick = { viewModel.selectVoice(info.id, previewSpeed = settings.speechSpeedMultiplier) },
                                label = { Text(info.displayLabel.removePrefix("UK · ")) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (ukVoices.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }

            // Voice speed
            Column {
                Text(
                    "Voice speed: ${"%.2f".format(settings.speechSpeedMultiplier)}×",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = settings.speechSpeedMultiplier,
                    onValueChange = { v -> viewModel.updateSettings { it.copy(speechSpeedMultiplier = v) } },
                    valueRange = 0.85f..1.25f
                )
            }

            SettingToggleRow(
                label = "Haptic feedback",
                checked = settings.hapticsEnabled,
                onChange = { v -> viewModel.updateSettings { it.copy(hapticsEnabled = v) } }
            )

            SettingToggleRow(
                label = "Background focus noise",
                subtitle = "Gentle brown noise during voice sessions",
                checked = settings.ambientNoiseEnabled,
                onChange = { v -> viewModel.updateSettings { it.copy(ambientNoiseEnabled = v) } }
            )

            // Daily reminder toggle + CHANGEABLE TIME picker!
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val formattedTime = remember(settings.reminderHour, settings.reminderMinute) {
                    val h = settings.reminderHour
                    val m = settings.reminderMinute
                    val amPm = if (h < 12) "AM" else "PM"
                    val h12 = when {
                        h == 0 -> 12
                        h > 12 -> h - 12
                        else -> h
                    }
                    "%d:%02d %s".format(h12, m, amPm)
                }

                SettingToggleRow(
                    label = "Daily reminder",
                    subtitle = "Gentle nudge every day at $formattedTime",
                    checked = settings.reminderEnabled,
                    onChange = { enabled ->
                        if (enabled) {
                            val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS
                                ) != PackageManager.PERMISSION_GRANTED
                            if (needsPermission) {
                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                viewModel.updateSettings { it.copy(reminderEnabled = true) }
                                ReminderScheduler.scheduleDaily(context, settings.reminderHour, settings.reminderMinute)
                            }
                        } else {
                            viewModel.updateSettings { it.copy(reminderEnabled = false) }
                            ReminderScheduler.cancel(context)
                        }
                    }
                )

                OutlinedButton(
                    onClick = {
                        TimePickerDialog(
                            context,
                            { _, pickedHour, pickedMinute ->
                                viewModel.updateSettings {
                                    it.copy(reminderHour = pickedHour, reminderMinute = pickedMinute)
                                }
                                if (settings.reminderEnabled) {
                                    ReminderScheduler.scheduleDaily(context, pickedHour, pickedMinute)
                                }
                            },
                            settings.reminderHour,
                            settings.reminderMinute,
                            false
                        ).show()
                    },
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Outlined.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Change time ($formattedTime)")
                }
            }

            HorizontalDivider()

            // Optional on-device MiniLM AI Pack for natural paraphrase understanding
            val aiState by viewModel.aiModelState.collectAsStateWithLifecycle()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Smart Answer AI",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        when (val st = aiState) {
                            com.echomind.core.model.AiModelState.NotDownloaded -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = viewModel.aiModelName,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "One-time ~${viewModel.aiModelSizeMb} MB · offline after",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    androidx.compose.material3.Button(
                                        onClick = viewModel::startAiModelDownload,
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text("Download")
                                    }
                                }
                            }
                            is com.echomind.core.model.AiModelState.Downloading -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Downloading · ${st.downloadedMb}/${st.totalMb} MB",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    TextButton(onClick = viewModel::cancelAiModelDownload) {
                                        Text("Cancel")
                                    }
                                }
                                androidx.compose.material3.LinearProgressIndicator(
                                    progress = { st.progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            com.echomind.core.model.AiModelState.Loading -> {
                                Text(
                                    text = "Preparing AI model…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                androidx.compose.material3.LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            is com.echomind.core.model.AiModelState.Ready -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "AI Active (Offline)",
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = "${st.modelName} · ${st.sizeMb} MB",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(onClick = viewModel::deleteAiModel) {
                                        Text("Remove", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            is com.echomind.core.model.AiModelState.Error -> {
                                Text(
                                    text = st.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                                OutlinedButton(
                                    onClick = viewModel::startAiModelDownload,
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Retry download")
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // Export / Import progress backup (for switching devices!)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Backup & Transfer",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { exportLauncher.launch("echomind-backup.json") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Export")
                    }
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Import")
                    }
                }
                backupStatus?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            TextButton(
                onClick = {
                    viewModel.resetAllData()
                    onDismiss()
                }
            ) {
                Text("Reset all local progress", color = MaterialTheme.colorScheme.error)
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingToggleRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}
