package com.linguagloss.anywhere.core

/**
 * Reglas puras para decidir si un texto visible es contenido de un mensaje
 * traducible o ruido de la interfaz (horas, fechas, URLs, indicadores...).
 */
object TextClassifier {

    private val TIME = Regex(
        """^\s*\d{1,2}[:.]\d{2}(:\d{2})?(\s?([ap]\.?\s?m\.?))?\s*$""",
        RegexOption.IGNORE_CASE,
    )
    /** Horas y fechas de WeChat: «昨天 10:30», «下午3:20», «星期一 09:12», «2024年5月1日 下午3:20», «Yesterday 10:30». */
    private val CJK_TIME = Regex(
        """^\s*(\d{4}年)?(\d{1,2}月\d{1,2}日)?\s*((昨天|前天|今天|明天|星期[一二三四五六日天]|周[一二三四五六日天]|yesterday|today|mon|tue|wed|thu|fri|sat|sun)[a-z]*\.?\s*)?(上午|下午|中午|晚上|凌晨|早上|傍晚)?\s*\d{1,2}[:：]\d{2}(\s?[ap]\.?\s?m\.?)?\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val CJK_DATE = Regex("""^\s*(\d{4}年)?\d{1,2}月\d{1,2}日\s*(星期[一二三四五六日天])?\s*$""")
    private val URL_SCHEME = Regex("""^(https?://|www\.)\S+$""", RegexOption.IGNORE_CASE)
    private val DOMAIN_LIKE = Regex("""^[\w-]+(\.[\w-]+)*\.[a-z]{2,}(:\d+)?(/\S*)?$""", RegexOption.IGNORE_CASE)
    private val NUMERIC_DATE = Regex("""^\d{1,2}[/.\-]\d{1,2}[/.\-]\d{2,4}$""")
    private val LONG_DATE = Regex(
        """^(\p{L}+,?\s+)?\d{1,2}\s+(de\s+)?\p{L}+(\s+(de\s+)?\d{4})?$""",
        RegexOption.IGNORE_CASE,
    )

    private val DATE_WORDS = setOf(
        "hoy", "ayer", "today", "yesterday",
        "lunes", "martes", "miércoles", "miercoles", "jueves", "viernes", "sábado", "sabado", "domingo",
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
    )

    /** Etiquetas de interfaz de una sola palabra o frase fija que no son mensajes. */
    private val UI_LABELS = setOf(
        "leído", "leido", "entregado", "enviado", "read", "delivered", "sent", "pending", "pendiente",
        "editado", "edited", "reenviado", "forwarded", "leer más", "leer mas", "read more",
        "mensajes no leídos", "mensaje no leído", "unread messages", "unread message",
        "escribiendo...", "escribiendo…", "typing...", "typing…", "en línea", "online",
        "grabando audio...", "grabando audio…",
        // WeChat
        "以下为新消息", "以下是新消息", "对方正在输入...", "对方正在输入…", "已读", "未读", "发送失败", "重新发送",
        "you recalled a message", "你撤回了一条消息", "new messages below", "translate", "翻译",
    )

    fun isTimeLike(s: String): Boolean = TIME.matches(s) || CJK_TIME.matches(s) || CJK_DATE.matches(s)

    fun isUrlOnly(s: String): Boolean {
        val t = s.trim()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return false
        return URL_SCHEME.matches(t) || DOMAIN_LIKE.matches(t)
    }

    fun hasLetters(s: String): Boolean = s.any { Character.isLetter(it) }

    fun isDateSeparator(s: String): Boolean {
        val t = s.trim().lowercase()
        if (t.isEmpty()) return false
        return t in DATE_WORDS || NUMERIC_DATE.matches(t) || LONG_DATE.matches(t)
    }

    fun isUiLabel(s: String): Boolean = s.trim().lowercase() in UI_LABELS

    /**
     * ¿Es un candidato a traducción? Solo comprueba el texto; la posición y la
     * estructura las decide [MessageExtractor].
     */
    fun isTranslatable(s: String): Boolean {
        val t = s.trim()
        // Un solo carácter chino (好, 嗯, 哦) es un mensaje válido; una sola letra latina no.
        val singleHan = t.length == 1 && PinyinConverter.isHan(t.codePointAt(0))
        if ((t.length < 2 && !singleHan) || !hasLetters(t)) return false
        return !isTimeLike(t) && !isUrlOnly(t) && !isDateSeparator(t) && !isUiLabel(t)
    }

    /** Dirección del primer carácter fuerte: árabe/hebreo → RTL. */
    fun isRtl(s: String): Boolean {
        for (ch in s) {
            when (Character.getDirectionality(ch)) {
                Character.DIRECTIONALITY_RIGHT_TO_LEFT,
                Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
                Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
                else -> Unit
            }
        }
        return false
    }
}
