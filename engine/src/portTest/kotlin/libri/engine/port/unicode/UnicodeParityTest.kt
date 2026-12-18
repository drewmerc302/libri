package libri.engine.port.unicode

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * The generated tables against java.lang.Character, for every code point (the Apple port answers from the tables).
 * Character's data is the running JDK's Unicode version, so these compare only on the JDK the tables were made from.
 */
class UnicodeParityTest {
    @Before fun onTheTablesJdk() {
        assumeTrue("the tables are JDK ${UnicodeTables.JDK}'s", Runtime.version().feature() == UnicodeTables.JDK)
    }

    @Test fun typeLetterOrDigitAndLowerCaseEqualJavaForEveryCodePoint() {
        var wrong = 0
        for (cp in 0..0x10FFFF) {
            val ok = UnicodeData.type(cp) == Character.getType(cp) &&
                UnicodeData.isLetterOrDigit(cp) == Character.isLetterOrDigit(cp) &&
                UnicodeData.isLowerCase(cp) == Character.isLowerCase(cp)
            if (!ok && wrong++ < 10) println("U+%04X type %d vs java %d".format(cp, UnicodeData.type(cp), Character.getType(cp)))
        }
        assertEquals(0, wrong)
    }

    @Test fun digitEqualsJavaForEveryCodePointAndRadix() {
        var wrong = 0
        for (cp in 0..0x10FFFF) for (radix in intArrayOf(1, 2, 8, 10, 11, 16, 36, 37)) {
            if (UnicodeData.digit(cp, radix) != Character.digit(cp, radix) && wrong++ < 10) println("digit U+%04X radix %d".format(cp, radix))
        }
        assertEquals(0, wrong)
    }

    @Test fun toLowerCaseEqualsJavaForEveryCodePoint() {
        var wrong = 0
        for (cp in 0..0x10FFFF) {
            if (UnicodeData.toLowerCase(cp) != Character.toLowerCase(cp) && wrong++ < 10) println("lower U+%04X".format(cp))
        }
        assertEquals(0, wrong)
    }

    /** The common `Character` the engine imports (libri.engine.port) answers as java.lang.Character does, char by char. */
    @Test fun portCharacterEqualsJavaForEveryChar() {
        var wrong = 0
        for (code in 0..0xFFFF) {
            val c = code.toChar()
            val ok = libri.engine.port.Character.getType(c) == java.lang.Character.getType(c) &&
                libri.engine.port.Character.isLetterOrDigit(c) == java.lang.Character.isLetterOrDigit(c) &&
                libri.engine.port.Character.isLowerCase(c) == java.lang.Character.isLowerCase(c) &&
                libri.engine.port.Character.isWhitespace(c) == java.lang.Character.isWhitespace(c) &&
                libri.engine.port.Character.toLowerCase(c) == java.lang.Character.toLowerCase(c) &&
                libri.engine.port.Character.digit(c, 16) == java.lang.Character.digit(c, 16)
            if (!ok && wrong++ < 10) println("port Character U+%04X".format(code))
        }
        assertEquals(0, wrong)
    }

    /** Character.isWhitespace from the table's type alone (what the common code does off the JVM) equals Java's. */
    @Test fun whitespaceFromTableEqualsJava() {
        var wrong = 0
        for (code in 0..0xFFFF) {
            val t = UnicodeData.type(code)
            val c = code.toChar()
            val fromTable = when (c) {
                '\t', '\n', '\u000B', '\u000C', '\r', '\u001C', '\u001D', '\u001E', '\u001F' -> true
                '\u00A0', '\u2007', '\u202F' -> false
                else -> t == 12 || t == 13 || t == 14
            }
            if (fromTable != java.lang.Character.isWhitespace(c)) wrong++
        }
        assertEquals(0, wrong)
    }
}
