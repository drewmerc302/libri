package java.net

/** Core's URLDecoder, so encode and decode are a pair. */
typealias URLDecoder = libri.core.port.URLDecoder

/** java.net.URLEncoder: application/x-www-form-urlencoded, as Java's: letters, digits and `.-*_` stay, space is `+`, the rest `%XX` of the UTF-8 bytes. */
object URLEncoder {
    private const val HEX = "0123456789ABCDEF"

    fun encode(s: String, enc: String): String {
        if (!enc.equals("UTF-8", ignoreCase = true) && !enc.equals("UTF8", ignoreCase = true)) throw UnsupportedOperationException("Unsupported encoding: $enc")
        val out = StringBuilder(s.length)
        for (b in s.encodeToByteArray()) {
            val c = b.toInt() and 0xFF
            when {
                c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code || c in '0'.code..'9'.code || c == '.'.code || c == '-'.code || c == '*'.code || c == '_'.code -> out.append(c.toChar())
                c == ' '.code -> out.append('+')
                else -> out.append('%').append(HEX[c shr 4]).append(HEX[c and 15])
            }
        }
        return out.toString()
    }

    /** UTF-8 (the only charset the app uses). */
    fun encode(s: String, charset: libri.engine.port.Charset): String = encode(s, charset.name())
}
