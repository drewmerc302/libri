// Fixes from the phase 1-2 review: the zlib Inflater letting out output it still holds when its input is used up, decoding
// that replaces only the bad bytes, and a file source that is safe after close.
@file:OptIn(ExperimentalForeignApi::class)

package libri.engine.port

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import libri.engine.io.FileSource
import platform.Foundation.NSTemporaryDirectory
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fwrite
import platform.zlib.Z_OK
import platform.zlib.compress2
import platform.zlib.compressBound
import platform.zlib.uLongfVar
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class IoFixesTest {
    private fun deflate(data: ByteArray): ByteArray = memScoped {
        val out = ByteArray(compressBound(data.size.convert()).toInt())
        val outLen = alloc<uLongfVar>().apply { value = out.size.convert() }
        val r = out.usePinned { o -> data.usePinned { d -> compress2(o.addressOf(0).reinterpret(), outLen.ptr, d.addressOf(0).reinterpret(), data.size.convert(), 9) } }
        assertEquals(Z_OK, r)
        out.copyOf(outLen.value.toInt())
    }

    /** The callers' loop (PdfObjects.inflate, Zip, Woff): stop when finished, or when nothing came and input is wanted. */
    private fun inflateAll(packed: ByteArray, chunk: Int): ByteArray {
        val inf = Inflater()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(chunk)
        try {
            inf.setInput(packed)
            while (!inf.finished()) {
                val n = inf.inflate(buf, 0, buf.size)
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
                out.write(buf, 0, n)
            }
        } finally { inf.end() }
        return out.toByteArray()
    }

    @Test fun everyByteComesOutWhateverTheOutputChunk() {
        val rnd = Random(7)
        // Text-like data compresses into long matches, so a chunk often fills mid-match with all input already read.
        val words = listOf("the ", "page ", "ink ", "paper ", "reader ", "of ", "and ")
        val text = buildString { repeat(40_000) { append(words[rnd.nextInt(words.size)]) } }.encodeToByteArray()
        val packed = deflate(text)
        for (chunk in listOf(1, 7, 64, 1000, 4096, 65_536, text.size)) {
            assertContentEquals(text, inflateAll(packed, chunk), "chunk $chunk")
        }
    }

    @Test fun aBadByteBecomesOneReplacementAndTheRestIsKept() {
        val cp1251 = charsetForName("windows-1251")
        // 0x98 has no character in windows-1251.
        val bytes = byteArrayOf(0xCF.toByte(), 0xF0.toByte(), 0xE8.toByte(), 0x98.toByte(), 0xE2.toByte(), 0xE5.toByte(), 0xF2.toByte())
        assertEquals("При\uFFFDвет", decodeBytes(bytes, 0, bytes.size, cp1251))
    }

    @Test fun aClosedSourceThrowsAndClosingTwiceIsHarmless() {
        val path = NSTemporaryDirectory() + "libri-filesource-test.bin"
        val f = fopen(path, "wb")!!
        val data = ByteArray(100) { it.toByte() }
        data.usePinned { fwrite(it.addressOf(0), 1u, data.size.convert(), f) }
        fclose(f)
        val src = FileSource(path)
        assertEquals(100L, src.size)
        val into = ByteArray(10)
        assertEquals(10, src.read(90, into, 0, 10))
        assertTrue(into.contentEquals(data.copyOfRange(90, 100)))
        assertFailsWith<IllegalArgumentException> { src.read(0, into, 5, 10) }
        src.close()
        src.close()
        assertFailsWith<IOException> { src.read(0, into, 0, 10) }
    }
}
