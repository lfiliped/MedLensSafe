package com.medlenssafe.data

import android.content.Context
import com.medlenssafe.model.ScanHistoryItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class HistoryRepository(context: Context) {

    private val appContext = context.applicationContext
    private val mutex = Mutex()
    private val file: File by lazy { File(appContext.filesDir, "medlens_history.json") }

    suspend fun loadHistory(): List<ScanHistoryItem> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!file.exists()) return@withLock emptyList()
            val raw = runCatching { file.readText() }.getOrElse { return@withLock emptyList() }
            parseJson(raw)
        }
    }

    suspend fun append(item: ScanHistoryItem) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = if (file.exists()) parseJson(runCatching { file.readText() }.getOrElse { "[]" }) else emptyList()
            val updated = (listOf(item) + current).take(50)
            writeJson(updated)
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (file.exists()) {
                file.writeText("[]")
            }
        }
    }

    private fun writeJson(items: List<ScanHistoryItem>) {
        val array = JSONArray()
        items.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("timestamp", item.timestamp)
                    put("medicineName", item.medicineName)
                    put("dosage", item.dosage)
                    put("expiry", item.expiry)
                    put("notes", item.notes)
                    put("rawText", item.rawText)
                    put("sidesCaptured", item.sidesCaptured)
                    put("reportSummary", item.reportSummary)
                }
            )
        }
        file.writeText(array.toString())
    }

    private fun parseJson(content: String): List<ScanHistoryItem> {
        return runCatching {
            val array = JSONArray(content)
            buildList {
                for (index in 0 until array.length()) {
                    val obj = array.getJSONObject(index)
                    add(
                        ScanHistoryItem(
                            id = obj.optString("id"),
                            timestamp = obj.optLong("timestamp"),
                            medicineName = obj.optString("medicineName"),
                            dosage = obj.optString("dosage"),
                            expiry = obj.optString("expiry"),
                            notes = obj.optString("notes"),
                            rawText = obj.optString("rawText"),
                            sidesCaptured = obj.optInt("sidesCaptured", 0),
                            reportSummary = obj.optString("reportSummary"),
                        )
                    )
                }
            }
        }.getOrElse { emptyList() }
    }
}
