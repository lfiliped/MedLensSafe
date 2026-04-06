package com.medlenssafe.data

import com.medlenssafe.model.AiMedicationAnalysisResult
import com.medlenssafe.model.ExtractedMedicineInfo
import com.medlenssafe.model.MedicationKnowledgeReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL
import java.nio.charset.StandardCharsets

class MedicineKnowledgeRepository {

    suspend fun fetchMedicationReport(info: ExtractedMedicineInfo): Result<MedicationKnowledgeReport> = withContext(Dispatchers.IO) {
        runCatching {
            val candidates = buildSearchCandidates(info)
            if (candidates.isEmpty()) {
                throw IllegalArgumentException("Não existe uma referência de medicamento suficientemente clara para pesquisar.")
            }
            candidates.firstNotNullOfOrNull { query -> fetchOpenFdaLabel(query) }
                ?: throw IllegalStateException("Não foi encontrada informação pública para '${candidates.first()}'.")
        }
    }

    suspend fun analyzeMedicationText(
        apiKey: String,
        model: String,
        rawText: String,
    ): Result<AiMedicationAnalysisResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiKey.isNotBlank()) { "É necessária uma API key para gerar a análise por IA." }
            require(rawText.isNotBlank()) { "Não existe texto OCR suficiente para analisar." }

            val endpoint = URL(
                "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=" +
                    URLEncoder.encode(apiKey, StandardCharsets.UTF_8.name())
            )

            val prompt = buildAiExtractionPrompt(rawText)
            val body = JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().apply {
                            put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                        }
                    )
                )
                put(
                    "generationConfig",
                    JSONObject().apply {
                        put("temperature", 0.1)
                        put("maxOutputTokens", 1200)
                        put("responseMimeType", "application/json")
                    }
                )
            }

            val response = performRequest(
                endpoint = endpoint,
                method = "POST",
                body = body.toString(),
                headers = mapOf("Content-Type" to "application/json"),
            )
            parseAiAnalysisResponse(response, rawText)
        }
    }


    suspend fun translateMedicationReport(
        apiKey: String,
        model: String,
        report: MedicationKnowledgeReport,
    ): Result<MedicationKnowledgeReport> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiKey.isNotBlank()) { "É necessária uma API key para traduzir o relatório factual." }
            require(report.hasContent) { "Não existe conteúdo factual suficiente para traduzir." }

            val endpoint = URL(
                "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=" +
                    URLEncoder.encode(apiKey, StandardCharsets.UTF_8.name())
            )

            val prompt = buildTranslationPrompt(report)
            val body = JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().apply {
                            put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                        }
                    )
                )
                put(
                    "generationConfig",
                    JSONObject().apply {
                        put("temperature", 0.1)
                        put("maxOutputTokens", 2200)
                        put("responseMimeType", "application/json")
                    }
                )
            }

            val response = performRequest(
                endpoint = endpoint,
                method = "POST",
                body = body.toString(),
                headers = mapOf("Content-Type" to "application/json"),
            )
            parseTranslatedMedicationReport(response, report)
        }
    }

    private fun buildSearchCandidates(info: ExtractedMedicineInfo): List<String> {
        val rawLines = info.rawText.lines().map { it.trim() }.filter { it.isNotBlank() }
        return buildList {
            add(info.databaseReference)
            addAll(expandReferenceVariants(info.databaseReference))
            add(info.medicineName)
            addAll(expandReferenceVariants(info.medicineName))
            add(normalizeDatabaseReference(info.medicineName))
            add(info.rawText.substringBefore("\n"))
            addAll(rawLines.take(3))
        }
            .map { sanitizeQuery(it) }
            .map { it.trim() }
            .filter { it.length >= 4 }
            .filterNot { looksLikeCodeOnly(it) }
            .distinct()
    }

    private fun expandReferenceVariants(value: String): List<String> {
        val normalized = normalizeDatabaseReference(value)
        if (normalized.isBlank()) return emptyList()

        val aliases = when (normalizeForComparison(normalized)) {
            "paracetamol" -> listOf("acetaminophen")
            "acetaminophen" -> listOf("paracetamol")
            else -> emptyList()
        }

        return buildList {
            add(normalized)
            normalized.substringBefore(" ").takeIf { it != normalized }?.let { add(it) }
            normalized.replace("-", " ").takeIf { it != normalized }?.let { add(it) }
            normalized.replace("-", "").takeIf { it != normalized }?.let { add(it) }
            addAll(normalized.split("/", "|", ",", ";").map { it.trim() }.filter { it.isNotBlank() })
            addAll(aliases)
        }.distinct()
    }

    private fun fetchOpenFdaLabel(query: String): MedicationKnowledgeReport? {
        val searchExpressions = buildList {
            add(buildExactSearchExpression(query))
            buildLooseSearchExpression(query)?.let { add(it) }
        }

        searchExpressions.forEach { search ->
            try {
                val url = URL(
                    "https://api.fda.gov/drug/label.json?search=" +
                        URLEncoder.encode(search, StandardCharsets.UTF_8.name()) +
                        "&limit=5"
                )
                val response = performRequest(url)
                val root = JSONObject(response)
                val results = root.optJSONArray("results") ?: return@forEach
                selectBestKnowledgeMatch(results, query)?.let { return it }
            } catch (_: Throwable) {
                // tenta a próxima variação de pesquisa
            }
        }
        return null
    }

    private fun buildExactSearchExpression(query: String): String {
        val escaped = query.replace("\"", "")
        return "openfda.brand_name:\"$escaped\" OR openfda.generic_name:\"$escaped\" OR openfda.substance_name:\"$escaped\""
    }

    private fun buildLooseSearchExpression(query: String): String? {
        val tokens = sanitizeQuery(query)
            .split(" ")
            .map { it.trim() }
            .filter { it.length >= 4 }
            .take(3)
        if (tokens.isEmpty()) return null

        val clauses = tokens.map { token ->
            "(openfda.brand_name:${token}* OR openfda.generic_name:${token}* OR openfda.substance_name:${token}*)"
        }
        return clauses.joinToString(" AND ")
    }

    private fun selectBestKnowledgeMatch(results: JSONArray, reference: String): MedicationKnowledgeReport? {
        val normalizedReference = normalizeForComparison(reference)
        var bestScore = Int.MIN_VALUE
        var bestResult: JSONObject? = null

        for (index in 0 until results.length()) {
            val candidate = results.optJSONObject(index) ?: continue
            val score = scoreKnowledgeMatch(candidate, normalizedReference)
            if (score > bestScore) {
                bestScore = score
                bestResult = candidate
            }
        }

        return if (bestScore >= 50) bestResult?.toKnowledgeReport(reference) else null
    }

    private fun scoreKnowledgeMatch(candidate: JSONObject, normalizedReference: String): Int {
        val openFda = candidate.optJSONObject("openfda") ?: JSONObject()
        val names = buildList {
            addAll(openFda.optStringArray("brand_name"))
            addAll(openFda.optStringArray("generic_name"))
            addAll(openFda.optStringArray("substance_name"))
        }

        if (names.isEmpty()) return 0
        if (normalizedReference.isBlank()) return 1

        return names.maxOf { name ->
            val normalizedName = normalizeForComparison(name)
            when {
                normalizedName == normalizedReference -> 100
                normalizedName.startsWith(normalizedReference) -> 85
                normalizedReference.startsWith(normalizedName) -> 80
                normalizedName.contains(normalizedReference) -> 70
                normalizedReference.contains(normalizedName) -> 65
                normalizedReference.split(" ").all { it.isNotBlank() && normalizedName.contains(it) } -> 50
                else -> 10
            }
        }
    }

    private fun JSONObject.toKnowledgeReport(query: String): MedicationKnowledgeReport {
        val openFda = optJSONObject("openfda") ?: JSONObject()
        return MedicationKnowledgeReport(
            queriedName = query,
            brandNames = openFda.optStringArray("brand_name"),
            genericNames = openFda.optStringArray("generic_name"),
            manufacturer = openFda.optStringArray("manufacturer_name").joinToString(),
            productType = openFda.optStringArray("product_type").joinToString(),
            route = openFda.optStringArray("route"),
            purpose = optStringArray("purpose"),
            indications = optStringArray("indications_and_usage"),
            dosageAndAdministration = optStringArray("dosage_and_administration"),
            contraindications = optStringArray("contraindications"),
            drugInteractions = optStringArray("drug_interactions"),
            patientInformation = optStringArray("information_for_patients"),
            warnings = optStringArray("warnings"),
            doNotUse = optStringArray("do_not_use"),
            askDoctor = optStringArray("ask_doctor"),
            askDoctorOrPharmacist = optStringArray("ask_doctor_or_pharmacist"),
            stopUse = optStringArray("stop_use"),
            pregnancy = optStringArray("pregnancy_or_breast_feeding"),
            adverseReactions = optStringArray("adverse_reactions"),
            storage = optStringArray("storage_and_handling"),
            ingredients = optStringArray("inactive_ingredient") + openFda.optStringArray("substance_name"),
        )
    }

    private fun buildTranslationPrompt(report: MedicationKnowledgeReport): String {
        return buildString {
            appendLine("Traduz para português de Portugal o conteúdo factual de um relatório de medicamento.")
            appendLine("Responde APENAS com JSON válido, sem markdown.")
            appendLine("Não inventes nem resumas informação. Mantém o conteúdo clínico e o sentido original.")
            appendLine("Preserva nomes comerciais, nomes genéricos, substâncias ativas, fabricante e dosagens quando já estiverem corretos.")
            appendLine("Se um campo já estiver adequado ou não precisar de tradução, podes devolvê-lo igual.")
            appendLine("Usa linguagem clara, neutra e própria para a apresentação ao utilizador final em Portugal.")
            appendLine()
            appendLine("JSON esperado:")
            appendLine("{")
            appendLine("  \"product_type\": \"\",")
            appendLine("  \"route\": [\"\"],")
            appendLine("  \"purpose\": [\"\"],")
            appendLine("  \"indications\": [\"\"],")
            appendLine("  \"dosage_and_administration\": [\"\"],")
            appendLine("  \"contraindications\": [\"\"],")
            appendLine("  \"drug_interactions\": [\"\"],")
            appendLine("  \"patient_information\": [\"\"],")
            appendLine("  \"warnings\": [\"\"],")
            appendLine("  \"do_not_use\": [\"\"],")
            appendLine("  \"ask_doctor\": [\"\"],")
            appendLine("  \"ask_doctor_or_pharmacist\": [\"\"],")
            appendLine("  \"stop_use\": [\"\"],")
            appendLine("  \"pregnancy\": [\"\"],")
            appendLine("  \"adverse_reactions\": [\"\"],")
            appendLine("  \"storage\": [\"\"],")
            appendLine("  \"ingredients\": [\"\"]")
            appendLine("}")
            appendLine()
            appendLine("Conteúdo original:")
            appendLine(report.toTranslationPayload().toString(2))
        }
    }

    private fun parseTranslatedMedicationReport(response: String, original: MedicationKnowledgeReport): MedicationKnowledgeReport {
        val candidateText = JSONObject(response)
            .optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)
            ?.optString("text")?.trim()
            ?: throw IllegalStateException("A tradução da IA veio vazia.")

        val jsonText = extractJsonPayload(candidateText)
        val json = JSONObject(jsonText)

        return original.copy(
            productType = json.optString("product_type").trim().ifBlank { original.productType },
            route = json.optJSONArray("route").toStringListNormalized().ifEmpty { original.route },
            purpose = json.optJSONArray("purpose").toStringListNormalized().ifEmpty { original.purpose },
            indications = json.optJSONArray("indications").toStringListNormalized().ifEmpty { original.indications },
            dosageAndAdministration = json.optJSONArray("dosage_and_administration").toStringListNormalized().ifEmpty { original.dosageAndAdministration },
            contraindications = json.optJSONArray("contraindications").toStringListNormalized().ifEmpty { original.contraindications },
            drugInteractions = json.optJSONArray("drug_interactions").toStringListNormalized().ifEmpty { original.drugInteractions },
            patientInformation = json.optJSONArray("patient_information").toStringListNormalized().ifEmpty { original.patientInformation },
            warnings = json.optJSONArray("warnings").toStringListNormalized().ifEmpty { original.warnings },
            doNotUse = json.optJSONArray("do_not_use").toStringListNormalized().ifEmpty { original.doNotUse },
            askDoctor = json.optJSONArray("ask_doctor").toStringListNormalized().ifEmpty { original.askDoctor },
            askDoctorOrPharmacist = json.optJSONArray("ask_doctor_or_pharmacist").toStringListNormalized().ifEmpty { original.askDoctorOrPharmacist },
            stopUse = json.optJSONArray("stop_use").toStringListNormalized().ifEmpty { original.stopUse },
            pregnancy = json.optJSONArray("pregnancy").toStringListNormalized().ifEmpty { original.pregnancy },
            adverseReactions = json.optJSONArray("adverse_reactions").toStringListNormalized().ifEmpty { original.adverseReactions },
            storage = json.optJSONArray("storage").toStringListNormalized().ifEmpty { original.storage },
            ingredients = json.optJSONArray("ingredients").toStringListNormalized().ifEmpty { original.ingredients },
            source = "openFDA drug label API (conteúdo traduzido para pt-PT por IA)",
        )
    }

    private fun parseAiAnalysisResponse(response: String, rawText: String): AiMedicationAnalysisResult {
        val candidateText = JSONObject(response)
            .optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)
            ?.optString("text")?.trim()
            ?: throw IllegalStateException("A resposta da IA veio vazia.")

        val jsonText = extractJsonPayload(candidateText)
        val json = JSONObject(jsonText)

        val medicineName = json.optString("medicine_name").trim()
        val activeIngredient = json.optString("active_ingredient").trim()
        val databaseReference = resolveDatabaseReference(
            medicineName = medicineName,
            proposedReference = json.optString("database_reference").trim(),
            activeIngredient = activeIngredient,
            rawText = rawText,
        )
        val dosage = json.optString("dosage").trim()
        val expiry = json.optString("expiry").trim()

        val structuredInstructions = buildList {
            addAll(json.optJSONArray("instructions").toStringListNormalized())
            json.optString("usage").trim().takeIf { it.isNotBlank() }?.let { add("Uso habitual: $it") }
            json.optString("schedule").trim().takeIf { it.isNotBlank() }?.let { add("Frequência: $it") }
            json.optString("duration").trim().takeIf { it.isNotBlank() }?.let { add("Duração: $it") }
            json.optString("food_interaction").trim().takeIf { it.isNotBlank() }?.let { add("Alimentação: $it") }
            json.optString("storage").trim().takeIf { it.isNotBlank() }?.let { add("Conservação: $it") }
            addAll(json.optJSONArray("side_effects").toStringListNormalized().map { "Efeito secundário: $it" })
            addAll(json.optJSONArray("warnings").toStringListNormalized().map { "Aviso: $it" })
            addAll(json.optJSONArray("avoid").toStringListNormalized().map { "Evitar: $it" })
        }.distinct()

        val extractedInfo = ExtractedMedicineInfo(
            medicineName = medicineName,
            databaseReference = databaseReference,
            dosage = dosage,
            expiry = expiry,
            instructions = structuredInstructions,
            rawText = rawText.trim(),
            confidenceScore = when {
                medicineName.isNotBlank() && dosage.isNotBlank() -> 0.95f
                medicineName.isNotBlank() || databaseReference.isNotBlank() -> 0.8f
                else -> 0.55f
            },
        )

        val summary = json.optString("summary").trim().ifBlank {
            buildFallbackSummary(json, extractedInfo)
        }

        return AiMedicationAnalysisResult(extractedInfo = extractedInfo, aiSummary = summary)
    }

    private fun buildAiExtractionPrompt(rawText: String): String {
        return buildString {
            appendLine("Analisa o texto OCR de uma embalagem de medicamento.")
            appendLine("Responde APENAS com JSON válido, sem markdown.")
            appendLine("Não inventes dados. Quando não for possível confirmar, usa string vazia ou array vazio.")
            appendLine("O campo 'database_reference' deve conter a melhor referência limpa para pesquisa em bases de dados públicas.")
            appendLine("Se reconheces a substância ativa ou o nome genérico internacional, usa-o em 'database_reference'. Caso contrário, usa o nome comercial principal.")
            appendLine("NUNCA uses categorias genéricas de produto como toothpaste, mouthwash, cream, gel, shampoo, supplement, cosmetic, soap ou semelhantes.")
            appendLine("Prefere um nome de medicamento claro, sem dosagem, sem lote, sem validade e sem texto extra da embalagem.")
            appendLine()
            appendLine("O campo 'summary' deve ser em português de Portugal, claro e útil para o paciente. Deve incluir:")
            appendLine("1. O que é o medicamento e para que serve")
            appendLine("2. Substância ativa e mecanismo de ação (se identificável)")
            appendLine("3. Como tomar: via de administração, posologia habitual")
            appendLine("4. Efeitos secundários mais comuns")
            appendLine("5. Quando NÃO tomar (contraindicações)")
            appendLine("6. Interações importantes (com outros medicamentos, alimentos ou álcool)")
            appendLine("7. Precauções especiais (condução, gravidez, idosos, crianças)")
            appendLine("8. Como conservar")
            appendLine("9. Aviso final de que não substitui profissional de saúde")
            appendLine()
            appendLine("JSON esperado:")
            appendLine("{")
            appendLine("  \"medicine_name\": \"\",")
            appendLine("  \"database_reference\": \"\",")
            appendLine("  \"active_ingredient\": \"\",")
            appendLine("  \"dosage\": \"\",")
            appendLine("  \"expiry\": \"\",")
            appendLine("  \"instructions\": [\"\"],")
            appendLine("  \"usage\": \"\",")
            appendLine("  \"schedule\": \"\",")
            appendLine("  \"duration\": \"\",")
            appendLine("  \"food_interaction\": \"\",")
            appendLine("  \"storage\": \"\",")
            appendLine("  \"side_effects\": [\"\"],")
            appendLine("  \"warnings\": [\"\"],")
            appendLine("  \"avoid\": [\"\"],")
            appendLine("  \"confidence_note\": \"\",")
            appendLine("  \"summary\": \"\"")
            appendLine("}")
            appendLine()
            appendLine("OCR bruto da embalagem:")
            appendLine(rawText)
        }
    }

    private fun buildFallbackSummary(json: JSONObject, info: ExtractedMedicineInfo): String {
        return buildString {
            appendLine("Medicamento: ${info.medicineName.ifBlank { "Não confirmado" }}")
            info.databaseReference.takeIf { it.isNotBlank() }?.let { appendLine("Referência pública: $it") }
            appendLine("Dosagem: ${info.dosage.ifBlank { "Não confirmada" }}")
            appendLine("Validade: ${info.expiry.ifBlank { "Não confirmada" }}")
            appendLine()
            json.optString("usage").trim().takeIf { it.isNotBlank() }?.let { appendLine("Para que serve: $it") }
            json.optJSONArray("instructions").toStringListNormalized().takeIf { it.isNotEmpty() }?.let {
                appendLine("Como tomar: ${it.joinToString(" | ")}")
            }
            json.optString("schedule").trim().takeIf { it.isNotBlank() }?.let { appendLine("Frequência: $it") }
            json.optString("food_interaction").trim().takeIf { it.isNotBlank() }?.let { appendLine("Alimentação: $it") }
            json.optString("storage").trim().takeIf { it.isNotBlank() }?.let { appendLine("Conservação: $it") }
            json.optJSONArray("side_effects").toStringListNormalized().takeIf { it.isNotEmpty() }?.let {
                appendLine("Efeitos secundários: ${it.joinToString(" | ")}")
            }
            json.optJSONArray("warnings").toStringListNormalized().takeIf { it.isNotEmpty() }?.let {
                appendLine("Advertências: ${it.joinToString(" | ")}")
            }
            json.optJSONArray("avoid").toStringListNormalized().takeIf { it.isNotEmpty() }?.let {
                appendLine("Evitar: ${it.joinToString(" | ")}")
            }
            appendLine()
            append("Esta informação não substitui o folheto informativo nem o profissional de saúde.")
        }.trim()
    }

    private fun MedicationKnowledgeReport.toTranslationPayload(): JSONObject {
        return JSONObject().apply {
            put("queried_name", queriedName)
            put("brand_names", JSONArray(brandNames))
            put("generic_names", JSONArray(genericNames))
            put("manufacturer", manufacturer)
            put("product_type", productType)
            put("route", JSONArray(route))
            put("purpose", JSONArray(purpose))
            put("indications", JSONArray(indications))
            put("dosage_and_administration", JSONArray(dosageAndAdministration))
            put("contraindications", JSONArray(contraindications))
            put("drug_interactions", JSONArray(drugInteractions))
            put("patient_information", JSONArray(patientInformation))
            put("warnings", JSONArray(warnings))
            put("do_not_use", JSONArray(doNotUse))
            put("ask_doctor", JSONArray(askDoctor))
            put("ask_doctor_or_pharmacist", JSONArray(askDoctorOrPharmacist))
            put("stop_use", JSONArray(stopUse))
            put("pregnancy", JSONArray(pregnancy))
            put("adverse_reactions", JSONArray(adverseReactions))
            put("storage", JSONArray(storage))
            put("ingredients", JSONArray(ingredients))
            put("source", source)
        }
    }

    private fun extractJsonPayload(candidateText: String): String {
        val cleaned = candidateText.trim()
        if (cleaned.startsWith("{") && cleaned.endsWith("}")) return cleaned
        val fenceMatch = Regex("```(?:json)?\\s*(\\{.*})\\s*```", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .find(cleaned)?.groupValues?.getOrNull(1)
        if (!fenceMatch.isNullOrBlank()) return fenceMatch.trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start >= 0 && end > start) return cleaned.substring(start, end + 1).trim()
        throw IllegalStateException("A resposta da IA não veio em JSON válido.")
    }

    private fun JSONObject.optStringArray(key: String): List<String> {
        return optJSONArray(key).toStringListNormalized()
            .map { it.replace("\n", " ").replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    private fun JSONArray?.toStringListNormalized(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (index in 0 until length()) {
                val value = optString(index).orEmpty().trim()
                if (value.isNotBlank()) add(value)
            }
        }
    }

    private fun resolveDatabaseReference(
        medicineName: String,
        proposedReference: String,
        activeIngredient: String,
        rawText: String,
    ): String {
        val candidates = listOf(
            activeIngredient,
            proposedReference,
            medicineName,
            rawText.lineSequence().map { it.trim() }.firstOrNull().orEmpty(),
        ).map { normalizeDatabaseReference(it) }

        return candidates.firstOrNull { candidate ->
            candidate.length >= 4 && !isGenericProductCategory(candidate)
        }.orEmpty()
    }

    private fun isGenericProductCategory(value: String): Boolean {
        val normalized = normalizeForComparison(value)
        if (normalized.isBlank()) return true
        return normalized in setOf(
            "toothpaste", "mouthwash", "cream", "gel", "shampoo", "soap", "cosmetic", "supplement",
            "vitamin", "capsules", "tablets", "comprimidos", "capsulas", "pomada", "xarope"
        )
    }

    private fun normalizeDatabaseReference(value: String): String {
        return sanitizeQuery(value)
            .replace(Regex("\\b\\d+(?:[.,]\\d+)?\\s?(?:mg|g|mcg|µg|ug|ml|mL|mg/ml|mg\\/ml|iu|ui|%)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\b(?:lote|lot|batch|exp|validade|val|use before|best before)\\b.*$", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun normalizeForComparison(value: String): String {
        return normalizeDatabaseReference(value)
            .lowercase()
            .replace(Regex("[^a-zà-ÿ0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun sanitizeQuery(value: String): String {
        return value.replace(Regex("[^A-Za-zÀ-ÿ0-9 .,+/-]"), " ").replace(Regex("\\s+"), " ").trim()
    }

    private fun looksLikeCodeOnly(value: String): Boolean {
        val compact = value.replace(" ", "")
        val letters = compact.count { it.isLetter() }
        val digits = compact.count { it.isDigit() }
        return digits > letters && digits >= 4
    }

    private fun performRequest(
        endpoint: URL,
        method: String = "GET",
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): String {
        val connection = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10000
            readTimeout = 20000
            doInput = true
            headers.forEach { (key, value) -> setRequestProperty(key, value) }
            if (body != null) {
                doOutput = true
                outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            }
        }
        val statusCode = connection.responseCode
        val stream = if (statusCode in 200..299) connection.inputStream else (connection.errorStream ?: connection.inputStream)
        val payload = BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { it.readText() }
        connection.disconnect()
        if (statusCode !in 200..299) throw IllegalStateException("Falha HTTP $statusCode: ${payload.take(700)}")
        return payload
    }
}
