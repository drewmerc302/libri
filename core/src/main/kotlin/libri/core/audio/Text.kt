package libri.core.audio

import libri.core.util.jsTrim
import libri.core.port.*
import libri.engine.port.*

/*
 * Locale-independent text decoding for the audiobook metadata readers: UTF-16 and Latin-1 by hand, UTF-8 strictly.
 */

/**
 * Windows-1252 characters for bytes 0x80-0x9F: tags labeled ISO-8859-1 are nearly always Windows-1252. The five
 * unassigned bytes map to themselves.
 */
private const val CP1252_C1 =
    "€\u0081‚ƒ„…†‡ˆ‰Š‹Œ\u008dŽ\u008f" +
        "\u0090‘’“”•–—˜™š›œ\u009džŸ"

/** ISO-8859-1, reading bytes 0x80-0x9F as Windows-1252. */
fun decodeLatin1(bytes: ByteArray): String {
    val out = CharArray(bytes.size)
    for (i in bytes.indices) {
        val b = bytes[i].toInt() and 0xff
        out[i] = if (b >= 0x80 && b < 0xa0) CP1252_C1[b - 0x80] else b.toChar()
    }
    return String(out)
}

/** UTF-8; bytes that are not valid UTF-8 are read as Latin-1 instead. */
fun decodeUtf8(bytes: ByteArray): String {
    // Java's decoder keeps a leading byte order mark; drop it.
    val bom = bytes.size >= 3 && bytes[0] == 0xef.toByte() && bytes[1] == 0xbb.toByte() && bytes[2] == 0xbf.toByte()
    val from = if (bom) 3 else 0
    return try {
        // A new decoder each time: decoders are not thread-safe. It reports bad input by default.
        Charsets.UTF_8.newDecoder().decode(ByteBuffers.wrap(bytes, from, bytes.size - from)).toString()
    } catch (_: CharacterCodingException) {
        decodeLatin1(bytes)
    }
}

/** UTF-16 without a byte order mark. An odd last byte is dropped. */
fun decodeUtf16(bytes: ByteArray, littleEndian: Boolean): String {
    val units = CharArray(bytes.size / 2)
    for (k in units.indices) {
        val first = bytes[2 * k].toInt() and 0xff
        val second = bytes[2 * k + 1].toInt() and 0xff
        units[k] = (if (littleEndian) first or (second shl 8) else (first shl 8) or second).toChar()
    }
    return String(units)
}

/** UTF-16 with a byte order mark. Without one, a zero then a non-zero byte reads big-endian, else little-endian. */
fun decodeUtf16Bom(bytes: ByteArray): String {
    val first = if (bytes.isNotEmpty()) bytes[0].toInt() and 0xff else -1
    val second = if (bytes.size > 1) bytes[1].toInt() and 0xff else -1
    if (first == 0xfe && second == 0xff) return decodeUtf16(bytes.copyOfRange(2, bytes.size), false)
    if (first == 0xff && second == 0xfe) return decodeUtf16(bytes.copyOfRange(2, bytes.size), true)
    return decodeUtf16(bytes, !(first == 0 && second != 0))
}

/** The text up to its first NUL, without stray byte order marks or outer whitespace. */
fun cleanText(text: String): String {
    val nul = text.indexOf('\u0000')
    val head = if (nul < 0) text else text.substring(0, nul)
    return jsTrim(head.replace("﻿", ""))
}
