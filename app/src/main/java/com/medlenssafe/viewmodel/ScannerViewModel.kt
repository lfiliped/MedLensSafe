package com.medlenssafe.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.medlenssafe.data.HistoryRepository
import com.medlenssafe.data.MedicineKnowledgeRepository
import com.medlenssafe.data.PreferencesRepository
import com.medlenssafe.model.AiAnalysisState
import com.medlenssafe.model.EnrichmentState
import com.medlenssafe.model.ExtractedMedicineInfo
import com.medlenssafe.model.PackageSide
import com.medlenssafe.model.ScanHistoryItem
import com.medlenssafe.model.ScannerUiState
import com.medlenssafe.model.SensorSnapshot
import com.medlenssafe.model.SideCapture
import com.medlenssafe.model.TextBlockUi
import com.medlenssafe.sensors.DeviceSensorManager
import com.medlenssafe.util.MedicineTextParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ScannerViewModel(application: Application) : AndroidViewModel(application) {

    private val sensorManager = DeviceSensorManager(application.applicationContext)
    private val historyRepository = HistoryRepository(application.applicationContext)
    private val preferencesRepository = PreferencesRepository(application.applicationContext)
    private val medicineKnowledgeRepository = MedicineKnowledgeRepository()

    private val _uiState = MutableStateFlow(ScannerUiState())
    val uiState: StateFlow<ScannerUiState> = _uiState.asStateFlow()

    init {
        observeSensors()
        loadHistory()
        loadPreferences()
    }

    fun startSensorMonitoring() {
        sensorManager.start()
    }

    fun stopSensorMonitoring() {
        sensorManager.stop()
    }

    fun onLiveRecognition(text: String, blocks: List<TextBlockUi>) {
        val current = _uiState.value
        _uiState.value = current.copy(
            liveText = text,
            textBlocks = blocks,
            guidanceMessage = buildGuidance(
                parsed = current.extractedInfo,
                sensor = current.sensorSnapshot,
                hasText = blocks.isNotEmpty() || text.isNotBlank() || current.sideCaptures.isNotEmpty(),
                currentSide = current.currentSide,
                sideCount = current.sideCaptures.size,
            ),
        )
    }

    fun onTorchChanged(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(torchEnabled = enabled)
    }

    fun onCaptureStarted() {
        _uiState.value = _uiState.value.copy(isCaptureInProgress = true)
    }

    fun onSideCaptured(capturedText: String) {
        val current = _uiState.value
        val cleanedText = capturedText.ifBlank { current.liveText }.trim()
        if (cleanedText.isBlank()) {
            _uiState.value = current.copy(
                isCaptureInProgress = false,
                snackbarMessage = "Não foi detetado texto suficiente nesta face.",
            )
            return
        }

        completeCurrentSide(capturedText = cleanedText, skipped = false)
    }

    fun skipCurrentSide() {
        completeCurrentSide(capturedText = "", skipped = true)
    }

    fun resetSession() {
        val current = _uiState.value
        _uiState.value = current.copy(
            liveText = "",
            textBlocks = emptyList(),
            extractedInfo = ExtractedMedicineInfo(),
            sideCaptures = emptyList(),
            currentSideIndex = 0,
            enrichmentState = EnrichmentState(),
            aiState = current.aiState.copy(aiSummary = "", errorMessage = null, isLoading = false),
            guidanceMessage = buildGuidance(
                parsed = ExtractedMedicineInfo(),
                sensor = current.sensorSnapshot,
                hasText = false,
                currentSide = PackageSide.FRONT,
                sideCount = 0,
            ),
            snackbarMessage = "Sessão reiniciada.",
        )
    }

    private fun completeCurrentSide(capturedText: String, skipped: Boolean) {
        val current = _uiState.value
        val completedCapture = SideCapture(
            side = current.currentSide,
            text = capturedText.trim(),
        )
        val updatedCaptures = current.sideCaptures
            .filterNot { it.side == current.currentSide } + completedCapture
        val orderedCaptures = PackageSide.entries.mapNotNull { side -> updatedCaptures.firstOrNull { it.side == side } }
        val mergedText = orderedCaptures
            .filter { it.text.isNotBlank() }
            .joinToString("\n\n") { "${it.side.label}:\n${it.text}" }
        val isCompleted = orderedCaptures.size == PackageSide.entries.size
        val nextIndex = if (isCompleted) current.currentSideIndex else findNextSideIndex(orderedCaptures.map { it.side }, current.currentSideIndex)
        val resetInfo = ExtractedMedicineInfo(rawText = mergedText)
        val nextSide = PackageSide.entries.getOrElse(nextIndex) { PackageSide.entries.last() }

        _uiState.value = current.copy(
            sideCaptures = orderedCaptures,
            extractedInfo = resetInfo,
            currentSideIndex = nextIndex,
            isCaptureInProgress = false,
            enrichmentState = EnrichmentState(),
            aiState = current.aiState.copy(aiSummary = "", errorMessage = null, isLoading = false),
            guidanceMessage = buildGuidance(
                parsed = resetInfo,
                sensor = current.sensorSnapshot,
                hasText = orderedCaptures.any { it.text.isNotBlank() },
                currentSide = nextSide,
                sideCount = orderedCaptures.size,
            ),
            snackbarMessage = when {
                isCompleted -> "Todas as faces estão concluídas. A análise vai começar automaticamente."
                skipped -> "Face '${completedCapture.side.label}' marcada como concluída. Segue para '${nextSide.label}'."
                else -> "Face '${completedCapture.side.label}' captada. Segue para '${nextSide.label}'."
            },
        )

        if (isCompleted) {
            generateMedicationReport()
        }
    }

    fun onCaptureError(message: String) {
        _uiState.value = _uiState.value.copy(
            isCaptureInProgress = false,
            snackbarMessage = message,
        )
    }

    fun onAiEnabledChanged(enabled: Boolean) {
        val updated = _uiState.value.aiState.copy(enabled = enabled)
        _uiState.value = _uiState.value.copy(aiState = updated)
        persistAiState(updated)
    }

    fun onAiApiKeyChanged(value: String) {
        _uiState.value = _uiState.value.copy(
            aiState = _uiState.value.aiState.copy(apiKey = value)
        )
    }

    fun onAiModelChanged(value: String) {
        _uiState.value = _uiState.value.copy(
            aiState = _uiState.value.aiState.copy(model = value)
        )
    }

    fun saveAiConfiguration() {
        val updated = _uiState.value.aiState.copy(errorMessage = null)
        _uiState.value = _uiState.value.copy(
            aiState = updated,
            snackbarMessage = "Configuração de IA guardada neste dispositivo.",
        )
        persistAiState(updated)
    }

    fun generateMedicationReport() {
        val current = _uiState.value
        val aggregatedText = current.mergedSessionText().ifBlank { current.liveText }.trim()

        if (aggregatedText.isBlank()) {
            _uiState.value = current.copy(
                snackbarMessage = "Capta pelo menos uma face legível antes de gerar o relatório."
            )
            return
        }

        val seedInfo = MedicineTextParser.parse(aggregatedText).copy(rawText = aggregatedText)

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                extractedInfo = seedInfo,
                enrichmentState = EnrichmentState(isLoading = true),
                aiState = _uiState.value.aiState.copy(
                    aiSummary = "",
                    errorMessage = null,
                    isLoading = _uiState.value.aiState.enabled,
                ),
                snackbarMessage = null,
            )

            var analyzedInfo = seedInfo
            var aiSummary = ""
            var aiError: String? = null

            if (_uiState.value.aiState.enabled && _uiState.value.aiState.apiKey.isNotBlank()) {
                val aiResult = medicineKnowledgeRepository.analyzeMedicationText(
                    apiKey = _uiState.value.aiState.apiKey,
                    model = _uiState.value.aiState.model,
                    rawText = aggregatedText,
                )
                val aiPayload = aiResult.getOrNull()
                analyzedInfo = aiPayload?.extractedInfo?.copy(rawText = aggregatedText) ?: seedInfo
                aiSummary = aiPayload?.aiSummary.orEmpty()
                aiError = aiResult.exceptionOrNull()?.message
            } else if (_uiState.value.aiState.enabled && _uiState.value.aiState.apiKey.isBlank()) {
                aiError = "IA ativa, mas sem API key configurada."
            }

            val factualResult = if (analyzedInfo.medicineName.isNotBlank() || analyzedInfo.databaseReference.isNotBlank()) {
                medicineKnowledgeRepository.fetchMedicationReport(analyzedInfo)
            } else {
                Result.failure(IllegalStateException("A IA não conseguiu identificar uma referência suficientemente clara do medicamento para pesquisa pública."))
            }

            val baseFactualReport = factualResult.getOrNull()
            val translatedFactualReport = if (
                baseFactualReport != null &&
                _uiState.value.aiState.enabled &&
                _uiState.value.aiState.apiKey.isNotBlank()
            ) {
                medicineKnowledgeRepository.translateMedicationReport(
                    apiKey = _uiState.value.aiState.apiKey,
                    model = _uiState.value.aiState.model,
                    report = baseFactualReport,
                ).getOrNull()
            } else {
                null
            }
            val factualReport = translatedFactualReport ?: baseFactualReport
            val factualError = factualResult.exceptionOrNull()?.message
            val factualWasTranslated = translatedFactualReport != null

            val guidance = buildGuidance(
                parsed = analyzedInfo,
                sensor = _uiState.value.sensorSnapshot,
                hasText = aggregatedText.isNotBlank(),
                currentSide = _uiState.value.currentSide,
                sideCount = _uiState.value.sideCaptures.size,
            )

            _uiState.value = _uiState.value.copy(
                extractedInfo = analyzedInfo,
                enrichmentState = EnrichmentState(
                    isLoading = false,
                    report = factualReport,
                    factualError = factualError,
                ),
                aiState = _uiState.value.aiState.copy(
                    aiSummary = aiSummary,
                    errorMessage = aiError,
                    isLoading = false,
                ),
                guidanceMessage = guidance,
                snackbarMessage = when {
                    factualReport != null && aiSummary.isNotBlank() && factualWasTranslated -> "Análise da IA concluída e relatório factual traduzido para português."
                    factualReport != null && aiSummary.isNotBlank() -> "Análise da IA e relatório factual concluídos."
                    factualReport != null && factualWasTranslated -> "Relatório factual traduzido para português."
                    aiSummary.isNotBlank() -> "Análise da IA concluída."
                    factualReport != null -> "Relatório factual concluído."
                    else -> "Não foi possível completar a análise."
                },
            )

            if (factualReport != null || aiSummary.isNotBlank() || analyzedInfo.medicineName.isNotBlank() || analyzedInfo.databaseReference.isNotBlank()) {
                persistHistoryEntry()
            }
        }
    }

    fun consumeSnackbar() {
        _uiState.value = _uiState.value.copy(snackbarMessage = null)
    }

    fun clearHistory() {
        viewModelScope.launch {
            historyRepository.clear()
            _uiState.value = _uiState.value.copy(
                history = emptyList(),
                snackbarMessage = "Histórico limpo.",
            )
        }
    }

    private fun persistHistoryEntry() {
        viewModelScope.launch {
            val state = _uiState.value
            val item = ScanHistoryItem(
                medicineName = state.extractedInfo.medicineName.ifBlank { "Leitura sem nome identificado" },
                dosage = state.extractedInfo.dosage,
                expiry = state.extractedInfo.expiry,
                notes = state.guidanceMessage,
                rawText = state.mergedSessionText().ifBlank { state.extractedInfo.rawText },
                sidesCaptured = state.sideCaptures.size,
                reportSummary = buildString {
                    state.enrichmentState.report?.compactSummary()?.takeIf { it.isNotBlank() }?.let { append(it) }
                    if (state.aiState.aiSummary.isNotBlank()) {
                        if (isNotBlank()) append("\n\n")
                        append(state.aiState.aiSummary)
                    }
                },
            )
            historyRepository.append(item)
            loadHistory()
        }
    }

    private fun loadHistory() {
        viewModelScope.launch {
            val items = historyRepository.loadHistory()
            _uiState.value = _uiState.value.copy(history = items)
        }
    }

    private fun loadPreferences() {
        viewModelScope.launch {
            val aiState = preferencesRepository.loadAiState()
            _uiState.value = _uiState.value.copy(aiState = aiState)
        }
    }

    private fun persistAiState(state: AiAnalysisState) {
        viewModelScope.launch {
            preferencesRepository.saveAiState(state)
        }
    }

    private fun observeSensors() {
        viewModelScope.launch {
            sensorManager.state.collect { snapshot ->
                val current = _uiState.value
                _uiState.value = current.copy(
                    sensorSnapshot = snapshot,
                    guidanceMessage = buildGuidance(
                        parsed = current.extractedInfo,
                        sensor = snapshot,
                        hasText = current.textBlocks.isNotEmpty() || current.sideCaptures.isNotEmpty() || current.extractedInfo.rawText.isNotBlank(),
                        currentSide = current.currentSide,
                        sideCount = current.sideCaptures.size,
                    ),
                )
            }
        }
    }

    private fun buildGuidance(
        parsed: ExtractedMedicineInfo,
        sensor: SensorSnapshot,
        hasText: Boolean,
        currentSide: PackageSide,
        sideCount: Int,
    ): String {
        return when {
            sensor.lightLabel.startsWith("Pouca luz") ->
                "Iluminação insuficiente. Aproxima-te de uma zona mais iluminada ou ativa a lanterna antes de captar '${currentSide.label}'."
            sensor.stabilityScore in 0f..0.49f &&
                    !sensor.stabilityLabel.contains("indisponível", ignoreCase = true) ->
                "A mão está instável. Mantém o telemóvel mais firme para captar '${currentSide.label}' sem blur."
            (sensor.tiltDegrees ?: 0f) > 20f &&
                    !sensor.alignmentLabel.contains("indisponível", ignoreCase = true) ->
                "O telemóvel está inclinado. Tenta alinhar melhor a embalagem para melhorar o OCR."
            sideCount == 0 && !hasText ->
                currentSide.hint
            !hasText ->
                "Tenta aproximar '${currentSide.label}' da câmara e evita reflexos."
            parsed.medicineName.isNotBlank() ->
                "Análise concluída. Medicamento provável: ${parsed.medicineName}. Revê os campos e o relatório abaixo."
            sideCount < PackageSide.entries.size ->
                "Texto guardado sem identificação automática. Continua a captar as restantes faces; no fim a análise arranca automaticamente."
            else ->
                "Texto suficiente reunido. Conclui as restantes faces para fechar a câmara e arrancar a análise automaticamente."
        }
    }

    private fun findNextSideIndex(capturedSides: List<PackageSide>, currentIndex: Int): Int {
        val ordered = PackageSide.entries
        val nextUncaptured = (currentIndex + 1..ordered.lastIndex).firstOrNull { ordered[it] !in capturedSides }
        if (nextUncaptured != null) return nextUncaptured
        return ordered.indexOfFirst { it !in capturedSides }.takeIf { it >= 0 } ?: ordered.lastIndex
    }

    override fun onCleared() {
        super.onCleared()
        sensorManager.stop()
    }
}
