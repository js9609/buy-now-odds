package com.js9609.buynowodds.data

import org.json.JSONObject
import java.io.File

data class GeminiModelOption(
    val id: String,
    val label: String,
    val note: String,
)

object GeminiModels {
    const val DEFAULT_MODEL = "gemini-3.5-flash-lite"

    val presets: List<GeminiModelOption> = listOf(
        GeminiModelOption("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite", "추천 · 가장 빠르고 무료/저비용 친화적"),
        GeminiModelOption("gemini-helium", "Gemini Helium", "범용 기본 · 빠른 속도와 높은 지능"),
        GeminiModelOption("gemini-3.8-flash", "Gemini 3.8 Flash", "균형형 Flash 모델"),
        GeminiModelOption("gemini-4-neon", "Gemini 4 Neon", "고성능 추론 분석"),
        GeminiModelOption("gemini-4-carbon", "Gemini 4 Carbon", "최상위 심층 분석"),
    )

    fun labelFor(modelId: String): String =
        presets.firstOrNull { it.id == modelId }?.label ?: modelId
}

data class GeminiSettings(
    val apiKey: String = "",
    val model: String = GeminiModels.DEFAULT_MODEL,
) {
    val hasApiKey: Boolean get() = apiKey.trim().isNotEmpty()

    /** 화면 표시용 마스킹 문자열(키 전체가 캐주얼하게 노출되지 않도록 보호). */
    fun maskedKey(): String {
        val k = apiKey.trim()
        if (k.isEmpty()) return ""
        return if (k.length <= 8) "••••"
        else "${k.take(4)}••••••••${k.takeLast(4)}"
    }
}

/**
 * 사용자의 Gemini API 키(BYOK)와 모델 설정을 앱 내부 전용 파일에 원자 교체 방식으로 저장한다.
 * 외부 공유·로그에 API 키를 절대 노출하지 않는다.
 */
class GeminiSettingsStore(private val file: File) {
    private val lock = Any()

    fun load(): GeminiSettings = synchronized(lock) {
        if (!file.exists()) return@synchronized GeminiSettings()
        runCatching {
            val obj = JSONObject(file.readText(Charsets.UTF_8))
            val key = if (obj.isNull("apiKey")) "" else obj.optString("apiKey", "").trim()
            val model = if (obj.isNull("model")) GeminiModels.DEFAULT_MODEL
            else obj.optString("model", GeminiModels.DEFAULT_MODEL).trim().ifBlank { GeminiModels.DEFAULT_MODEL }
            GeminiSettings(apiKey = key, model = model)
        }.getOrDefault(GeminiSettings())
    }

    fun save(settings: GeminiSettings): GeminiSettings = synchronized(lock) {
        val clean = GeminiSettings(
            apiKey = settings.apiKey.trim(),
            model = settings.model.trim().ifBlank { GeminiModels.DEFAULT_MODEL },
        )
        runCatching {
            val parent = file.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            val tmp = File.createTempFile("gemini_settings_", ".tmp", parent ?: File("."))
            try {
                val obj = JSONObject().apply {
                    put("apiKey", clean.apiKey)
                    put("model", clean.model)
                }
                tmp.writeText(obj.toString(), Charsets.UTF_8)
                // 소유자 전용 파일 권한 설정 시도
                runCatching {
                    tmp.setReadable(false, false)
                    tmp.setReadable(true, true)
                    tmp.setWritable(false, false)
                    tmp.setWritable(true, true)
                }
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            } catch (t: Throwable) {
                tmp.delete()
                throw t
            }
        }
        clean
    }
}
