package com.medlenssafe.util

import com.medlenssafe.model.ExtractedMedicineInfo
import java.util.Locale

object MedicineTextParser {

    private val dosageRegex = Regex(
        pattern = "\\b\\d+(?:[.,]\\d+)?\\s?(?:mg|g|mcg|µg|ug|ml|mL|mg/ml|mg\\/ml|iu|ui|%)\\b",
        option = RegexOption.IGNORE_CASE,
    )

    private val expiryRegex = Regex(
        pattern = "(?:(?:exp|validade|val|use before|best before)[:\\s-]*)?(\\b(?:0[1-9]|1[0-2])[\\/.-]\\d{2,4}\\b|\\b(?:0[1-9]|[12]\\d|3[01])[\\/.-](?:0[1-9]|1[0-2])[\\/.-]\\d{2,4}\\b)",
        option = RegexOption.IGNORE_CASE,
    )

    private val ignoreTokens = listOf(
        "lote", "lot", "batch", "exp", "valid", "validade", "mfd", "fabricado", "composição",
        "composto", "ingredientes", "peso", "net", "caps", "cáps", "tablets", "comprimidos",
        "face", "frente", "verso", "lateral", "topo", "fundo", "embalagem",
    )

    private val instructionTokens = listOf(
        "tomar", "uso", "oral", "via", "agite", "manter", "conservar", "aplicar", "dose", "adultos",
        "crianças", "não exceder", "não utilizar", "fora do alcance", "posologia", "warning", "caution",
        "doctor", "pharmacist", "storage", "store", "keep out",
    )

    fun parse(rawText: String): ExtractedMedicineInfo {
        val normalized = rawText.trim()
        if (normalized.isBlank()) {
            return ExtractedMedicineInfo(rawText = "")
        }

        val lines = normalized
            .lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

        val dosage = dosageRegex.find(normalized)?.value.orEmpty()
        val expiry = expiryRegex.find(normalized)?.groupValues?.getOrNull(1).orEmpty()

        val nameCandidate = lines
            .map { it to scoreMedicineNameCandidate(it, dosage) }
            .sortedByDescending { it.second }
            .firstOrNull()
            ?.takeIf { it.second > 0 }
            ?.first
            .orEmpty()
            .cleanMedicineName()

        val instructions = lines
            .filter { line ->
                val lower = line.lowercase(Locale.ROOT)
                instructionTokens.any { token -> lower.contains(token) }
            }
            .take(6)

        val confidence = listOf(
            nameCandidate.isNotBlank(),
            dosage.isNotBlank(),
            expiry.isNotBlank(),
            instructions.isNotEmpty() || normalized.length > 30,
        ).count { it } / 4f

        return ExtractedMedicineInfo(
            medicineName = nameCandidate,
            dosage = dosage,
            expiry = expiry,
            instructions = instructions,
            rawText = normalized,
            confidenceScore = confidence,
        )
    }

    private fun scoreMedicineNameCandidate(line: String, dosage: String): Int {
        val lower = line.lowercase(Locale.ROOT)
        var score = 0

        if (line.length in 4..38) score += 2
        if (line.any { it.isLetter() }) score += 2
        if (line.count { it.isUpperCase() } >= (line.count { it.isLetter() } * 0.45f)) score += 2
        if (line.contains(dosage, ignoreCase = true).not()) score += 1
        if (ignoreTokens.none { token -> lower.contains(token) }) score += 3
        if (line.any { it.isDigit() }) score -= 1
        if (line.length > 40) score -= 2
        if (line.contains(Regex("^[A-Z][A-Za-zÀ-ÿ0-9 -]{2,35}$"))) score += 1

        return score
    }

    private fun String.cleanMedicineName(): String {
        return replace(Regex("\\s+"), " ")
            .replace(Regex("^(Frente|Verso|Lateral esquerda|Lateral direita|Topo|Fundo):\\s*", RegexOption.IGNORE_CASE), "")
            .trim()
    }
}
