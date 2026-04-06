package com.medlenssafe.data

import android.content.Context
import com.medlenssafe.model.AiAnalysisState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PreferencesRepository(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("medlens_prefs", Context.MODE_PRIVATE)

    suspend fun loadAiState(): AiAnalysisState = withContext(Dispatchers.IO) {
        AiAnalysisState(
            enabled = prefs.getBoolean(KEY_AI_ENABLED, DEFAULT_ENABLED),
            apiKey = prefs.getString(KEY_AI_API_KEY, DEFAULT_API_KEY).orEmpty(),
            model = prefs.getString(KEY_AI_MODEL, DEFAULT_MODEL).orEmpty().ifBlank { DEFAULT_MODEL },
        )
    }

    suspend fun saveAiState(state: AiAnalysisState) = withContext(Dispatchers.IO) {
        prefs.edit()
            .putBoolean(KEY_AI_ENABLED, state.enabled)
            .putString(KEY_AI_API_KEY, state.apiKey)
            .putString(KEY_AI_MODEL, state.model)
            .apply()
    }

    private companion object {
        const val KEY_AI_ENABLED = "ai_enabled"
        const val KEY_AI_API_KEY = "ai_api_key"
        const val KEY_AI_MODEL = "ai_model"
        const val DEFAULT_ENABLED = true
        const val DEFAULT_API_KEY = "AIzaSyA5npVrNoF3xwukv6anhK5Dg4Ah8rj1B1k"
        const val DEFAULT_MODEL = "gemini-3.1-flash-lite-preview"
    }
}