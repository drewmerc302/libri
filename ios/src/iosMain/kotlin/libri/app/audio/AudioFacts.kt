@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package libri.app.audio

import android.content.Context
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import libri.core.platform.ChapterMark
import libri.core.platform.FileRef
import libri.core.platform.Files
import libri.core.platform.FolderRef
import libri.core.port.ByteBuffers
import platform.AVFoundation.AVMetadataCommonKeyAlbumName
import platform.AVFoundation.AVMetadataCommonKeyArtist
import platform.AVFoundation.AVMetadataCommonKeyArtwork
import platform.AVFoundation.AVMetadataCommonKeyTitle
import platform.AVFoundation.AVMetadataItem
import platform.AVFoundation.AVTimedMetadataGroup
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.chapterMetadataGroupsBestMatchingPreferredLanguages
import platform.AVFoundation.commonMetadata
import platform.AVFoundation.commonKey
import platform.AVFoundation.stringValue
import platform.AVFoundation.dataValue
import platform.AVFoundation.duration
import platform.CoreMedia.CMTimeGetSeconds
import platform.Foundation.NSData
import platform.Foundation.NSLocale
import platform.Foundation.preferredLanguages
import platform.posix.memcpy

/**
 * What an audio file says of itself through AVFoundation (AVURLAsset), for what core's readers (Id3, Mp4) do not give:
 * each file's length, and the picture inside a FLAC or Ogg file; or a picture beside a folder audiobook's files. Every
 * call blocks: never on the main thread. Same class and members as the Android one (MediaMetadataRetriever there).
 */
class AudioFacts(@Suppress("unused") private val context: Context, private val files: Files) {
    /** A file's length in ms, or -1 when the phone cannot say. */
    fun durationOf(uri: String): Long = assetOf(uri)?.let { lengthOf(it) } ?: -1L

    /** The picture inside a file, or null. */
    fun pictureOf(file: FileRef): ByteArray? = assetOf(file.uri)?.let { pictureIn(it.commonMetadata().filterIsInstance<AVMetadataItem>()) }

    /**
     * A picture beside a folder audiobook's files: in its own folder (`dir`, "" for the picked folder's top), the one named
     * cover, folder or front, else the only picture there. Null when there is none.
     */
    fun pictureNear(folder: FolderRef, dir: String): ByteArray? {
        val pictures = files.scan(folder, PICTURE_TYPES).filter { parentOf(it.path ?: it.name) == dir }
        if (pictures.isEmpty()) return null
        val named = pictures.firstOrNull { p -> p.name.substringBeforeLast('.').lowercase() in PICTURE_NAMES }
        val chosen = named ?: pictures.singleOrNull() ?: return null
        return files.open(chosen.uri)?.use { channel ->
            val size = channel.size()
            if (size <= 0 || size > MAX_PICTURE_BYTES) return@use null
            val buffer = ByteBuffers.allocate(size.toInt())
            while (buffer.hasRemaining() && channel.read(buffer) > 0) Unit
            buffer.array()
        }
    }

    /**
     * Not in the Android class (core's Id3 and Mp4 readers give these there): the file's tags, length, chapters (an M4B's
     * chapter track, or the ID3 CHAP frames) and picture as AVFoundation reads them. Null when the file cannot be read.
     */
    fun metadataOf(uri: String): AudioMetadata? {
        val asset = assetOf(uri) ?: return null
        val common = asset.commonMetadata().filterIsInstance<AVMetadataItem>()
        val chapters = asset.chapterMetadataGroupsBestMatchingPreferredLanguages(NSLocale.preferredLanguages).filterIsInstance<AVTimedMetadataGroup>()
            .map { group ->
                val title = group.items.filterIsInstance<AVMetadataItem>().firstOrNull { it.commonKey == AVMetadataCommonKeyTitle }?.stringValue ?: ""
                val start = group.timeRange.useContents { CMTimeGetSeconds(start.readValue()) }
                ChapterMark(title, (start * 1000.0).toLong())
            }
        return AudioMetadata(
            durationMs = lengthOf(asset),
            title = stringIn(common, AVMetadataCommonKeyTitle!!),
            artist = stringIn(common, AVMetadataCommonKeyArtist!!),
            album = stringIn(common, AVMetadataCommonKeyAlbumName!!),
            chapters = chapters,
            picture = pictureIn(common),
        )
    }

    /** What [metadataOf] found; a tag the file does not have is null, chapters empty. */
    class AudioMetadata(
        val durationMs: Long,
        val title: String?,
        val artist: String?,
        val album: String?,
        val chapters: List<ChapterMark>,
        val picture: ByteArray?,
    )

    private fun assetOf(uri: String): AVURLAsset? {
        val url = AudioUris.url(uri) ?: return null
        return AVURLAsset.URLAssetWithURL(url, options = null)
    }

    private fun lengthOf(asset: AVURLAsset): Long {
        val s = CMTimeGetSeconds(asset.duration)
        return if (s.isNaN() || s.isInfinite() || s <= 0.0) -1L else (s * 1000.0).toLong()
    }

    private fun stringIn(items: List<AVMetadataItem>, key: String): String? =
        items.firstOrNull { it.commonKey == key }?.stringValue?.takeIf { it.isNotEmpty() }

    private fun pictureIn(items: List<AVMetadataItem>): ByteArray? =
        items.firstOrNull { it.commonKey == AVMetadataCommonKeyArtwork }?.dataValue?.toByteArray()?.takeIf { it.isNotEmpty() }

    private fun parentOf(path: String): String {
        val slash = path.lastIndexOf('/')
        return if (slash > 0) path.substring(0, slash) else ""
    }

    private fun NSData.toByteArray(): ByteArray {
        val n = length.toInt()
        val out = ByteArray(n)
        if (n > 0) out.usePinned { memcpy(it.addressOf(0), bytes, n.toULong()) }
        return out
    }

    private companion object {
        val PICTURE_TYPES = listOf("jpg", "jpeg", "png", "webp")
        val PICTURE_NAMES = setOf("cover", "folder", "front", "albumart", "albumartlarge")
        const val MAX_PICTURE_BYTES = 16L * 1024 * 1024
    }
}
