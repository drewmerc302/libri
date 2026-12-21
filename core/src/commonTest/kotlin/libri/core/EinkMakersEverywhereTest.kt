package libri.core

import libri.core.reader.isEinkMaker
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * isEinkMaker on every target, not only the JVM (EinkMakersTest): its name splitting is a regex, and Kotlin/Native's
 * regex lacks some classes the JVM's has (`\p{N}` among them), which fails only when the file is first used.
 */
class EinkMakersEverywhereTest {
    @Test fun makersAreFoundInNamesOfSeveralWords() {
        assertTrue(isEinkMaker("ONYX International"))
        assertTrue(isEinkMaker("Hanvon-Tech"))
        assertTrue(isEinkMaker("inkBOOK 2"))
        assertFalse(isEinkMaker("Apple"))
        assertFalse(isEinkMaker("onyxware"))
    }
}
