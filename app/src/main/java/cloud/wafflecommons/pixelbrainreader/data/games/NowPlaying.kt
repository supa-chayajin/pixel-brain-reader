package cloud.wafflecommons.pixelbrainreader.data.games

import android.graphics.Bitmap
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.pictures.GameNotificationPicture
import cloud.wafflecommons.pixelbrainreader.data.games.pictures.GamePictureSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the Now playing widget shows (13.6, GV4). [readOnly]: a read-only device, which draws no
 * button. [Running]: the session on the phone, since [Running.startMillis]; [Running.asking] while
 * its "Still playing?" waits for an answer. [Last]: the game played last (the tile's rule) and its
 * hours (the Games tab's rule; null without any). [Empty]: no game page at all, or nothing read.
 * A cover is a bounded software bitmap; null shows the 🎮 emoji instead.
 */
sealed interface NowPlaying {
    val readOnly: Boolean

    data class Running(
        val title: String,
        val startMillis: Long,
        val asking: Boolean,
        val cover: Bitmap?,
        override val readOnly: Boolean
    ) : NowPlaying

    data class Last(val title: String, val hours: Double?, val cover: Bitmap?, override val readOnly: Boolean) : NowPlaying

    data class Empty(override val readOnly: Boolean) : NowPlaying
}

/**
 * Reads [NowPlaying] for the widget (13.6, GV4): the running session from [GameSessionController],
 * else the game it would start ([GameSessionController.defaultPage]); the cover through
 * [GameNotificationPicture] (the owner's file, a console picture from the disk cache only, else the
 * initials): never the network while a widget renders.
 */
@Singleton
class NowPlayingReader @Inject constructor(
    private val controller: GameSessionController,
    private val games: GamesRepository,
    private val pictureSource: GamePictureSource,
    private val notificationPicture: GameNotificationPicture
) {

    /** Never throws but for cancellation: a failed read gives [NowPlaying.Empty]. */
    suspend fun read(zone: ZoneId = ZoneId.systemDefault()): NowPlaying {
        val readOnly = VaultWriteGate.readOnly
        return try {
            running(readOnly) ?: last(zone, readOnly)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Now playing not read: ${e.javaClass.simpleName}")
            NowPlaying.Empty(readOnly)
        }
    }

    private suspend fun running(readOnly: Boolean): NowPlaying.Running? {
        val session = controller.current() ?: return null
        val page = games.page(session.page)
        val title = page?.title ?: fileTitle(session.page)
        val check = controller.runningCheck.first()
        val asking = check != null && check.askedAt != null && check.sessionStart == session.startMillis
        return NowPlaying.Running(title, session.startMillis, asking, cover(page, title), readOnly)
    }

    private suspend fun last(zone: ZoneId, readOnly: Boolean): NowPlaying {
        val page = controller.defaultPage(zone) ?: return NowPlaying.Empty(readOnly)
        val pages = games.pages()
        val links = games.links()
        val (psn, xbox) = GameArtRules.titlesOf(page, links, games.snapshot(), games.xboxSnapshot())
        val resolve = games.resolver(pages, links)
        val mine = games.allSessions().filter { resolve(it)?.path == page.path }
        val hours = GameHours.of(
            psn.sumOf { it.playSeconds },
            page.playedBefore,
            GameDays.totals(mine, resolve)[page.path] ?: 0,
            xboxMinutes = xbox.sumOf { it.minutesPlayed ?: 0L }
        )
        return NowPlaying.Last(page.title, hours, cover(page, page.title), readOnly)
    }

    /** The picture is decoration: any failure gives null. */
    private suspend fun cover(page: GamePage?, title: String): Bitmap? = try {
        val art = page?.let { pictureSource.artFor(it) } ?: GameArtRules.initialsOnly(title)
        notificationPicture.largeIcon(art, COVER_PX)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private fun fileTitle(path: String): String = path.substringAfterLast('/').removeSuffix(".md").replace('_', ' ')

    companion object {
        /** The cover's side in pixels: about 0.4 MB a size, far under a widget's bitmap limit. */
        const val COVER_PX = 320
        private const val TAG = "NowPlaying"
    }
}
