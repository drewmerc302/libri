package android.speech.tts

import java.util.Locale
import platform.AVFAudio.AVSpeechSynthesisVoice
import platform.AVFAudio.AVSpeechSynthesisVoiceQualityEnhanced
import platform.AVFAudio.AVSpeechSynthesisVoiceQualityPremium

/**
 * android.speech.tts.Voice, made from the voices AVSpeechSynthesizer has. `name` is the voice's identifier (what the app
 * keeps to ask for the same voice later). Every iOS voice is on the device, so none needs the network.
 */
class Voice(
    val name: String,
    val locale: Locale,
    val quality: Int,
    val latency: Int,
    val isNetworkConnectionRequired: Boolean,
    val features: Set<String>?,
) {
    fun getName(): String = name
    fun getLocale(): Locale = locale
    fun getQuality(): Int = quality
    fun getLatency(): Int = latency
    fun getFeatures(): Set<String>? = features

    /** The voice's AVSpeechSynthesisVoice identifier, for the speech layer. */
    val identifier: String get() = name

    override fun toString(): String = "Voice[Name: $name, locale: $locale, quality: $quality]"
    override fun equals(other: Any?): Boolean = other is Voice && other.name == name
    override fun hashCode(): Int = name.hashCode()

    companion object {
        const val QUALITY_VERY_LOW = 100
        const val QUALITY_LOW = 200
        const val QUALITY_NORMAL = 300
        const val QUALITY_HIGH = 400
        const val QUALITY_VERY_HIGH = 500
        const val LATENCY_VERY_LOW = 100
        const val LATENCY_LOW = 200
        const val LATENCY_NORMAL = 300
        const val LATENCY_HIGH = 400
        const val LATENCY_VERY_HIGH = 500

        /** The voices installed on this device (the system's, enhanced and premium downloads included). */
        fun installed(): List<Voice> = AVSpeechSynthesisVoice.speechVoices().mapNotNull { v ->
            val av = v as? AVSpeechSynthesisVoice ?: return@mapNotNull null
            val tag = av.language ?: return@mapNotNull null
            val quality = when (av.quality) {
                AVSpeechSynthesisVoiceQualityPremium -> QUALITY_VERY_HIGH
                AVSpeechSynthesisVoiceQualityEnhanced -> QUALITY_HIGH
                else -> QUALITY_NORMAL
            }
            Voice(av.identifier, Locale.forLanguageTag(tag), quality, LATENCY_NORMAL, false, emptySet())
        }
    }
}
