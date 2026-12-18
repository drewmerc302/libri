package android.net

import java.io.File

/**
 * android.net.Uri: an address split into scheme, authority, path, query and fragment (RFC 3986), the path and query
 * percent-decoded when read as Android's are. Immutable.
 */
class Uri private constructor(private val text: String) {
    private val schemeValue: String?
    private val authorityValue: String?
    private val pathValue: String?
    private val queryValue: String?
    private val fragmentValue: String?

    init {
        var rest = text
        fragmentValue = rest.indexOf('#').let { i -> if (i < 0) null else rest.substring(i + 1).also { rest = rest.substring(0, i) } }
        val colon = rest.indexOf(':')
        val firstOther = rest.indexOfFirst { it == '/' || it == '?' }.let { if (it < 0) Int.MAX_VALUE else it }
        schemeValue = if (colon > 0 && colon < firstOther) rest.substring(0, colon).also { rest = rest.substring(colon + 1) } else null
        queryValue = rest.indexOf('?').let { i -> if (i < 0) null else rest.substring(i + 1).also { rest = rest.substring(0, i) } }
        if (rest.startsWith("//")) {
            val end = rest.indexOf('/', 2).let { if (it < 0) rest.length else it }
            authorityValue = rest.substring(2, end)
            rest = rest.substring(end)
        } else authorityValue = null
        pathValue = rest.ifEmpty { null }
    }

    val scheme: String? get() = schemeValue
    fun getScheme(): String? = schemeValue

    val encodedAuthority: String? get() = authorityValue
    val authority: String? get() = authorityValue?.let { decode(it) }
    fun getAuthority(): String? = authority

    private val hostPort: String? get() = authorityValue?.substringAfterLast('@')
    val host: String? get() = hostPort?.let { if (it.startsWith("[")) it.substringBefore(']') + "]" else it.substringBefore(':') }?.ifEmpty { null }
    fun getHost(): String? = host
    val port: Int get() = hostPort?.takeIf { !it.endsWith("]") }?.substringAfter(':', "")?.toIntOrNull() ?: -1
    fun getPort(): Int = port

    val encodedPath: String? get() = pathValue
    val path: String? get() = pathValue?.let { decode(it) }
    fun getPath(): String? = path

    val encodedQuery: String? get() = queryValue
    val query: String? get() = queryValue?.let { decode(it) }
    fun getQuery(): String? = query

    val encodedFragment: String? get() = fragmentValue
    val fragment: String? get() = fragmentValue?.let { decode(it) }
    fun getFragment(): String? = fragment

    /** The path's parts, percent-decoded, none empty. */
    val pathSegments: List<String> get() = (pathValue ?: "").split('/').filter { it.isNotEmpty() }.map { decode(it) }
    fun getPathSegments(): List<String> = pathSegments

    val lastPathSegment: String? get() = pathSegments.lastOrNull()
    fun getLastPathSegment(): String? = lastPathSegment

    fun getQueryParameter(key: String): String? {
        for (pair in (queryValue ?: return null).split('&')) {
            if (decode(pair.substringBefore('=').replace('+', ' ')) == key) {
                return if (pair.contains('=')) decode(pair.substringAfter('=').replace('+', ' ')) else ""
            }
        }
        return null
    }

    val isAbsolute: Boolean get() = schemeValue != null
    fun isAbsolute(): Boolean = isAbsolute
    val isRelative: Boolean get() = schemeValue == null
    fun isRelative(): Boolean = isRelative
    /** An address with an authority or a path that starts with a slash: not an opaque "scheme:part". */
    val isHierarchical: Boolean get() = schemeValue == null || authorityValue != null || pathValue?.startsWith("/") == true
    fun isHierarchical(): Boolean = isHierarchical

    override fun toString(): String = text
    override fun equals(other: Any?): Boolean = other is Uri && other.text == text
    override fun hashCode(): Int = text.hashCode()

    companion object {
        val EMPTY = Uri("")

        fun parse(uriString: String): Uri = Uri(uriString)

        /** A `file:` address for the path. */
        fun fromFile(file: File): Uri = Uri("file://" + encode(file.getAbsoluteFile().getPath(), "/"))

        fun withAppendedPath(base: Uri, pathSegment: String): Uri {
            val s = base.text
            val at = s.indexOfFirst { it == '?' || it == '#' }.let { if (it < 0) s.length else it }
            return Uri(s.substring(0, at).trimEnd('/') + "/" + encode(pathSegment) + s.substring(at))
        }

        /** Percent-encoding of every byte but letters, digits, `_-!.~'()*` and the characters in `allow`. */
        fun encode(s: String?, allow: String? = null): String {
            if (s == null) return ""
            val sb = StringBuilder()
            for (b in s.encodeToByteArray()) {
                val v = b.toInt() and 0xFF
                val c = v.toChar()
                if (v < 128 && (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "_-!.~'()*" || (allow != null && c in allow))) sb.append(c)
                else sb.append('%').append("0123456789ABCDEF"[v shr 4]).append("0123456789ABCDEF"[v and 0xF])
            }
            return sb.toString()
        }

        /** Percent-decoding; a `%` not followed by two hex digits is kept. */
        fun decode(s: String?): String {
            if (s == null) return ""
            if (!s.contains('%')) return s
            val raw = s.encodeToByteArray()
            val out = ByteArray(raw.size)
            var n = 0
            var i = 0
            while (i < raw.size) {
                val b = raw[i].toInt()
                if (b == '%'.code && i + 2 < raw.size) {
                    val h = hex(raw[i + 1].toInt()); val l = hex(raw[i + 2].toInt())
                    if (h >= 0 && l >= 0) { out[n++] = ((h shl 4) or l).toByte(); i += 3; continue }
                }
                out[n++] = raw[i]; i++
            }
            return out.decodeToString(0, n)
        }

        private fun hex(c: Int): Int = when (c) { in 48..57 -> c - 48; in 97..102 -> c - 87; in 65..70 -> c - 55; else -> -1 }
    }
}
