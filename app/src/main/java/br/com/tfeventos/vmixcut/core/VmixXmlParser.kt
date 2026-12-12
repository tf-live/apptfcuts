package br.com.tfeventos.vmixcut.core

/** O texto não é um XML que dê para ler. */
class XmlSyntaxException(message: String) : Exception(message)

/** Atributos de uma tag (guardados em ordem). */
class XmlAttrs {
    private val names = ArrayList<String>(24)
    private val values = ArrayList<String>(24)

    fun clear() {
        names.clear()
        values.clear()
    }

    fun add(name: String, value: String) {
        names.add(name)
        values.add(value)
    }

    operator fun get(name: String): String? {
        for (i in names.indices) if (names[i] == name) return values[i]
        return null
    }

    val size: Int get() = names.size
}

/** Quem recebe os "eventos" do leitor: abriu tag, texto, fechou tag. */
interface XmlSink {
    fun start(name: String, attrs: XmlAttrs)
    fun text(s: String)
    fun end(name: String)
}

/**
 * Leitor de XML pequeno e tolerante, feito à mão de propósito: roda igualzinho no Android e no PC
 * (assim os testes do PC valem para o celular) e não depende do leitor que cada versão do Android traz.
 *
 * - Ignora comentários, <?...?> e <!DOCTYPE ...> (nunca expande entidades externas).
 * - Entende &amp; &lt; &gt; &quot; &apos; e &#N; / &#xH;.
 * - Aceita aspas simples ou duplas e caracteres estranhos no texto.
 * - Documento cortado no meio (faltou fechar tag) dá erro: melhor não mostrar nada do que mostrar pela metade.
 */
object MiniXml {
    private const val MAX_DEPTH = 64

    fun parse(src: String, sink: XmlSink) {
        val n = src.length
        var i = if (n > 0 && src[0] == '﻿') 1 else 0
        val stack = ArrayList<String>()
        val attrs = XmlAttrs()
        var sawRoot = false
        while (i < n) {
            val lt = src.indexOf('<', i)
            if (lt < 0) break
            if (lt > i && stack.isNotEmpty()) sink.text(decode(src, i, lt))
            i = lt
            if (src.startsWith("<!--", i)) {
                val e = src.indexOf("-->", i + 4)
                if (e < 0) throw XmlSyntaxException("comentário sem fim")
                i = e + 3
            } else if (src.startsWith("<![CDATA[", i)) {
                val e = src.indexOf("]]>", i + 9)
                if (e < 0) throw XmlSyntaxException("CDATA sem fim")
                if (stack.isNotEmpty()) sink.text(src.substring(i + 9, e))
                i = e + 3
            } else if (src.startsWith("<?", i)) {
                val e = src.indexOf("?>", i + 2)
                if (e < 0) throw XmlSyntaxException("declaração <? sem fim")
                i = e + 2
            } else if (src.startsWith("<!", i)) {
                i = skipDeclaration(src, i)
            } else if (i + 1 < n && src[i + 1] == '/') {
                val e = src.indexOf('>', i + 2)
                if (e < 0) throw XmlSyntaxException("tag de fechamento sem fim")
                closeTag(stack, src.substring(i + 2, e).trim(), sink)
                i = e + 1
            } else {
                i = openTag(src, i, stack, attrs, sink)
                sawRoot = true
            }
        }
        if (!sawRoot) throw XmlSyntaxException("não há nenhuma tag no texto")
        if (stack.isNotEmpty()) throw XmlSyntaxException("documento cortado: faltou fechar <" + stack[stack.size - 1] + ">")
    }

    private fun isWs(c: Char) = c == ' ' || c == '\t' || c == '\r' || c == '\n'

    private fun skipDeclaration(src: String, start: Int): Int {
        val n = src.length
        var i = start + 2
        var bracket = 0
        var quote = '\u0000'
        while (i < n) {
            val c = src[i]
            if (quote != '\u0000') {
                if (c == quote) quote = '\u0000'
            } else if (c == '"' || c == '\'') {
                quote = c
            } else if (c == '[') {
                bracket++
            } else if (c == ']') {
                if (bracket > 0) bracket--
            } else if (c == '>' && bracket == 0) {
                return i + 1
            }
            i++
        }
        throw XmlSyntaxException("declaração <! sem fim")
    }

