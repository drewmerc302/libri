// java.nio.charset.StandardCharsets as the app names it with no import (`Charsets.UTF_8`, `String(bytes, Charsets.ISO_8859_1)`),
// on the engine's Charset, which :core and :engine decode with. See docs/ios/droid-jvm.md.
package kotlin.text

import libri.engine.port.Charset
import libri.engine.port.decodeBytes
import libri.engine.port.encodeString
import libri.core.port.uppercase as coreUppercase
import libri.core.port.lowercase as coreLowercase

typealias Charsets = libri.engine.port.Charsets

fun String(bytes: ByteArray): String = decodeBytes(bytes, 0, bytes.size, Charsets.UTF_8)
fun String(bytes: ByteArray, charset: Charset): String = decodeBytes(bytes, 0, bytes.size, charset)
fun String(bytes: ByteArray, offset: Int, length: Int, charset: Charset): String = decodeBytes(bytes, offset, length, charset)
fun String.toByteArray(charset: Charset = Charsets.UTF_8): ByteArray = encodeString(this, charset)

/** java.lang.String.codePointAt: the code point at the index, a surrogate pair read as one. */
fun String.codePointAt(index: Int): Int = libri.engine.port.Character.codePointAt(this, index)

/** The locale's case mapping (core's, on Foundation): `"i".uppercase(Locale("tr"))` is "İ". */
fun String.uppercase(locale: libri.core.port.Locale): String = coreUppercase(locale)
fun String.lowercase(locale: libri.core.port.Locale): String = coreLowercase(locale)
