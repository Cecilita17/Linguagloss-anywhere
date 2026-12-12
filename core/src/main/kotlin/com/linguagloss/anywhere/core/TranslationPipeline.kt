package com.linguagloss.anywhere.core

/**
 * Traducción de un mensaje completo: detecta el idioma (si está en automático),
 * traduce el mensaje ENTERO con el motor y calcula la capa en español. Nunca se
 * traducen fragmentos sueltos de un mismo mensaje salvo líneas que ya son frases completas.
 */
class TranslationPipeline(
    private val engine: TranslationEngine,
    private val detector: LanguageDetector?,
    /** Se invoca con los idiomas sin modelo para avisar al usuario. */
    private val onMissingModels: (List<Lang>) -> Unit = {},
) : MessageTranslator {

    override suspend fun translate(
        text: String, spec: SourceSpec, target: Lang, wantSpanish: Boolean, previous: Translated?,
    ): Translated {
        val original = text.trim()
        if (previous != null && previous.detected != null) {
            // Solo falta la capa en español: no se repite la traducción principal.
            val spanish = spanishLayer(original, previous.detected, target, wantSpanish)
            return previous.copy(spanish = spanish, spanishDone = target == Lang.SPANISH || !spanish.isNullOrBlank())
        }
        val untouched = Translated(original, null, null, spanishDone = true)
        if (!TextClassifier.isTranslatable(original)) return untouched

        val source = when (val o = resolveSource(original, spec)) {
            is DetectionOutcome.Unsupported -> return untouched
            is DetectionOutcome.Use -> o.lang
        }

        val sameLanguage = source == target
        val translated = if (sameLanguage) original else {
            requireModels(source, target)
            val prepared = MessagePrep.prepare(original)
            val raw = translateWhole(prepared, source, target)
            MessagePrep.postProcess(original, raw, target)
        }
        // Un mensaje ya escrito en el idioma de aprendizaje siempre lleva su traducción al español.
        val wantEs = wantSpanish || sameLanguage
        val spanish = spanishLayer(original, source, target, wantEs)
        return Translated(translated, spanish, source, spanishDone = target == Lang.SPANISH || !spanish.isNullOrBlank())
    }

    private suspend fun resolveSource(text: String, spec: SourceSpec): DetectionOutcome {
        if (!spec.auto) return DetectionOutcome.Use(spec.fallback, true)
        val guesses = try { detector?.identify(text) ?: emptyList() } catch (e: Exception) { emptyList() }
        return DetectionPolicy.resolve(guesses, text, spec.fallback)
    }

    private suspend fun translateWhole(prepared: String, source: Lang, target: Lang): String {
        val lines = MessagePrep.linesForSeparateTranslation(prepared)
        if (lines == null) return engine.translate(prepared, source, target)
        val out = ArrayList<String>()
        for (line in lines) {
            out += if (line.isBlank() || !TextClassifier.hasLetters(line)) line else engine.translate(line.trim(), source, target)
        }
        return out.joinToString("\n")
    }

    /** Español: el propio original si ya estaba en español; si no, su traducción al español. */
    private suspend fun spanishLayer(original: String, source: Lang, target: Lang, want: Boolean): String? {
        if (!want || target == Lang.SPANISH) return null
        if (source == Lang.SPANISH) return original
        val missing = engine.missingModels(source, Lang.SPANISH)
        if (missing.isNotEmpty()) { onMissingModels(missing); return null }
        return try {
            MessagePrep.postProcess(original, translateWhole(MessagePrep.prepare(original), source, Lang.SPANISH), Lang.SPANISH)
        } catch (e: Exception) { null }
    }

    private suspend fun requireModels(source: Lang, target: Lang) {
        val missing = engine.missingModels(source, target)
        if (missing.isNotEmpty()) { onMissingModels(missing); throw ModelMissingException(missing) }
    }
}
