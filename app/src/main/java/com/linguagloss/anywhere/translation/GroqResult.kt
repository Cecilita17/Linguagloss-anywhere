package com.linguagloss.anywhere.translation

import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.Translated
import org.json.JSONObject

internal enum class GroqError(val label: String) {
    KEY("Falta una clave de Groq accesible"),
    BUDGET("El presupuesto mensual no alcanza para esta solicitud"),
    DISABLED("Groq no está autorizado para esta solicitud"),
    AUTH("Groq rechazó la clave"),
    FORBIDDEN("La clave no tiene acceso al modelo o proyecto"),
    RATE("Groq limitó temporalmente las solicitudes"),
    SERVER("Groq tiene un error temporal"),
    HTTP("Groq rechazó la solicitud"),
    NETWORK("No se pudo contactar a Groq"),
    TRUNCATED("Groq agotó los tokens o devolvió una respuesta incompleta"),
    INVALID("Groq devolvió una respuesta con formato inesperado"),
    TOO_LONG("El mensaje supera el máximo de 16.000 caracteres para Groq"),
    PRIVATE("Mensaje excluido por privacidad o por falta de texto directo"),
}

internal data class GroqReport(
    val model: GroqModel,
    val error: GroqError? = null,
    val http: Int? = null,
    val elapsedMs: Long = 0,
    val input: Long = 0,
    val output: Long = 0,
    val at: Long = System.currentTimeMillis(),
) {
    val costMicros get() = model.price(input, output)
}

internal data class GroqBatch(
    val translations: Map<Int, Translated> = emptyMap(),
    val report: GroqReport,
)

internal class GroqRejected(val reason: GroqError) : Exception()

internal fun selectTranslation(
    remoteEnabled: Boolean, fallbackEnabled: Boolean,
    local: Translated?, remote: Translated?, error: GroqError?,
): Translated? = when {
    !remoteEnabled -> local
    remote != null -> remote
    fallbackEnabled && error != null -> local?.copy(fallbackReason = error.label)
    else -> null
}

internal object GroqProtocol {
    const val PROMPT_VERSION = 2
    const val MAX_INPUT = 16_000
    private val ISO_LANGUAGE = Regex("[a-zA-Z]{2}")

    fun error(code: Int): GroqError? = when (code) {
        in 200..299 -> null
        401 -> GroqError.AUTH
        403 -> GroqError.FORBIDDEN
        429 -> GroqError.RATE
        in 500..599 -> GroqError.SERVER
        else -> GroqError.HTTP
    }

    fun parse(body: JSONObject?, messages: List<GroqMessage>, target: Lang, report: GroqReport): GroqBatch {
        val choice = body?.optJSONArray("choices")?.optJSONObject(0)
        val stop = choice?.optString("finish_reason")
        if (stop == "length") return GroqBatch(report = report.copy(error = GroqError.TRUNCATED))
        if (stop != "stop") return GroqBatch(report = report.copy(error = GroqError.INVALID))
        val content = choice?.optJSONObject("message")?.optString("content").orEmpty()
        val results = runCatching { JSONObject(content).getJSONArray("results") }.getOrNull()
            ?: return GroqBatch(report = report.copy(error = GroqError.INVALID))
        val out = mutableMapOf<Int, Translated>()
        val duplicate = mutableSetOf<Int>()
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val id = item.opt("id") as? Int ?: continue
            val original = messages.getOrNull(id)?.text ?: continue
            if (!duplicate.add(id)) { out.remove(id); continue }
            val code = item.opt("source") as? String ?: continue
            if (!code.matches(ISO_LANGUAGE)) continue
            val lang = Lang.fromCode(code.lowercase())
            val translated = item.opt("target") as? String ?: continue
            val spanish = item.opt("spanish") as? String ?: continue
            if (translated.isBlank() || spanish.isBlank()) continue
            out[id] = Translated(if (lang == target) original else translated.trim(),
                if (lang == Lang.SPANISH) original else spanish.trim(), lang, spanishDone = true,
                model = report.model.id)
        }
        return GroqBatch(out, report.copy(error = if (out.size == messages.size) null else GroqError.INVALID))
    }

    fun join(parts: List<String>, translations: List<String>, target: Lang): String = buildString {
        translations.forEachIndexed { index, text ->
            if (index > 0) {
                val boundary = parts[index - 1].takeLastWhile { it.isWhitespace() } +
                    parts[index].takeWhile { it.isWhitespace() }
                if ('\n' in boundary) append(boundary.trim { it != '\n' })
                else if (target != Lang.CHINESE) append(' ')
            }
            append(text.trim())
        }
    }

    /** Preserve paragraph boundaries, and prefer sentences or whitespace within oversized paragraphs. */
    fun chunks(text: String, limit: Int = 1000): List<String> {
        if (text.length <= limit) return listOf(text)
        val parts = mutableListOf<String>()
        var start = 0
        while (text.length - start > limit) {
            val end = start + limit
            val floor = start + limit / 2
            val paragraph = text.lastIndexOf('\n', end - 1).takeIf { it >= floor }
            val sentence = (end - 1 downTo floor).firstOrNull { text[it] in ".?!。？！" }
            val space = (end - 1 downTo floor).firstOrNull { text[it].isWhitespace() }
            var split = (paragraph ?: sentence ?: space ?: (end - 1)) + 1
            if (Character.isHighSurrogate(text[split - 1])) split--
            parts += text.substring(start, split)
            start = split
        }
        parts += text.substring(start)
        return parts
    }
}