    private fun closeTag(stack: ArrayList<String>, name: String, sink: XmlSink) {
        var k = stack.size - 1
        while (k >= 0 && stack[k] != name) k--
        if (k < 0) return // fechou o que nunca abriu: ignora
        while (stack.size > k) {
            val top = stack.removeAt(stack.size - 1)
            sink.end(top)
        }
    }

    private fun openTag(src: String, start: Int, stack: ArrayList<String>, attrs: XmlAttrs, sink: XmlSink): Int {
        val n = src.length
        var j = start + 1
        val nameStart = j
        while (j < n) {
            val c = src[j]
            if (isWs(c) || c == '/' || c == '>') break
            j++
        }
        if (j == nameStart) throw XmlSyntaxException("tag sem nome")
        val name = src.substring(nameStart, j)
        attrs.clear()
        var selfClose = false
        while (true) {
            while (j < n && isWs(src[j])) j++
            if (j >= n) throw XmlSyntaxException("tag <$name> sem fim")
            val c = src[j]
            if (c == '>') {
                j++
                break
            }
            if (c == '/') {
                if (j + 1 < n && src[j + 1] == '>') {
                    selfClose = true
                    j += 2
                    break
                }
                j++
                continue
            }
            val aStart = j
            while (j < n) {
                val d = src[j]
                if (d == '=' || d == '>' || d == '/' || isWs(d)) break
                j++
            }
            if (j == aStart) {
                j++ // caractere solto (ex.: "=" sem nome): pula
                continue
            }
            val aName = src.substring(aStart, j)
            while (j < n && isWs(src[j])) j++
            if (j < n && src[j] == '=') {
                j++
                while (j < n && isWs(src[j])) j++
                if (j >= n) throw XmlSyntaxException("atributo $aName sem valor")
                val q = src[j]
                if (q == '"' || q == '\'') {
                    val e = src.indexOf(q, j + 1)
                    if (e < 0) throw XmlSyntaxException("atributo $aName sem aspas no fim")
                    attrs.add(aName, decode(src, j + 1, e))
                    j = e + 1
                } else {
                    val vStart = j
                    while (j < n && !isWs(src[j]) && src[j] != '>') {
                        if (src[j] == '/' && j + 1 < n && src[j + 1] == '>') break
                        j++
                    }
                    attrs.add(aName, decode(src, vStart, j))
                }
            } else {
                attrs.add(aName, "")
            }
        }
        if (stack.size >= MAX_DEPTH) throw XmlSyntaxException("tags aninhadas demais")
        sink.start(name, attrs)
        if (selfClose) sink.end(name) else stack.add(name)
        return j
    }

    private fun decode(src: String, from: Int, to: Int): String {
        val first = src.indexOf('&', from)
        if (first < 0 || first >= to) return src.substring(from, to)
        val sb = StringBuilder(to - from)
        var i = from
        while (i < to) {
            val c = src[i]
            if (c != '&') {
                sb.append(c)
                i++
                continue
            }
            val semi = src.indexOf(';', i + 1)
            if (semi < 0 || semi >= to || semi - i > 10) {
                sb.append(c)
                i++
                continue
            }
            val ent = src.substring(i + 1, semi)
            val rep: String? = when (ent) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                else -> if (ent.startsWith("#")) numeric(ent) else null
            }
            if (rep == null) {
                sb.append(c)
                i++
            } else {
                sb.append(rep)
                i = semi + 1
            }
        }
        return sb.toString()
    }

    private fun numeric(ent: String): String? {
        val cp = try {
            if (ent.length > 1 && (ent[1] == 'x' || ent[1] == 'X')) ent.substring(2).toInt(16) else ent.substring(1).toInt()
        } catch (_: NumberFormatException) {
            return null
        }
        if (cp < 0 || cp > 0x10FFFF) return null
        return String(Character.toChars(cp))
    }
}

