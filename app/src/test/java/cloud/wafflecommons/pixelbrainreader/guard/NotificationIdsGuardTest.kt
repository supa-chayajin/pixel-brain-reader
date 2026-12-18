package cloud.wafflecommons.pixelbrainreader.guard

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every notification the app posts has an id of its own: two features sharing one replace or cancel
 * each other's. 15.0's vault pings first took 2009, the retired watch mood card's id, which
 * WatchCardRetirement cancels at each start: any start of the app, a widget's included, swept the
 * pings' notice away, and what it had announced was never posted again (caught on the emulator).
 *
 * This guard reads every `NOTIF_…`, `ID_…` and `NOTIFICATION_ID` constant of [MIN_ID] or more in
 * the sources. Each single id appears once, and a `…_BASE` holds the [SPREAD] ids its hash spreads
 * over (`and 0x7FF`, NotificationHelper's meetings and 1:1s), which no other id may enter.
 */
class NotificationIdsGuardTest {

    private val sourceRoot: File = listOf("src/main/java", "app/src/main/java")
        .map { File(it, "cloud/wafflecommons/pixelbrainreader") }
        .first { it.isDirectory }

    private val constant = Regex("""const val ((?:NOTIF|ID)_[A-Z_]+|NOTIFICATION_ID[A-Z_]*) = (\d+)""")

    private data class Ids(val where: String, val first: Int, val last: Int)

    private fun ids(): List<Ids> = sourceRoot.walkTopDown()
        .filter { it.isFile && it.extension == "kt" }
        .flatMap { file ->
            constant.findAll(file.readText()).mapNotNull { match ->
                val (name, value) = match.destructured
                val id = value.toInt()
                when {
                    id < MIN_ID -> null
                    name.endsWith("_BASE") -> Ids("${file.name} $name", id, id + SPREAD - 1)
                    else -> Ids("${file.name} $name", id, id)
                }
            }
        }
        .toList()

    @Test
    fun `no two notifications share an id`() {
        val all = ids()
        assertTrue("the scan finds the app's notification ids (${all.size})", all.size >= 10)
        val clashes = all.flatMapIndexed { i, a ->
            all.drop(i + 1).filter { b -> a.first <= b.last && b.first <= a.last }.map { b -> "${a.where} and ${b.where}" }
        }
        assertTrue("notification ids that clash: $clashes", clashes.isEmpty())
    }

    private companion object {
        /** Below this, an `ID_` constant is something else (a length, a pad token). */
        const val MIN_ID = 1000

        /** A base's ids: the hash `and 0x7FF` that NotificationHelper adds to it. */
        const val SPREAD = 0x800
    }
}
