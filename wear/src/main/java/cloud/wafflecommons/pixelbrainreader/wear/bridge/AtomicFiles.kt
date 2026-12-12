package cloud.wafflecommons.pixelbrainreader.wear.bridge

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The watch's small files (v14, WO3: the outbox, the last state), written whole or not at all: a temp
 * file beside the target, synced, then renamed over it, so a reboot mid-write never leaves half a file.
 */
object AtomicFiles {

    fun write(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(temp).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    /** The bytes of [file]; null when it doesn't exist or can't be read. */
    fun read(file: File): ByteArray? = try {
        if (file.isFile) file.readBytes() else null
    } catch (e: java.io.IOException) {
        null
    }

    /** Moves an unreadable [file] aside (`.bad`), so the next write starts clean and the old bytes stay for a look. */
    fun setAside(file: File) {
        val aside = File(file.parentFile, file.name + ".bad")
        try {
            Files.move(file.toPath(), aside.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (e: java.io.IOException) {
            file.delete()
        }
    }
}
