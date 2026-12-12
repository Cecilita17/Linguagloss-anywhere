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
    val detail: String? = null,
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
    const val PROMPT_VERSION = 4
    const val MAX_INPUT = 16_000
    private val CHAT_SHORTHAND = Regex("""(?i)\b(?:lol+|pls|plz|wtf|lmk|jaja(?:ja)*)\b""")
    private val LANGUAGE_TAG = Regex("[a-z]{2,3}(?:[-_][a-z0-9]{2,8})*")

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
        if (stop != "stop") return GroqBatch(report = report.copy(error = GroqError.INVALID,
            detail = "La respuesta no terminó normalmente"))
        val content = choice?.optJSONObject("message")?.optString("content").orEmpty()
        val results = runCatching { JSONObject(content).getJSONArray("results") }.getOrNull()
            ?: return GroqBatch(report = report.copy(error = GroqError.INVALID,
                detail = "Falta la lista JSON de traducciones"))
        val out = mutableMapOf<Int, Translated>()
        val duplicate = mutableSetOf<Int>()
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val id = item.opt("id") as? Int ?: continue
            val original = messages.getOrNull(id)?.text ?: continue
            if (!duplicate.add(id)) { out.remove(id); continue }
            val tag = (item.opt("source") as? String).orEmpty().trim().lowercase()
            val lang = if (tag.matches(LANGUAGE_TAG)) Lang.fromCode(tag.substringBefore('-').substringBefore('_'))
                else null
            val translated = (item.opt("target") as? String)?.trim().orEmpty()
            val spanish = (item.opt("spanish") as? String)?.trim()?.takeIf { it.isNotEmpty() }
            val copiedMandarinShorthand = target == Lang.CHINESE &&
                !com.linguagloss.anywhere.core.PinyinConverter.containsHan(original) &&
                CHAT_SHORTHAND.containsMatchIn(original)
            val detected = if (copiedMandarinShorthand && lang == target) null else lang
            val output = if (detected == target) original else translated
            if (copiedMandarinShorthand && !com.linguagloss.anywhere.core.PinyinConverter.containsHan(output)) continue
            if (output.isBlank()) continue
            val spanishLayer = when {
                lang == Lang.SPANISH -> original
                target == Lang.SPANISH -> output
                else -> spanish
            }
            out[id] = Translated(output, spanishLayer,
                detected, spanishDone = spanishLayer != null,
                model = report.model.id)
        }
        return GroqBatch(out, if (out.size == messages.size) report else report.copy(
            error = GroqError.INVALID, detail = "${messages.size - out.size} de ${messages.size} mensajes sin resultado válido",
        ))
    }

    suspend fun recover(
        messages: List<GroqMessage>, send: suspend (List<GroqMessage>) -> GroqBatch,
    ): GroqBatch {
        val first = send(messages)
        if (first.report.error !in setOf(GroqError.INVALID, GroqError.TRUNCATED)) return first
        val missing = messages.indices.filterNot(first.translations::containsKey)
        if (missing.isEmpty()) return first
        val groups = if (missing.size == messages.size && missing.size > 1)
            missing.chunked((missing.size + 1) / 2) else listOf(missing)
        val results = first.translations.toMutableMap()
        var report = first.report
        for (group in groups) {
            val retry = send(group.map(messages::get))
            for ((id, translation) in retry.translations) group.getOrNull(id)?.let { results[it] = translation }
            report = retry.report.copy(elapsedMs = report.elapsedMs + retry.report.elapsedMs,
                input = report.input + retry.report.input, output = report.output + retry.report.output)
            if (report.error != null && report.error !in setOf(GroqError.INVALID, GroqError.TRUNCATED)) break
        }
        return GroqBatch(results, when {
            results.size == messages.size -> report.copy(error = null, detail = null)
            report.error == null || report.error == GroqError.INVALID || report.error == GroqError.TRUNCATED ->
                report.copy(error = report.error ?: GroqError.INVALID,
                    detail = "${messages.size - results.size} de ${messages.size} mensajes pendientes tras reintentar")
            else -> report
        })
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
