package com.linguagloss.anywhere.sim

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.content.Context
import android.content.Intent
import android.widget.ImageView
import com.linguagloss.anywhere.core.ChatApp
import com.linguagloss.anywhere.data.ServiceStatus

/**
 * Conversación FICTICIA que imita la estructura de WhatsApp (lista desplazable,
 * burbujas con hora, nombres de remitente en grupos, campo de escritura inferior)
 * o la de WeChat (avatares a cada lado, horas centradas, nombre encima de la burbuja en
 * grupos, cita debajo de la burbuja y barra con voz / emoji / +)
 * para probar el servicio sin leer chats reales. El servicio solo la procesa si
 * el "modo de prueba" está activado en ajustes.
 */
class SimulatedChatActivity : Activity() {

    private enum class Kind { SENT, RECEIVED }
    private class Msg(val kind: Kind, val sender: String?, val text: String, val time: String, val quote: Pair<String, String>? = null)

    private var group = false
    private var dark = false
    private var style = ChatApp.WHATSAPP
    private lateinit var messagesBox: LinearLayout
    private lateinit var root: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var bar: TextView
    private lateinit var composer: EditText
    private val extra = ArrayList<Msg>()
    private var counter = 0

    private val base = listOf(
        Msg(Kind.RECEIVED, "Marta", "¿Qué hacés, fiera? ¿Venís hoy al cuarteto?", "10:31"),
        Msg(Kind.SENT, null, "Dale, ahí te veo. Llevo el fernet 😎", "10:32"),
        Msg(Kind.RECEIVED, "Marta", "Está re linda la sierra este finde, ¿vamos a Villa Carlos Paz?", "10:33"),
        Msg(Kind.SENT, null, "Ni en pedo me pierdo eso 🙌", "10:34"),
        Msg(Kind.RECEIVED, "Lucas", "Che, avisen a qué hora salimos así me organizo", "10:36"),
        Msg(Kind.SENT, null, "Salimos a las 8, no llegues tarde que te dejamos en el Cerro", "10:36"),
        Msg(Kind.RECEIVED, "Lucas", "Jajaja tranqui, soy puntual.\nLlevo mate y facturas 🧉", "10:37"),
        Msg(Kind.SENT, null, "https://ejemplo.com/mapa", "10:38"),
        Msg(Kind.RECEIVED, "Marta",
            "Mensaje largo de prueba: ayer estuve pensando en todo lo que hablamos sobre el viaje, y creo que deberíamos " +
                "reservar el alojamiento cuanto antes porque en temporada alta se llena todo y después queda lo más caro. " +
                "¿Les parece si lo resolvemos esta noche y lo confirmamos mañana temprano?", "10:41"),
        Msg(Kind.SENT, null, "Perfecto, lo vemos a la noche. ¡Gracias por organizar todo!", "10:42"),
        // Idiomas mezclados, cortos, emojis y respuesta con cita (para probar detección y recorte).
        Msg(Kind.RECEIVED, "Emma", "Yes, I will be there at eight o'clock. Thanks for inviting me!", "10:44"),
        Msg(Kind.RECEIVED, "Emma", "Vamos a la fiesta, see you there tonight!", "10:44"),
        Msg(Kind.SENT, null, "ok 👍", "10:45"),
        Msg(Kind.RECEIVED, "Wei", "今天晚上你有空吗？我们一起去吃饭，然后去看电影吧。", "10:46"),
        Msg(Kind.SENT, null, "Sí, me parece genial. ¿A qué hora y dónde nos encontramos?", "10:47",
            quote = "Wei" to "今天晚上你有空吗？我们一起去吃饭"),
        Msg(Kind.RECEIVED, "Wei", "我觉得七点在市中心的那家新餐厅见面比较方便，大家觉得怎么样？如果有人想早一点到，也可以先去旁边的咖啡店坐一会儿。", "10:49"),
    )

