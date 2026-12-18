package libri.app.platform

import kotlin.test.Test
import kotlin.test.assertEquals

class TranslationLanguagesTest {
    @Test
    fun oneCodePerLanguage() {
        val apple = listOf("ar", "da", "en", "en-AU", "en-GB", "nl", "pt-BR", "pt-PT", "zh-Hans", "zh-Hant")
        assertEquals(listOf("ar", "da", "en", "nl", "pt-BR", "zh-Hans"), Translation.oneEach(apple))
    }

    @Test
    fun theBareCodeWinsEvenWhenAVariantComesFirst() {
        assertEquals(listOf("en"), Translation.oneEach(listOf("en-AU", "en")))
    }
}
