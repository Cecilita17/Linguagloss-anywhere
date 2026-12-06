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
import com.linguagloss.anywhere.data.ServiceStatus

/**
 * Conversación FICTICIA que imita la estructura de WhatsApp (lista desplazable,
 * burbujas con hora, nombres de remitente en grupos, campo de escritura inferior)
 * para probar el servicio sin leer chats reales. El servicio solo la procesa si
 * el "modo de prueba" está activado en ajustes.
 */
class SimulatedChatActivity : Activity() {

    private enum class Kind { SENT, RECEIVED }
    private class Msg(val kind: Kind, val sender: String?, val text: String, val time: String, val quote: Pair<String, String>? = null)

    private var group = false
    private var dark = false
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        build()
    }

    override fun onResume() { super.onResume(); ServiceStatus.simChatVisible = true }
    override fun onPause() { ServiceStatus.simChatVisible = false; super.onPause() }

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()

    private fun build() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (dark) 0xFF0B141A.toInt() else 0xFFEFEAE2.toInt())
            fitsSystemWindows = true
        }
        bar = TextView(this).apply {
            text = if (group) "Grupo ficticio" else "Contacto ficticio"
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setBackgroundColor(if (dark) 0xFF1F2C34.toInt() else 0xFF1F6F5E.toInt())
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
        }
        root.addView(bar)

        // Controles de prueba (fuera de la lista: el servicio los ignora).
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun tool(label: String, action: () -> Unit) = Button(this).apply {
            text = label; isAllCaps = false; setOnClickListener { action() }
        }.also { tools.addView(it) }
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
        root.addView(composer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(root)
        populate()
    }

    private fun rebuild() { build() }

    private fun populate() {
        messagesBox.removeAllViews()
        messagesBox.addView(centerChip("HOY"))
        messagesBox.addView(centerChip("Los mensajes están cifrados de extremo a extremo (simulado)"))
        for (m in base + extra) messagesBox.addView(bubble(m))
        scroll.post { scrollToEnd() }
    }

    private fun addMessage(kind: Kind, scrollDown: Boolean = true) {
        counter++
        val msg = if (kind == Kind.RECEIVED)
            Msg(Kind.RECEIVED, "Marta", "Mensaje recibido de prueba número $counter, ¿todo bien por ahí?", "11:${(counter % 60).toString().padStart(2, '0')}")
        else Msg(Kind.SENT, null, "Mensaje enviado de prueba número $counter, todo bien por acá.", "11:${(counter % 60).toString().padStart(2, '0')}")
        extra += msg
        messagesBox.addView(bubble(msg))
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
}