    // Conversación de prueba estilo WeChat: mensajes originales en chino (también de varias líneas), otros idiomas y una cita.
    private val wechatBase = listOf(
        Msg(Kind.RECEIVED, "王伟", "我今天想去超市。", "下午3:20"),
        Msg(Kind.RECEIVED, "王伟", "你觉得这个怎么样？我很喜欢。", ""),
        Msg(Kind.SENT, null, "¡Me encanta! ¿Vamos juntos?", ""),
        Msg(Kind.RECEIVED, "王伟", "没关系，我已经买好了。", "下午3:25"),
        Msg(Kind.RECEIVED, "Lucía", "不好意思，我来晚了。\n为什么大家都在超市？", ""),
        Msg(Kind.SENT, null, "Porque mañana es el cumpleaños de mi amigo 🎂", "", quote = "王伟" to "我今天想去超市。"),
        Msg(Kind.RECEIVED, "Emma", "See you tomorrow at the restaurant, I booked a table for six.", "下午3:31"),
        Msg(Kind.RECEIVED, "王伟",
            "我觉得七点在市中心的那家新餐厅见面比较方便，大家觉得怎么样？如果有人想早一点到，也可以先去旁边的咖啡店坐一会儿。", ""),
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        style = runCatching { ChatApp.valueOf(intent.getStringExtra(EXTRA_STYLE) ?: "") }.getOrDefault(ServiceStatus.simStyle)
        ServiceStatus.simStyle = style
        build()
    }

    override fun onResume() { super.onResume(); ServiceStatus.simStyle = style; ServiceStatus.simChatVisible = true }
    override fun onPause() { ServiceStatus.simChatVisible = false; super.onPause() }

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()

    private val wechat: Boolean get() = style == ChatApp.WECHAT

