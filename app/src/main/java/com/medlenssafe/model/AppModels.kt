package com.medlenssafe.model

import android.graphics.RectF
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class SensorQuality {
    GOOD,
    WARNING,
    UNAVAILABLE,
    UNKNOWN,
}

data class TextBlockUi(
    val text: String,
    val rect: RectF,
)

enum class PackageSide(val label: String, val hint: String) {
    FRONT("Frente", "Fotografa a frente da embalagem, onde costuma estar o nome comercial."),
    BACK("Verso", "Capta o verso com composição, advertências e instruções."),
    LEFT("Lateral esquerda", "Lê a lateral com dosagem, lote ou data de validade."),
    RIGHT("Lateral direita", "Capta a outra lateral para confirmar dosagem e advertências."),
    TOP("Topo", "Analisa o topo da caixa para códigos curtos ou posologia."),
    BOTTOM("Fundo", "Capta a base, onde muitas vezes aparece lote e validade."),
}

data class SideCapture(
    val side: PackageSide,
    val text: String,
    val capturedAt: Long = System.currentTimeMillis(),
)

data class ExtractedMedicineInfo(
    val medicineName: String = "",
    val databaseReference: String = "",
    val dosage: String = "",
    val expiry: String = "",
    val instructions: List<String> = emptyList(),
    val rawText: String = "",
    val confidenceScore: Float = 0f,
) {
    val isMeaningful: Boolean
        get() = medicineName.isNotBlank() || databaseReference.isNotBlank() || dosage.isNotBlank() || expiry.isNotBlank() || rawText.isNotBlank()
}

data class AiMedicationAnalysisResult(
    val extractedInfo: ExtractedMedicineInfo = ExtractedMedicineInfo(),
    val aiSummary: String = "",
)

data class MedicationKnowledgeReport(
    val queriedName: String = "",
    val brandNames: List<String> = emptyList(),
    val genericNames: List<String> = emptyList(),
    val manufacturer: String = "",
    val productType: String = "",
    val route: List<String> = emptyList(),
    val purpose: List<String> = emptyList(),
    val indications: List<String> = emptyList(),
    val dosageAndAdministration: List<String> = emptyList(),
    val contraindications: List<String> = emptyList(),
    val drugInteractions: List<String> = emptyList(),
    val patientInformation: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val doNotUse: List<String> = emptyList(),
    val askDoctor: List<String> = emptyList(),
    val askDoctorOrPharmacist: List<String> = emptyList(),
    val stopUse: List<String> = emptyList(),
    val pregnancy: List<String> = emptyList(),
    val adverseReactions: List<String> = emptyList(),
    val storage: List<String> = emptyList(),
    val ingredients: List<String> = emptyList(),
    val source: String = "openFDA drug label API",
    val sourceUrl: String = "https://open.fda.gov/apis/drug/label/",
) {
    val hasContent: Boolean
        get() = listOf(
            brandNames,
            genericNames,
            purpose,
            indications,
            dosageAndAdministration,
            contraindications,
            drugInteractions,
            patientInformation,
            warnings,
            doNotUse,
            askDoctor,
            askDoctorOrPharmacist,
            stopUse,
            pregnancy,
            adverseReactions,
            storage,
            ingredients,
        ).any { it.isNotEmpty() } || manufacturer.isNotBlank()

    fun compactSummary(): String = buildString {
        if (brandNames.isNotEmpty()) appendLine("Nome comercial: ${brandNames.joinToString()}")
        if (genericNames.isNotEmpty()) appendLine("Nome genérico: ${genericNames.joinToString()}")
        if (manufacturer.isNotBlank()) appendLine("Fabricante: $manufacturer")
        if (purpose.isNotEmpty()) appendLine("Finalidade: ${purpose.joinToString(" | ")}")
        if (indications.isNotEmpty()) appendLine("Indicações: ${indications.take(2).joinToString(" | ")}")
        if (dosageAndAdministration.isNotEmpty()) appendLine("Como utilizar: ${dosageAndAdministration.take(2).joinToString(" | ")}")
        if (contraindications.isNotEmpty()) appendLine("Contraindicações: ${contraindications.take(2).joinToString(" | ")}")
        if (drugInteractions.isNotEmpty()) appendLine("Interações: ${drugInteractions.take(2).joinToString(" | ")}")
        if (warnings.isNotEmpty()) appendLine("Advertências: ${warnings.take(3).joinToString(" | ")}")
        if (doNotUse.isNotEmpty()) appendLine("Evitar se: ${doNotUse.take(3).joinToString(" | ")}")
        if (askDoctor.isNotEmpty()) appendLine("Consultar médico: ${askDoctor.take(3).joinToString(" | ")}")
        if (askDoctorOrPharmacist.isNotEmpty()) appendLine("Confirmar com médico/farmacêutico: ${askDoctorOrPharmacist.take(3).joinToString(" | ")}")
        if (stopUse.isNotEmpty()) appendLine("Parar utilização se: ${stopUse.take(3).joinToString(" | ")}")
        if (pregnancy.isNotEmpty()) appendLine("Gravidez/amamentação: ${pregnancy.take(2).joinToString(" | ")}")
        if (storage.isNotEmpty()) appendLine("Conservação: ${storage.take(2).joinToString(" | ")}")
    }.trim()
}

