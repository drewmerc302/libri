// java.util.Formatter's printf, the conversions the app's format strings use: %d %s %S %f %x %X %c %b %n %% with the flags
// - + space 0 , ( and a width and precision. Declared in kotlin.text, which Kotlin/Native default-imports, because the
// app writes `String.format(Locale.US, "%.1f", x)` and `"%,d".format(Locale.UK, n)` with no import. Decimal and grouping
// separators are '.' and ',' in every locale (the app formats numbers for English locales only). Rounding of %f is Java's:
// half up on the shortest decimal text of the double. See docs/ios/droid-jvm.md.
package kotlin.text

import libri.core.port.BigDecimal
import libri.core.port.Locale
import libri.core.port.RoundingMode

fun String.Companion.format(format: String, vararg args: Any?): String = formatJava(format, args)
fun String.Companion.format(locale: Locale?, format: String, vararg args: Any?): String = formatJava(format, args)
fun String.format(vararg args: Any?): String = formatJava(this, args)
fun String.format(locale: Locale?, vararg args: Any?): String = formatJava(this, args)

private class Spec(val flags: String, val width: Int, val precision: Int, val conversion: Char)

private fun fail(message: String): Nothing = throw IllegalArgumentException(message)

internal fun formatJava(format: String, args: Array<out Any?>): String {
    val out = StringBuilder()
    var i = 0
    var next = 0
    while (i < format.length) {
        val c = format[i]
        if (c != '%') { out.append(c); i++; continue }
        i++
        if (i >= format.length) fail("UnknownFormatConversionException: Conversion = '%'")
        // %[index$][flags][width][.precision]conversion
        var j = i
        while (j < format.length && format[j].isDigit()) j++
        var index = -1
        if (j < format.length && format[j] == '$' && j > i) { index = format.substring(i, j).toInt() - 1; i = j + 1 }
        val flagsStart = i
        while (i < format.length && format[i] in "-+ 0,(#") i++
        val flags = format.substring(flagsStart, i)
        val widthStart = i
        while (i < format.length && format[i].isDigit()) i++
        val width = if (i > widthStart) format.substring(widthStart, i).toInt() else -1
        var precision = -1
        if (i < format.length && format[i] == '.') {
            i++
            val p = i
            while (i < format.length && format[i].isDigit()) i++
            if (i == p) fail("IllegalFormatPrecisionException")
            precision = format.substring(p, i).toInt()
        }
        if (i >= format.length) fail("UnknownFormatConversionException: Conversion = '%'")
        val conv = format[i++]
        val spec = Spec(flags, width, precision, conv)
        when (conv) {
            '%' -> out.append(pad("%", spec))
            'n' -> out.append('\n')
            else -> {
                val at = if (index >= 0) index else next++
                if (at >= args.size) fail("MissingFormatArgumentException: Format specifier '%${format.substring(flagsStart, i)}'")
                out.append(convert(args[at], spec))
            }
        }
    }
    return out.toString()
}

private fun pad(text: String, spec: Spec): String {
    if (spec.width <= text.length) return text
    val fill = " ".repeat(spec.width - text.length)
    return if ('-' in spec.flags) text + fill else fill + text
}

private fun convert(arg: Any?, spec: Spec): String = when (spec.conversion) {
    's', 'S' -> {
        var s = arg.toString()
        if (spec.precision >= 0 && spec.precision < s.length) s = s.substring(0, spec.precision)
        pad(if (spec.conversion == 'S') s.uppercase() else s, spec)
    }
    'b', 'B' -> pad((if (arg == null) false else arg as? Boolean ?: true).toString(), spec)
    'c', 'C' -> pad(when (arg) {
        null -> "null"
        is Char -> arg.toString()
        is Int -> libri.engine.port.Character.toChars(arg).concatToString()
        else -> fail("IllegalFormatConversionException: c != ${arg::class.simpleName}")
    }, spec)
    'd' -> if (arg == null) pad("null", spec) else number(arg, spec)
    'x', 'X' -> {
        val hex = when (arg) {
            null -> "null"
            is Int -> arg.toUInt().toString(16)
            is Long -> arg.toULong().toString(16)
            is Short -> (arg.toInt() and 0xFFFF).toString(16)
            is Byte -> (arg.toInt() and 0xFF).toString(16)
            else -> fail("IllegalFormatConversionException: x != ${arg::class.simpleName}")
        }
        val shown = if ('#' in spec.flags) "0x$hex" else hex
        val text = if ('0' in spec.flags && spec.width > shown.length) "0".repeat(spec.width - shown.length) + shown else shown
        pad(if (spec.conversion == 'X') text.uppercase() else text, spec)
    }
    'f' -> if (arg == null) pad("null", spec) else fixed(arg, spec)
    else -> fail("UnknownFormatConversionException: Conversion = '${spec.conversion}'")
}

/** %d: an integer, with the sign, grouping and zero-padding flags. */
private fun number(arg: Any, spec: Spec): String {
    val value: Long = when (arg) {
        is Int -> arg.toLong()
        is Long -> arg
        is Short -> arg.toLong()
        is Byte -> arg.toLong()
        else -> fail("IllegalFormatConversionException: d != ${arg::class.simpleName}")
    }
    val negative = value < 0
    var digits = if (negative) value.toString().substring(1) else value.toString()
    if (',' in spec.flags) digits = group(digits)
    return signed(digits, negative, spec)
}

/** %f: Java's HALF_UP rounding of the double's shortest decimal text to `precision` places (6 when none). */
private fun fixed(arg: Any, spec: Spec): String {
    val d: Double = when (arg) {
        is Double -> arg
        is Float -> arg.toDouble()
        else -> fail("IllegalFormatConversionException: f != ${arg::class.simpleName}")
    }
    if (d.isNaN()) return pad("NaN", spec)
    if (d.isInfinite()) return pad(if (d > 0) (if ('+' in spec.flags) "+Infinity" else "Infinity") else if ('(' in spec.flags) "(Infinity)" else "-Infinity", spec)
    val places = if (spec.precision >= 0) spec.precision else 6
    val negative = d < 0 || (d == 0.0 && 1.0 / d < 0)
    var text = BigDecimal(kotlin.math.abs(d).toString()).setScale(places, RoundingMode.HALF_UP).toPlainString()
    if (',' in spec.flags) {
        val whole = text.substringBefore('.')
        text = group(whole) + (if ('.' in text) "." + text.substringAfter('.') else "")
    }
    return signed(text, negative, spec)
}

private fun group(digits: String): String {
    val sb = StringBuilder()
    for ((k, ch) in digits.withIndex()) {
        if (k > 0 && (digits.length - k) % 3 == 0) sb.append(',')
        sb.append(ch)
    }
    return sb.toString()
}

private fun signed(digits: String, negative: Boolean, spec: Spec): String {
    val parens = negative && '(' in spec.flags
    val sign = when {
        negative -> if (parens) "(" else "-"
        '+' in spec.flags -> "+"
        ' ' in spec.flags -> " "
        else -> ""
    }
    val tail = if (parens) ")" else ""
    val body = sign + digits + tail
    if ('0' in spec.flags && spec.width > body.length && '-' !in spec.flags) {
        return sign + "0".repeat(spec.width - body.length) + digits + tail
    }
    return pad(body, spec)
}