/**
 * Lê o XML de estado do vMix (resposta do comando XML da TCP API, ou /api da API web).
 */
object VmixXmlParser {

    /** O vMix só endereça os canais de overlay 1 a 8 (o XML lista mais, mas os outros não funcionam). */
    const val OVERLAY_CHANNELS = 8

    fun parse(xml: ByteArray): ParsedXml = parse(String(xml, Charsets.UTF_8))

    fun parse(text: String): ParsedXml {
        val handler = Handler()
        MiniXml.parse(text, handler)
        return handler.result()
    }

    private fun parseBool(v: String?): Boolean = v != null && v.trim().equals("true", ignoreCase = true)

    private fun parseFloat(v: String?): Float =
        v?.trim()?.replace(',', '.')?.toFloatOrNull() ?: 0f

    private class Handler : XmlSink {
        private val inputs = ArrayList<VmixInput>()
        private val overlays = ArrayList<VmixOverlay>()
        private val transitions = ArrayList<VmixTransition>()
        private val inputLevels = HashMap<Int, Level>()

        private var rootName = ""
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

        // atributos do <input> atual
        private var inKey = ""
        private var inNumber = 0
        private var inType = ""
        private var inTitle = ""
        private var inShort = ""
        private var inMuted = false
        private var inLevel = Level()
        private var overlayNumber = 0

        override fun start(name: String, attrs: XmlAttrs) {
            val parent = stack.lastOrNull()
            if (stack.isEmpty() && rootName.isEmpty()) rootName = name
            stack.add(name)
            texts.add(StringBuilder())
            when (name) {
                "input" -> if (parent == "inputs") {
                    inKey = attrs["key"] ?: ""
                    inNumber = attrs["number"]?.trim()?.toIntOrNull() ?: 0
                    inType = attrs["type"] ?: ""
                    inTitle = attrs["title"] ?: ""
                    inShort = attrs["shortTitle"] ?: ""
                    inMuted = parseBool(attrs["muted"])
                    inLevel = Level(parseFloat(attrs["meterF1"]), parseFloat(attrs["meterF2"]))
                }
                "overlay" -> if (parent == "overlays") {
                    overlayNumber = attrs["number"]?.trim()?.toIntOrNull() ?: 0
                }
                "transition" -> if (parent == "transitions") {
                    transitions.add(
                        VmixTransition(
                            number = attrs["number"]?.trim()?.toIntOrNull() ?: 0,
                            effect = attrs["effect"] ?: "",
                            durationMs = attrs["duration"]?.trim()?.toIntOrNull() ?: 0,
                        ),
                    )
                }
                "master" -> if (parent == "audio") {
                    masterMuted = parseBool(attrs["muted"])
                    masterLevel = Level(parseFloat(attrs["meterF1"]), parseFloat(attrs["meterF2"]))
                }
            }
        }

        override fun text(s: String) {
            if (texts.isNotEmpty()) texts[texts.lastIndex].append(s)
        }

        override fun end(name: String) {
            if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
            val value = if (texts.isNotEmpty()) texts.removeAt(texts.lastIndex).toString().trim() else ""
            val parent = stack.lastOrNull()
            when {
                name == "input" && parent == "inputs" -> {
                    val title = if (inTitle.isNotEmpty()) inTitle else value
                    val short = if (inShort.isNotEmpty()) inShort else title
                    inputs.add(VmixInput(inKey, inNumber, inType, title, short, inMuted))
                    inputLevels[inNumber] = inLevel
                }
                name == "overlay" && parent == "overlays" -> overlayRaw.add(overlayNumber to value)
                parent == "vmix" -> when (name) {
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
            if (rootName != "vmix") {
                throw XmlSyntaxException(
                    if (rootName.isEmpty()) "XML vazio" else "não é o XML do vMix (começa com <$rootName>)",
                )
            }
            // o conteúdo do <overlay> é o número do input; se vier o GUID, converte para número
            for ((n, raw) in overlayRaw) {
                if (n < 1 || n > OVERLAY_CHANNELS) continue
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
