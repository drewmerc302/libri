package android.graphics.text

/** Only the strategy constants: the text layer (android.text.StaticLayout) takes them; there is no separate line breaker here. */
class LineBreaker private constructor() {
    companion object {
        const val BREAK_STRATEGY_SIMPLE = 0
        const val BREAK_STRATEGY_HIGH_QUALITY = 1
        const val BREAK_STRATEGY_BALANCED = 2
        const val HYPHENATION_FREQUENCY_NONE = 0
        const val HYPHENATION_FREQUENCY_NORMAL = 1
        const val HYPHENATION_FREQUENCY_FULL = 2
        const val JUSTIFICATION_MODE_NONE = 0
        const val JUSTIFICATION_MODE_INTER_WORD = 1
    }
}