data class AiAnalysisState(
    val enabled: Boolean = true,
    val apiKey: String = "AIzaSyA5npVrNoF3xwukv6anhK5Dg4Ah8rj1B1k",
    val model: String = "gemini-3.1-flash-lite-preview",
    val aiSummary: String = "",
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
)

data class EnrichmentState(
    val isLoading: Boolean = false,
    val report: MedicationKnowledgeReport? = null,
    val factualError: String? = null,
) {
    val hasAnyContent: Boolean
        get() = report?.hasContent == true || factualError != null
}

data class SensorSnapshot(
    val lux: Float? = null,
    val lightStatus: SensorQuality = SensorQuality.UNKNOWN,
    val lightLabel: String = "Luz por avaliar",
    val stabilityScore: Float = 0f,
    val stabilityStatus: SensorQuality = SensorQuality.UNKNOWN,
    val stabilityLabel: String = "Estabilidade por avaliar",
    val tiltDegrees: Float? = null,
    val alignmentStatus: SensorQuality = SensorQuality.UNKNOWN,
    val alignmentLabel: String = "Alinhamento por avaliar",
) {
    val stabilityPercent: Int
        get() = (stabilityScore * 100f).toInt().coerceIn(0, 100)
}

data class ScanHistoryItem(
    val id: String = UUID.randomUUID().toString(),
    val timestamp: Long = System.currentTimeMillis(),
    val medicineName: String,
    val dosage: String,
    val expiry: String,
    val notes: String,
    val rawText: String,
    val sidesCaptured: Int = 0,
    val reportSummary: String = "",
) {
    val formattedDate: String
        get() = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(timestamp))
}

data class ScannerUiState(
    val liveText: String = "",
    val textBlocks: List<TextBlockUi> = emptyList(),
    val extractedInfo: ExtractedMedicineInfo = ExtractedMedicineInfo(),
    val sensorSnapshot: SensorSnapshot = SensorSnapshot(),
    val guidanceMessage: String = "Aponte a câmara à face atual da embalagem.",
    val torchEnabled: Boolean = false,
    val isCaptureInProgress: Boolean = false,
    val snackbarMessage: String? = null,
    val history: List<ScanHistoryItem> = emptyList(),
    val sideCaptures: List<SideCapture> = emptyList(),
    val currentSideIndex: Int = 0,
    val enrichmentState: EnrichmentState = EnrichmentState(),
    val aiState: AiAnalysisState = AiAnalysisState(),
) {
    val orderedSides: List<PackageSide>
        get() = PackageSide.entries

    val currentSide: PackageSide
        get() = orderedSides.getOrElse(currentSideIndex.coerceIn(0, orderedSides.lastIndex)) { PackageSide.FRONT }

    val capturedSideCount: Int
        get() = sideCaptures.size

    val allSidesCaptured: Boolean
        get() = capturedSideCount >= orderedSides.size

    val hasCollectedText: Boolean
        get() = mergedSessionText().isNotBlank() || liveText.isNotBlank() || extractedInfo.rawText.isNotBlank()

    fun mergedSessionText(): String = orderedSides.mapNotNull { side ->
        sideCaptures.firstOrNull { it.side == side }?.text?.takeIf { it.isNotBlank() }?.let { text ->
            "${side.label}:\n$text"
        }
    }.joinToString("\n\n")

    fun sharePayload(): String = buildString {
        appendLine("MedLens Safe — relatório de leitura")
        appendLine()
        appendLine("Medicamento: ${extractedInfo.medicineName.ifBlank { "Não identificado" }}")
        extractedInfo.databaseReference.takeIf { it.isNotBlank() }?.let {
            appendLine("Referência para pesquisa pública: $it")
        }
        appendLine("Dosagem: ${extractedInfo.dosage.ifBlank { "Não identificada" }}")
        appendLine("Validade: ${extractedInfo.expiry.ifBlank { "Não identificada" }}")
        appendLine("Faces concluídas: $capturedSideCount/${orderedSides.size}")
        if (extractedInfo.instructions.isNotEmpty()) {
            appendLine()
            appendLine("Observações estruturadas:")
            extractedInfo.instructions.forEach { appendLine("• $it") }
        }
        enrichmentState.report?.let { report ->
            appendLine()
            appendLine("Resumo factual (${report.source}):")
            appendLine(report.compactSummary())
        }
        if (aiState.aiSummary.isNotBlank()) {
            appendLine()
            appendLine("Síntese por IA (${aiState.model}):")
            appendLine(aiState.aiSummary)
        }
        if (mergedSessionText().isNotBlank()) {
            appendLine()
            appendLine("Texto completo lido da embalagem:")
            appendLine(mergedSessionText())
        }
        appendLine()
        appendLine("Nota: ferramenta de apoio à leitura. Confirmar sempre informação clínica e posologia na embalagem e com profissional de saúde.")
    }
}
