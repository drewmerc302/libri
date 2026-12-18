// java.io.File is core's File (a getter-style class: getName(), getPath()...). The members Kotlin code on the JVM reaches
// as properties and as kotlin.io's extensions are declared here, in the default-imported package, so the app's
// `file.name`, `file.path`, `file.listFiles()`, `file.renameTo(..)`, `file.writeText(..)` compile as written.
@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package kotlin

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import libri.core.port.File
import libri.core.port.moveReplacing
import platform.Foundation.NSDate
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.timeIntervalSince1970
import libri.engine.port.IOException
import libri.core.port.readBytes as coreReadBytes
import libri.core.port.writeBytes as coreWriteBytes

val File.name: String get() = getName()
val File.path: String get() = getPath()
val File.isFile: Boolean get() = isFile()
val File.isDirectory: Boolean get() = isDirectory()
val File.absoluteFile: File get() = getAbsoluteFile()
val File.absolutePath: String get() = getAbsoluteFile().getPath()
val File.parentFile: File? get() = getPath().let { p -> if (p.lastIndexOf('/') < 0) null else getParentFile() }
val File.parent: String? get() = getPath().let { p -> val at = p.lastIndexOf('/'); if (at < 0) null else if (at == 0) (if (p.length > 1) "/" else null) else p.substring(0, at) }
val File.extension: String get() = getName().substringAfterLast('.', "")
val File.nameWithoutExtension: String get() = getName().substringBeforeLast('.')

/** java.io.File(parent, child) with a path as the parent. */
fun File(parent: String, child: String): File = File(File(parent), child)

fun File.canRead(): Boolean = exists()

/** Milliseconds since 1970 of the file's last change, 0 where it does not exist. */
fun File.lastModified(): Long {
    val date = NSFileManager.defaultManager.attributesOfItemAtPath(getPath(), null)?.get(NSFileModificationDate) as? NSDate ?: return 0L
    return (date.timeIntervalSince1970 * 1000.0).toLong()
}
/** Sets the modification time (milliseconds since 1970); false where it could not be set. */
fun File.setLastModified(time: Long): Boolean =
    NSFileManager.defaultManager.setAttributes(mapOf<Any?, Any?>(NSFileModificationDate to NSDate.dateWithTimeIntervalSince1970(time / 1000.0)), getPath(), null)

fun File.mkdir(): Boolean = !exists() && parent?.let { File(it).isDirectory() } == true && mkdirs()

fun File.readBytes(): ByteArray = coreReadBytes()
fun File.readText(): String = coreReadBytes().decodeToString()
fun File.writeBytes(bytes: ByteArray) = coreWriteBytes(bytes)
fun File.writeText(text: String) = coreWriteBytes(text.encodeToByteArray())

/** The files in a folder, null where it is none or cannot be read. */
fun File.listFiles(): Array<File>? = list()?.let { names -> Array(names.size) { File(this, names[it]) } }
fun File.listFiles(filter: (File) -> Boolean): Array<File>? = listFiles()?.filter(filter)?.toTypedArray()

/** The file moved over `target`, replacing it, as renameTo on POSIX. False where it could not be. */
fun File.renameTo(target: File): Boolean = try { moveReplacing(this, target); true } catch (_: IOException) { false }

fun File.deleteRecursively(): Boolean {
    if (isDirectory()) listFiles()?.forEach { it.deleteRecursively() }
    return delete() || !exists()
}
