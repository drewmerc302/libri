package libri.core.library

import libri.core.port.*
import libri.engine.port.*

private val TREE = Regex("/tree/([^/]+)")

/** A tree URI ("…/tree/primary%3ABooks%2FFantasy") as "Internal storage › Books › Fantasy"; other URIs just decoded. */
fun folderPath(uri: String): String {
    val tree = TREE.find(uri)?.groupValues?.get(1) ?: return safeDecode(uri)
    val id = safeDecode(tree)
    val colon = id.indexOf(':')
    val volume = if (colon >= 0) id.substring(0, colon) else ""
    val path = if (colon >= 0) id.substring(colon + 1) else id
    val place = when {
        volume == "primary" -> "Internal storage"
        volume == "home" -> "Documents"
        volume.isNotEmpty() -> "SD card"
        else -> ""
    }
    return (listOf(place) + path.split('/')).filter { it.isNotEmpty() }.joinToString(" › ")
}

/** %XX escapes decoded as UTF-8 (decodeURIComponent); a broken escape or bad UTF-8 gives the text back as it is. */
private fun safeDecode(s: String): String {
    if (s.indexOf('%') < 0) return s
    val out = StringBuilder(s.length)
    val bytes = ByteArray(s.length / 3)
    var i = 0
    while (i < s.length) {
        if (s[i] != '%') {
            out.append(s[i++])
            continue
        }
        // A run of escapes is decoded together: a non-ASCII letter spans several.
        var count = 0
        while (i < s.length && s[i] == '%') {
            if (i + 2 >= s.length) return s
            val high = hex(s[i + 1])
            val low = hex(s[i + 2])
            if (high < 0 || low < 0) return s
            bytes[count++] = (high * 16 + low).toByte()
            i += 3
        }
        try {
            out.append(Charsets.UTF_8.newDecoder().decode(ByteBuffers.wrap(bytes, 0, count)))
        } catch (e: CharacterCodingException) {
            return s
        }
    }
    return out.toString()
}

private fun hex(c: Char): Int = when (c) {
    in '0'..'9' -> c - '0'
    in 'a'..'f' -> c - 'a' + 10
    in 'A'..'F' -> c - 'A' + 10
    else -> -1
}
