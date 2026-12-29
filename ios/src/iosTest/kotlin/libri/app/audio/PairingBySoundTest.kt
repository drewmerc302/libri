package libri.app.audio

import libri.core.port.CoreResources
import libri.core.sync.Pairing
import libri.core.sync.SyncParallel
import libri.core.sync.beads.BeadText
import libri.core.sync.beads.Beads
import libri.core.sync.beads.Hearing
import libri.core.sync.beads.HearingLoops
import libri.core.sync.beads.Letters
import libri.core.sync.beads.PartSearch
import libri.core.sync.beads.PlainHearing
import libri.core.util.Hash
import java.io.File
import java.util.Random
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.measureTime

/** The pairing by the sound as iOS runs it: Android's C loops built into the app, and Android's kept files gone on from. The rest is tested on the JVM (FillingTest, BeadsTest). */
class PairingBySoundTest {
    private val root: String = run {
        var dir = platform.Foundation.NSProcessInfo.processInfo.arguments.first().toString()
        while (dir.contains('/')) {
            if (File(dir, "settings.gradle.kts").exists()) return@run dir
            dir = dir.substringBeforeLast('/')
        }
        error("The repository root was not found")
    }
    private val beside = SyncParallel { count, task ->
        val next = java.util.concurrent.atomic.AtomicInteger(0)
        List(4) { thread { while (true) { val i = next.getAndIncrement(); if (i >= count) break; task(i) } } }.forEach { it.join() }
    }

    @Test fun theLoopsInCGiveThePlainOnesNumbers() {
        CoreResources.root = "$root/core/src/main/resources/libri"
        assertTrue(FastRows.agrees())
        assertTrue(FastHearing.agrees())
        val made = Random(2)
        val x = ShortArray(16_000 * 20) { (made.nextGaussian() * 3000).toInt().toShort() }
        val alone = SyncParallel { n, task -> for (i in 0 until n) task(i) }
        fun time(loops: HearingLoops) = measureTime { Hearing.SHIPPED.scores(x, 0, Hearing.framesOf(x.size.toLong()), alone, loops) }
        println("twenty seconds heard on one core: C ${time(FastHearing)}, plain ${time(PlainHearing)}")
    }

    private val one: Pair<BookText, ByteArray> = run {
        val r = Random(1)
        val parts = listOf("ba", "ren", "sho", "tik", "mal", "usi", "the", "gor", "an", "ple", "cho", "wist", "ado", "zem", "ik", "lun", "fra", "est", "ov", "jin")
        val lines = List(520) { (0 until 5 + r.nextInt(12)).joinToString(" ") { (0..r.nextInt(3)).joinToString("") { parts[r.nextInt(parts.size)] } } + "." }
        val text = BookText("en", BeadText(lines, Letters.ENGLISH), listOf(520), listOf(lines.sumOf { it.length + 1 }), -1)
        val kind = text.beads.kind
        val held = IntArray(kind.size) { 2 + r.nextInt(5) }
        val scores = ByteArray(held.sum() * Beads.KINDS)
        var f = 0
        for (b in kind.indices) repeat(held[b]) {
            val heard = if (r.nextInt(100) < 80) kind[b].toInt() else r.nextInt(Beads.KINDS)
            for (k in 0 until Beads.KINDS) scores[f * Beads.KINDS + k] = Hearing.kept((if (k == heard) 0.45 + 0.4 * r.nextDouble() else 0.15 * r.nextDouble()).toFloat())
            f++
        }
        text to scores
    }
    private val frames get() = one.second.size / Beads.KINDS

    private fun pair(made: Long, audio: String) = Pairing(audio, "b$made", made, 1.0, "", "en", 15.0, emptyList(), listOf(100), "book", "audio", mapped = true)

    private inner class Sound(maps: Maps, val stop: () -> Boolean, val told: (IntRange) -> Unit) : HeardSound {
        override val scores = ByteArray(one.second.size)
        private val kept = HeardFile(maps.heardFile("a1"), "k", listOf(9L), frames, older = "k")
        override val before = kept.read(scores)
        override val unpackS = 0.0
        override val hearS = 0.0
        override val decoders = 1
        override val lastWaitS = 0.0
        override val lastHearS = 0.0
        override fun hear(parallel: SyncParallel, next: () -> IntRange?, heard: (IntRange) -> Unit, givesWay: () -> Boolean): Boolean {
            while (true) {
                val r = next() ?: return false
                if (stop()) return false
                val got = one.second.copyOfRange(r.first * Beads.KINDS, (r.last + 1) * Beads.KINDS)
                got.copyInto(scores, r.first * Beads.KINDS)
                kept.add(r.first, got)
                told(r)
                heard(r)
            }
        }
        override fun close() = kept.close()
        override fun drop() = kept.drop()
    }

    /** The files FillingTest reads, written by Libri on the JVM: the streams, the gzip, the file's lock and the search are iOS's own here. */
    @Test fun whatAndroidKeptIsGoneOnFromToAWholeMap() {
        val folder = File(platform.Foundation.NSTemporaryDirectory() + "libri-maps-" + platform.Foundation.NSUUID().UUIDString)
        folder.mkdirs()
        try {
            for (audio in listOf("a1", "a3")) for (kind in listOf("map", "found", "heard")) {
                val from = File("$root/app/src/test/resources/before/${Hash.of(audio)}.$kind")
                if (from.exists()) File(folder, from.name).writeBytes(from.readBytes())
            }
            val whole = Maps(folder).of(pair(3, "a3"))!!
            assertTrue(whole.whole && whole.path.share > 0.95)
            val heard = ArrayList<IntRange>()
            val log = ArrayList<SyncLog.Entry>()
            val home = object : Filling.Home {
                override val maps = Maps(folder)
                override val parallel = beside
                override val parallelAll = beside
                override fun stands(pair: Pairing) = true
                override fun open(pair: Pairing, stop: () -> Boolean) = one.first to Sound(maps, stop) { heard += it }
                override fun leftAt(pair: Pairing) = 0.0
                override val seen = false
                override val waits: Filling.Wait? = null
                override val batteryMah: Int? = null
                override fun watch(bell: () -> Unit): () -> Unit = {}
                override fun told(entry: SyncLog.Entry) { log += entry }
                override fun background(task: () -> Unit) { thread { task() } }
            }
            val first = pair(1, "a1")
            assertTrue(home.maps.unfinished(first))
            val before = Sound(home.maps, { false }) {}.let { s -> s.close(); s.before.sumOf { it.count() } }
            assertTrue(before > frames / 10, "what was heard is read")
            Filling(home).goOn(first)
            val end = System.nanoTime() + 60_000_000_000
            while (log.none { it.found } || home.maps.heardFile("a1").exists()) {
                assertTrue(System.nanoTime() < end, "not within a minute: ${log.map { it.note }}")
                Thread.sleep(5)
            }
            assertTrue(heard.sumOf { it.count() } <= frames - before + PartSearch.UNIT, "nothing is heard twice")
            val now = Maps(folder).of(first)!!
            assertTrue(now.whole)
            assertEquals(0, (0 until now.sentences).count { k -> whole.start(k)!!.let { !it.beside && abs(it.second - now.start(k)!!.second) > 1.0 } }, "the same places")
        } finally {
            folder.deleteRecursively()
        }
    }
}
