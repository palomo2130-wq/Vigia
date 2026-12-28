package com.henry.vigia

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class Ajustes(val streamUrl: String = "", val serverUrl: String = "http://192.168.1.100:8765")

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("vigia", Context.MODE_PRIVATE)
    private val dao = AppDatabase.get(app).personaDao()

    val personas = dao.todas().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    var ajustes by mutableStateOf(
        Ajustes(prefs.getString("streamUrl", "") ?: "", prefs.getString("serverUrl", "http://192.168.1.100:8765") ?: "http://192.168.1.100:8765")
    )
        private set

    fun guardarAjustes(stream: String, server: String) {
        ajustes = Ajustes(stream.trim(), server.trim())
        prefs.edit().putString("streamUrl", ajustes.streamUrl).putString("serverUrl", ajustes.serverUrl).apply()
    }

    suspend fun registrar(nombre: String, embedding: FloatArray): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching { dao.insertar(Persona(nombre = nombre.trim(), embedding = embedding)) }.map { Unit }
        }

    fun borrar(persona: Persona) = viewModelScope.launch(Dispatchers.IO) { dao.borrar(persona) }
    fun borrarTodas() = viewModelScope.launch(Dispatchers.IO) { dao.borrarTodas() }

    /** Exporta las plantillas al servidor local del PC (solo en tu WiFi, nunca a Internet). */
    suspend fun sincronizarConServidor(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val json = org.json.JSONArray().apply {
                for (p in personas.value) {
                    put(org.json.JSONObject().apply {
                        put("nombre", p.nombre)
                        put("embedding", org.json.JSONArray(p.embedding.map { it.toDouble() }))
                    })
                }
            }.toString()
            val url = java.net.URL(ajustes.serverUrl.trimEnd('/') + "/personas")
            val conn = url.openConnection() as java.net.HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 4000
            conn.readTimeout = 4000
            conn.setRequestProperty("Content-Type", "application/json")
            conn.doOutput = true
            conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            conn.responseCode
            "✅ ${personas.value.size} personas enviadas al servidor de casa"
        }
    }

    fun identificar(embedding: FloatArray, umbral: Float = 0.42f): Persona? {
        var mejor: Persona? = null
        var mejorScore = umbral
        for (p in personas.value) {
            val s = FaceEngine.cosine(embedding, p.embedding)
            if (s > mejorScore) { mejorScore = s; mejor = p }
        }
        return mejor
    }
}