    private fun build() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(
                if (wechat) (if (dark) 0xFF111111.toInt() else 0xFFEDEDED.toInt())
                else if (dark) 0xFF0B141A.toInt() else 0xFFEFEAE2.toInt(),
            )
            fitsSystemWindows = true
        }
        bar = TextView(this).apply {
            text = when {
                wechat && group -> "学习小组（4）"
                wechat -> "王伟"
                group -> "Grupo ficticio"
                else -> "Contacto ficticio"
            }
            if (wechat) {
                gravity = Gravity.CENTER
                setTextColor(if (dark) 0xFFD5D5D5.toInt() else 0xFF111111.toInt())
                setBackgroundColor(if (dark) 0xFF1E1E1E.toInt() else 0xFFEDEDED.toInt())
            } else {
                setTextColor(Color.WHITE)
                setBackgroundColor(if (dark) 0xFF1F2C34.toInt() else 0xFF1F6F5E.toInt())
            }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
        }
        root.addView(bar)

        // Controles de prueba (fuera de la lista: el servicio los ignora).
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun tool(label: String, action: () -> Unit) = Button(this).apply {
            text = label; isAllCaps = false; setOnClickListener { action() }
        }.also { tools.addView(it) }
        tool(if (wechat) "Estilo WhatsApp" else "Estilo WeChat") {
            style = if (wechat) ChatApp.WHATSAPP else ChatApp.WECHAT
            ServiceStatus.simStyle = style; extra.clear(); rebuild()
        }
        tool(if (group) "Individual" else "Grupo") { group = !group; rebuild() }
        tool(if (dark) "Claro" else "Oscuro") { dark = !dark; rebuild() }
        tool("+ Recibido") { addMessage(Kind.RECEIVED) }
        tool("+ Enviado") { addMessage(Kind.SENT) }
        tool("+ 20") { repeat(20) { addMessage(if (it % 2 == 0) Kind.RECEIVED else Kind.SENT, scrollDown = false) }; scrollToEnd() }
        root.addView(HorizontalScrollView(this).apply { addView(tools) })

        scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
        }
        messagesBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
        }
        scroll.addView(messagesBox)
        root.addView(scroll)

        composer = EditText(this).apply {
            hint = "Mensaje"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setTextColor(if (dark) Color.WHITE else Color.BLACK)
            setHintTextColor(if (dark) 0xFF8696A0.toInt() else 0xFF667781.toInt())
            setBackgroundColor(if (dark) 0xFF1F2C34.toInt() else Color.WHITE)
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
        }
        if (wechat) root.addView(wechatInputBar(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        else root.addView(composer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(root)
        populate()
    }

    private fun rebuild() { build() }

    private fun populate() {
        messagesBox.removeAllViews()
        if (wechat) {
            for (m in wechatBase + extra) {
                if (m.time.isNotEmpty()) messagesBox.addView(centerChip(m.time))
                messagesBox.addView(wechatRow(m))
            }
            scroll.post { scrollToEnd() }
            return
        }
        messagesBox.addView(centerChip("HOY"))
        messagesBox.addView(centerChip("Los mensajes están cifrados de extremo a extremo (simulado)"))
        for (m in base + extra) messagesBox.addView(bubble(m))
        scroll.post { scrollToEnd() }
    }

    private fun addMessage(kind: Kind, scrollDown: Boolean = true) {
        counter++
        val msg = if (wechat) {
            if (kind == Kind.RECEIVED) Msg(Kind.RECEIVED, "王伟", "第${counter}条测试消息：朋友们，周末去哪儿？", "")
            else Msg(Kind.SENT, null, "Mensaje enviado de prueba número $counter.", "")
        } else if (kind == Kind.RECEIVED)
            Msg(Kind.RECEIVED, "Marta", "Mensaje recibido de prueba número $counter, ¿todo bien por ahí?", "11:${(counter % 60).toString().padStart(2, '0')}")
        else Msg(Kind.SENT, null, "Mensaje enviado de prueba número $counter, todo bien por acá.", "11:${(counter % 60).toString().padStart(2, '0')}")
        extra += msg
        messagesBox.addView(if (wechat) wechatRow(msg) else bubble(msg))
        if (scrollDown) scrollToEnd()
    }

    private fun scrollToEnd() { scroll.post { scroll.fullScroll(View.FOCUS_DOWN) } }

    private fun centerChip(text: String) = TextView(this).apply {
        this.text = text
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(if (dark) 0xFF8696A0.toInt() else 0xFF54656F.toInt())
        setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(6f); bottomMargin = dp(6f)
        }
    }

    private fun bubble(m: Msg): View {
        val sent = m.kind == Kind.SENT
        val fill = when {
            dark && sent -> 0xFF144D37.toInt(); dark -> 0xFF202C33.toInt()
            sent -> 0xFFD9FDD3.toInt(); else -> Color.WHITE
        }
        val textColor = if (dark) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt()
        val maxW = (resources.displayMetrics.widthPixels * 0.78f).toInt()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(10f).toFloat(); setColor(fill) }
            setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
        }
        // Nombre del remitente (solo grupos, mensajes recibidos): pegado al texto, como en WhatsApp.
        if (group && !sent && m.sender != null) {
            box.addView(TextView(this).apply {
                text = m.sender; setTextColor(0xFF06CF9C.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
        }
        // Respuesta con cita: bloque con barra lateral encima del texto (el texto citado NO debe traducirse dos veces).
        m.quote?.let { (author, quoted) ->
            val q = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    cornerRadius = dp(6f).toFloat(); setColor(if (dark) 0x33FFFFFF else 0x14000000)
                }
                setPadding(dp(8f), dp(4f), dp(8f), dp(4f))
            }
            q.addView(TextView(this).apply {
                text = author; setTextColor(0xFF06CF9C.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            q.addView(TextView(this).apply {
                text = quoted; setTextColor(if (dark) 0xFFB6C5CC.toInt() else 0xFF54656F.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); maxLines = 2; maxWidth = maxW
            })
            box.addView(q, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4f) })
        }
        box.addView(TextView(this).apply {
            text = m.text; setTextColor(textColor); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            maxWidth = maxW
        })
        box.addView(TextView(this).apply {
            text = m.time; setTextColor(if (dark) 0xFF8696A0.toInt() else 0xFF667781.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        })

        return FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(3f); bottomMargin = dp(3f)
            }
            addView(box, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = if (sent) Gravity.END else Gravity.START
            })
        }
    }

    // ---------------------------------------------------------------- estilo WeChat

    private fun avatar(name: String, color: Int) = ImageView(this).apply {
        contentDescription = "${name}头像"
        background = GradientDrawable().apply { cornerRadius = dp(4f).toFloat(); setColor(color) }
        layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f))
    }

    /** Fila de WeChat: avatar a cada lado; en grupos el nombre va encima de la burbuja y la cita debajo. */
    private fun wechatRow(m: Msg): View {
        val sent = m.kind == Kind.SENT
        val fill = when {
            sent && dark -> 0xFF3EB575.toInt(); sent -> 0xFF95EC69.toInt()
            dark -> 0xFF2C2C2C.toInt(); else -> Color.WHITE
        }
        val textColor = when { sent -> 0xFF111111.toInt(); dark -> 0xFFD5D5D5.toInt(); else -> 0xFF111111.toInt() }
        val maxW = (resources.displayMetrics.widthPixels * 0.66f).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (sent) Gravity.END else Gravity.START
            setPadding(dp(8f), 0, dp(8f), 0)
        }
        if (group && !sent && m.sender != null) {
            column.addView(TextView(this).apply {
                text = m.sender; setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(if (dark) 0xFF8A8A8A.toInt() else 0xFF888888.toInt())
                setPadding(dp(2f), 0, 0, dp(2f))
            })
        }
        column.addView(TextView(this).apply {
            text = m.text; setTextColor(textColor); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); maxWidth = maxW
            background = GradientDrawable().apply { cornerRadius = dp(6f).toFloat(); setColor(fill) }
            setPadding(dp(12f), dp(9f), dp(12f), dp(9f))
            isClickable = true
        })
        m.quote?.let { (author, quoted) ->
            column.addView(TextView(this).apply {
                text = "$author：$quoted"; maxLines = 2; maxWidth = maxW
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(if (dark) 0xFF8A8A8A.toInt() else 0xFF777777.toInt())
                background = GradientDrawable().apply { cornerRadius = dp(4f).toFloat(); setColor(if (dark) 0xFF262626.toInt() else 0xFFE2E2E2.toInt()) }
                setPadding(dp(8f), dp(5f), dp(8f), dp(5f))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4f) })
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (sent) Gravity.END else Gravity.START
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6f); bottomMargin = dp(6f)
            }
        }
        val colLp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        if (sent) {
            row.addView(column, colLp); row.addView(avatar("我", 0xFF6A8CAF.toInt()))
        } else {
            row.addView(avatar(m.sender ?: "联系人", 0xFFE0A86B.toInt())); row.addView(column, colLp)
        }
        return row
    }

    /** Barra inferior de WeChat: voz, campo de texto, emoji y «+». */
    private fun wechatInputBar(): View {
        val bg = if (dark) 0xFF1E1E1E.toInt() else 0xFFF7F7F7.toInt()
        val fg = if (dark) 0xFFD5D5D5.toInt() else 0xFF111111.toInt()
        fun icon(label: String, desc: String) = Button(this).apply {
            text = label; contentDescription = desc; isAllCaps = false; setTextColor(fg)
            setBackgroundColor(0x00000000)
            layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f))
        }
        composer.hint = ""
        composer.setBackgroundColor(if (dark) 0xFF2C2C2C.toInt() else Color.WHITE)
        composer.setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(4f), dp(6f), dp(4f), dp(6f))
            addView(icon("🎙", "切换到按住说话"))
            addView(composer, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(icon("☺", "表情"))
            addView(icon("+", "更多功能按钮"))
        }
    }

    companion object {
        private const val EXTRA_STYLE = "style"

        /** Abre la conversación simulada con el estilo de [app]. */
        fun open(ctx: Context, app: ChatApp) {
            ServiceStatus.simStyle = app
            ctx.startActivity(Intent(ctx, SimulatedChatActivity::class.java).putExtra(EXTRA_STYLE, app.name))
        }
    }
}
