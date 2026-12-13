package br.com.tfeventos.vmixcut.core

/**
 * OMT (Open Media Transport): só a parte de RECEBER vídeo (e, se pedido, o áudio: ver OmtAudio.kt).
 *
 * O formato dos quadros foi conferido no PROTOCOL.md e no código de referência do projeto
 * (libomtnet, licença MIT, openmediatransport.org). Tudo em little-endian.
 *
 *   cabeçalho (16 bytes): versão(1)=1 | tipo(1) | timestamp(8) | tamanhoMetadados(2) | tamanhoDados(4)
 *   tamanhoDados = cabeçalho estendido + dados + metadados do quadro (NÃO conta os 16 bytes iniciais)
 *   vídeo: cabeçalho estendido de 32 bytes = codec | largura | altura | fpsN | fpsD | aspecto(float) | flags | espaçoDeCor
 *   depois vêm os dados comprimidos (VMX1) e, no fim, os metadados do quadro (se houver)
 */

/** Qualidade pedida ao remetente (comando OMTSettings Quality). */
enum class OmtQuality(val wire: String) {
    DEFAULT("Default"),
    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High"),
}

/** Um quadro de vídeo recebido, ainda comprimido (VMX1). */
class OmtVideoFrame(
    val timestamp: Long,
    val codec: Int,
    val width: Int,
    val height: Int,
    val frameRateN: Int,
    val frameRateD: Int,
    val flags: Int,
    val colorSpace: Int,
    /** Bytes comprimidos; os válidos são só os primeiros [length] (depois pode haver metadados). */
    val data: ByteArray,
    val length: Int,
    /** Proporção da tela (largura/altura) que o remetente informou; 0 = não informou. */
    val aspectRatio: Float = 0f,
) {
    val isPreview: Boolean get() = (flags and OmtProtocol.FLAG_PREVIEW) != 0
    val isInterlaced: Boolean get() = (flags and OmtProtocol.FLAG_INTERLACED) != 0
}

/** Cabeçalho de 16 bytes de qualquer quadro. */
class OmtHeader(
    val version: Int,
    val type: Int,
    val timestamp: Long,
    val metadataLength: Int,
    val dataLength: Int,
)

object OmtProtocol {
    const val VERSION = 1
    const val TYPE_METADATA = 1
    const val TYPE_VIDEO = 2
    const val TYPE_AUDIO = 4

    const val HEADER_LEN = 16
    const val VIDEO_EXT_LEN = 32
    const val AUDIO_EXT_LEN = 24

    /** 'V','M','X','1' */
    const val CODEC_VMX1 = 0x31584D56

    const val FLAG_INTERLACED = 1
    const val FLAG_ALPHA = 2
    const val FLAG_PREMULTIPLIED = 4
    const val FLAG_PREVIEW = 8
    const val FLAG_HIGH_BIT_DEPTH = 16

    /** Acima disso o quadro é considerado lixo (a biblioteca de referência usa 10 MB). */
    const val MAX_FRAME_BYTES = 12 * 1024 * 1024
    const val MAX_METADATA_BYTES = 1024 * 1024

    /** Faixa de portas que os remetentes OMT usam por padrão. */
    const val PORT_RANGE_START = 6400
    const val PORT_RANGE_END = 6600

    // Comandos fixos: o remetente compara o TEXTO EXATO (não lê como XML), então nada de mexer nos espaços.
    const val SUBSCRIBE_VIDEO = "<OMTSubscribe Video=\"true\" />"
    const val SUBSCRIBE_METADATA = "<OMTSubscribe Metadata=\"true\" />"
    const val SUBSCRIBE_AUDIO = "<OMTSubscribe Audio=\"true\" />"
    /** Parar de receber o áudio (o remetente que não conhecer este texto simplesmente ignora; o app já descarta). */
    const val UNSUBSCRIBE_AUDIO = "<OMTSubscribe Audio=\"false\" />"
    const val PREVIEW_ON = "<OMTSettings Preview=\"true\" />"
    const val PREVIEW_OFF = "<OMTSettings Preview=\"false\" />"

    fun qualityCommand(q: OmtQuality): String = "<OMTSettings Quality=\"${q.wire}\" />"

    /**
     * Quadro de metadados: 16 bytes de cabeçalho + XML em UTF-8, SEM o zero final
     * (é assim que a biblioteca de referência manda os comandos de controle).
     */
    fun controlFrame(xml: String): ByteArray {
        val body = xml.toByteArray(Charsets.UTF_8)
        val out = ByteArray(HEADER_LEN + body.size)
        out[0] = VERSION.toByte()
        out[1] = TYPE_METADATA.toByte()
        // bytes 2..9 = timestamp 0 ; 10..11 = tamanho dos metadados do quadro 0
        putIntLE(out, 12, body.size)
        System.arraycopy(body, 0, out, HEADER_LEN, body.size)
        return out
    }

    /** Tamanho da miniatura (1/8): largura par, e altura par se o vídeo for entrelaçado. */
    fun previewWidth(width: Int): Int {
        var w = width shr 3
        if ((w and 1) != 0) w++
        return w
    }

    fun previewHeight(height: Int, interlaced: Boolean): Int {
        var h = height shr 3
        if (interlaced && (h and 1) != 0) h--
        return h
    }

    /** Lê o cabeçalho de 16 bytes. */
    fun parseHeader(b: ByteArray, off: Int = 0): OmtHeader = OmtHeader(
        version = b[off].toInt() and 0xFF,
        type = b[off + 1].toInt() and 0xFF,
        timestamp = getLongLE(b, off + 2),
        metadataLength = getShortLE(b, off + 10),
        dataLength = getIntLE(b, off + 12),
    )

    /** Devolve null se o cabeçalho é válido, ou o motivo se não for. */
    fun validate(h: OmtHeader): String? {
        if (h.version != VERSION) return "versão de protocolo ${h.version} (esperava 1)"
        if (h.type != TYPE_METADATA && h.type != TYPE_VIDEO && h.type != TYPE_AUDIO) return "tipo de quadro ${h.type} desconhecido"
        if (h.dataLength < 0 || h.dataLength > MAX_FRAME_BYTES) return "quadro com ${h.dataLength} bytes (absurdo)"
        val ext = when (h.type) {
            TYPE_VIDEO -> VIDEO_EXT_LEN
            TYPE_AUDIO -> AUDIO_EXT_LEN
            else -> 0
        }
        if (h.dataLength < ext) return "quadro menor que o próprio cabeçalho (${h.dataLength} bytes)"
        if (h.metadataLength > h.dataLength - ext) return "metadados (${h.metadataLength}) maiores que o quadro (${h.dataLength})"
        return null
    }

    fun getIntLE(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or
            ((b[o + 3].toInt() and 0xFF) shl 24)

    /** Sem sinal (0..65535). */
    fun getShortLE(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    fun getLongLE(b: ByteArray, o: Int): Long {
        var v = 0L
        for (i in 7 downTo 0) v = (v shl 8) or (b[o + i].toLong() and 0xFF)
        return v
    }

    fun putIntLE(b: ByteArray, o: Int, v: Int) {
        b[o] = v.toByte()
        b[o + 1] = (v shr 8).toByte()
        b[o + 2] = (v shr 16).toByte()
        b[o + 3] = (v shr 24).toByte()
    }

    /** Tira os zeros do fim (alguns remetentes mandam o XML com terminador nulo). */
    fun metadataText(b: ByteArray, off: Int, len: Int): String {
        var end = off + len
        while (end > off && b[end - 1].toInt() == 0) end--
        return String(b, off, end - off, Charsets.UTF_8)
    }
}
