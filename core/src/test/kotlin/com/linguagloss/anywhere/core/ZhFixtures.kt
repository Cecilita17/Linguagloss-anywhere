package com.linguagloss.anywhere.core

/** Recursos chinos compartidos por las pruebas (diccionario de segmentación y glosario reales; CC-CEDICT de muestra). */
object ZhFx {
    /** Diccionarios reales del proyecto (resources/zh). CC-CEDICT completo solo existe en CI. */
    val real: ChineseResources by lazy { ChineseResources.loadFromClasspath() }

    /** Extracto de CC-CEDICT en el formato preprocesado (tools/build_cedict.py). */
    val cedictSample: CedictDictionary by lazy {
        CedictDictionary(SortedLexicon.fromLines(listOf(
            "超市\tchao1 shi4\tsupermarket/abbr. for 超級市場|超级市场[chao1 ji2 shi4 chang3]",
            "打\tda3\tto beat/to strike/to hit/to play (basketball etc)/to make (a phone call)/to type",
            "打\tda2\tdozen",
            "行\txing2\tto walk/to go/OK/capable",
            "行\thang2\trow/line/commercial firm/profession",
            "银行\tyin2 hang2\tbank/CL:家[jia1],個|个[ge4]",
            "长大\tzhang3 da4\tto grow up",
            "长城\tchang2 cheng2\tthe Great Wall",
            "行走\txing2 zou3\tto walk",
            "西安\txi1 an1\tXi'an, capital of Shaanxi",
            "觉得\tjue2 de5\tto think/to feel",
            "朋友\tpeng2 you5\tfriend/CL:個|个[ge4],位[wei4]",
            "龙眼\tlong2 yan3\tlongan fruit/dragon eye",
            "篮球\tlan2 qiu2\tbasketball/CL:個|个[ge4]",
            "甚麼\tshen2 me5\tvariant of 什么[shen2 me5]",
            "什么\tshen2 me5\twhat?/something/anything",
        )))
    }

    val resources: ChineseResources by lazy { ChineseResources(real.segmenter, real.curated, cedictSample) }
    val tools: LanguageTools by lazy { LanguageTools(resources) }

    fun words(text: String, lang: Lang = Lang.CHINESE): List<String> = tools.units(text, lang).filter { it.isWord }.map { it.text }
}

/** Motor de traducción falso: diccionario fijo; cuenta las llamadas; puede simular modelos ausentes. */
class MapEngine(
    private val map: Map<String, String> = emptyMap(),
    var missing: Set<Lang> = emptySet(),
) : TranslationEngine {
    override val id = "map"
    val calls = ArrayList<Triple<String, Lang, Lang>>()
    override suspend fun translate(text: String, source: Lang, target: Lang): String {
        if (source in missing || target in missing) throw ModelMissingException((setOf(source, target) intersect missing).toList())
        calls += Triple(text, source, target)
        return map[text] ?: "[${target.code}]$text"
    }
    override suspend fun missingModels(source: Lang, target: Lang): List<Lang> = listOf(source, target).filter { it in missing }
}

/** Métricas de texto simuladas: CJK = 1.0×tamaño, resto 0.5×tamaño por carácter. */
object FakeMetrics : RubyMetrics {
    override fun width(text: String, sizePx: Float): Float = text.sumOf { if (it.code in 0x2E80..0x9FFF) 1.0 else 0.5 }.toFloat() * sizePx
    override fun ascent(sizePx: Float): Float = sizePx * 0.8f
    override fun descent(sizePx: Float): Float = sizePx * 0.2f
}
