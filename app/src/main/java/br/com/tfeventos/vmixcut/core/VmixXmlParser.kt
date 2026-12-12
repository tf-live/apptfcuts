package br.com.tfeventos.vmixcut.core

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import javax.xml.parsers.SAXParserFactory

/**
 * Lê o XML de estado do vMix (resposta do comando XML da TCP API, ou /api da HTTP API).
 * Usa SAX porque existe igual no Android e na JVM (assim dá para testar no PC).
 */
object VmixXmlParser {

    private val factory: SAXParserFactory = SAXParserFactory.newInstance().apply {
        isNamespaceAware = false
        try {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        } catch (_: Exception) {
            // parser sem esse recurso: segue sem
        }
    }

    @Synchronized
    fun parse(xml: ByteArray): ParsedXml {
        val handler = Handler()
        factory.newSAXParser().parse(InputSource(ByteArrayInputStream(xml)), handler)
        return handler.result()
    }

    private fun parseBool(v: String?): Boolean = v != null && v.trim().equals("true", ignoreCase = true)

    private fun parseFloat(v: String?): Float =
        v?.trim()?.replace(',', '.')?.toFloatOrNull() ?: 0f

    private class Handler : DefaultHandler() {
        private val inputs = ArrayList<VmixInput>()
        private val overlays = ArrayList<VmixOverlay>()
        private val transitions = ArrayList<VmixTransition>()
        private val inputLevels = HashMap<Int, Level>()

        private var version = ""
        private var edition = ""
        private var preview = 0
        private var active = 0
        private var recording = false
        private var external = false
        private var streaming = false
        private var fullscreen = false
        private var fadeToBlack = false
        private var multiCorder = false
        private var masterMuted = false
        private var masterLevel = Level()

        private val stack = ArrayList<String>()

        /** Um acumulador de texto por nível: o texto de um filho não apaga o do pai. */
        private val texts = ArrayList<StringBuilder>()
        private val overlayRaw = ArrayList<Pair<Int, String>>()

        // atributos do <input> atual (o objeto Attributes do SAX é reaproveitado, então copiamos)
        private var inKey = ""
        private var inNumber = 0
        private var inType = ""
        private var inTitle = ""
        private var inShort = ""
        private var inMuted = false
        private var inLevel = Level()
        private var overlayNumber = 0

        override fun startElement(uri: String, localName: String, qName: String, atts: Attributes) {
            val parent = stack.lastOrNull()
            stack.add(qName)
            texts.add(StringBuilder())
            when (qName) {
                "input" -> if (parent == "inputs") {
                    inKey = atts.getValue("key") ?: ""
                    inNumber = atts.getValue("number")?.trim()?.toIntOrNull() ?: 0
                    inType = atts.getValue("type") ?: ""
                    inTitle = atts.getValue("title") ?: ""
                    inShort = atts.getValue("shortTitle") ?: ""
                    inMuted = parseBool(atts.getValue("muted"))
                    inLevel = Level(parseFloat(atts.getValue("meterF1")), parseFloat(atts.getValue("meterF2")))
                }
                "overlay" -> if (parent == "overlays") {
                    overlayNumber = atts.getValue("number")?.trim()?.toIntOrNull() ?: 0
                }
                "transition" -> if (parent == "transitions") {
                    transitions.add(
                        VmixTransition(
                            number = atts.getValue("number")?.trim()?.toIntOrNull() ?: 0,
                            effect = atts.getValue("effect") ?: "",
                            durationMs = atts.getValue("duration")?.trim()?.toIntOrNull() ?: 0,
                        ),
                    )
                }
                "master" -> if (parent == "audio") {
                    masterMuted = parseBool(atts.getValue("muted"))
                    masterLevel = Level(parseFloat(atts.getValue("meterF1")), parseFloat(atts.getValue("meterF2")))
                }
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (texts.isNotEmpty()) texts[texts.lastIndex].append(ch, start, length)
        }

        override fun endElement(uri: String, localName: String, qName: String) {
            if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
            val value = if (texts.isNotEmpty()) texts.removeAt(texts.lastIndex).toString().trim() else ""
            val parent = stack.lastOrNull()
            when {
                qName == "input" && parent == "inputs" -> {
                    val title = if (inTitle.isNotEmpty()) inTitle else value
                    val short = if (inShort.isNotEmpty()) inShort else title
                    inputs.add(VmixInput(inKey, inNumber, inType, title, short, inMuted))
                    inputLevels[inNumber] = inLevel
                }
                qName == "overlay" && parent == "overlays" -> overlayRaw.add(overlayNumber to value)
                parent == "vmix" -> when (qName) {
                    "version" -> version = value
                    "edition" -> edition = value
                    "preview" -> preview = value.toIntOrNull() ?: 0
                    "active" -> active = value.toIntOrNull() ?: 0
                    "recording" -> recording = parseBool(value)
                    "external" -> external = parseBool(value)
                    "streaming" -> streaming = parseBool(value)
                    "fullscreen" -> fullscreen = parseBool(value)
                    "fadeToBlack" -> fadeToBlack = parseBool(value)
                    "multiCorder" -> multiCorder = parseBool(value)
                }
            }
        }

        fun result(): ParsedXml {
            // o conteúdo do <overlay> é o número do input; se vier o GUID, converte para número
            for ((n, raw) in overlayRaw) {
                val num = raw.toIntOrNull()
                    ?: inputs.firstOrNull { raw.isNotEmpty() && it.key.equals(raw, ignoreCase = true) }?.number
                    ?: 0
                overlays.add(VmixOverlay(n, num))
            }
            val state = VmixState(
                version = version,
                edition = edition,
                inputs = inputs.toList(),
                overlays = overlays.toList(),
                transitions = transitions.toList(),
                preview = preview,
                active = active,
                recording = recording,
                external = external,
                streaming = streaming,
                fullscreen = fullscreen,
                fadeToBlack = fadeToBlack,
                multiCorder = multiCorder,
                masterMuted = masterMuted,
            )
            return ParsedXml(state, MeterSnapshot(masterLevel, HashMap(inputLevels)))
        }
    }
}
