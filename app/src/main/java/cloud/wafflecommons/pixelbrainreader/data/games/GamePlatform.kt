package cloud.wafflecommons.pixelbrainreader.data.games

import android.Manifest
import android.app.AutomaticZenRule
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.service.notification.Condition
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import cloud.wafflecommons.pixelbrainreader.MainActivity
import cloud.wafflecommons.pixelbrainreader.R
import cloud.wafflecommons.pixelbrainreader.data.wear.PhoneCopy
import cloud.wafflecommons.pixelbrainreader.data.wear.SessionPrompts
import cloud.wafflecommons.pixelbrainreader.data.workers.GameSessionCheckWorker
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetNav
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetUpdateManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Games' Android side (RFC-009 §4.3, §4.5): the running session as a Live Update counting up (the
 * 12.14 focus session's permission, `POST_PROMOTED_NOTIFICATIONS`), and the "Game night" mode, an
 * `AutomaticZenRule` the app owns (D13): Android lists it in Settings › Modes, where the owner sets
 * its exceptions, and turning it off never touches the owner's own Do Not Disturb. Kept apart so
 * [GameSessionController] stays testable.
 */
@Singleton
class GamePlatform @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val widgets: dagger.Lazy<WidgetUpdateManager>
) {

    /**
     * The running session's Live Update; [hasMap] adds "Open the map" (13.2: the phone as a second
     * screen); [largeIcon] is the game's picture (13.4, P1), shown as it is (never a tint from it).
     * [notice] (13.6): the pinned build's label after the time (GV1), and "Started earlier" (GV5):
     * beside Stop while it is offered, or the three choices in place of the actions (Android shows
     * three at most; Stop stays on the Games tab and the tile meanwhile). [localOnly] (14.1, WO7): off
     * the wrist while the watch shows the session itself.
     */
    fun postRunning(
        session: RunningGame,
        title: String,
        hasMap: Boolean = false,
        largeIcon: Bitmap? = null,
        notice: RunningNotice = RunningNotice.NONE,
        localOnly: Boolean = false
    ) {
        if (!notificationsAllowed()) return
        val manager = manager() ?: return
        val text = if (notice.earlier == EarlierActions.CHOICES) {
            "Started before ${hhmm(notice.tapMillis ?: session.startMillis)}? Pick how much earlier."
        } else {
            "Playing since ${hhmm(session.startMillis)}" + (notice.build?.let { " · Build: $it" } ?: "")
        }
        val builder = Notification.Builder(context, CHANNEL_RUNNING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("🎮 $title")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setUsesChronometer(true)
            .setWhen(session.startMillis)
            .setShowWhen(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(openGames())
        largeIcon?.let { builder.setLargeIcon(Icon.createWithBitmap(it)) }
        if (notice.earlier == EarlierActions.CHOICES) {
            EarlierStart.CHOICES.forEachIndexed { index, minutes ->
                builder.addAction(action("$minutes min earlier", earlierIntent(minutes, REQUEST_EARLIER + index)))
            }
        } else {
            builder.addAction(action("Stop", stopIntent()))
            if (notice.earlier == EarlierActions.OFFER) builder.addAction(action("Started earlier", earlierMenuIntent()))
            if (hasMap) builder.addAction(action("Open the map", openMap()))
        }
        // Promotion arrived in Android 16 QPR2 (36.1); on 36.0 the session stays an ordinary ongoing notification.
        if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
            builder.setRequestPromotedOngoing(true)
        }
        builder.setLocalOnly(localOnly)
        manager.notify(ID_RUNNING, builder.build())
    }

    /**
     * Re-renders the widgets (13.6, GV4: the Now playing widget follows the session). Never fails
     * the caller: a widget that can't follow shows the session at its next render.
     */
    fun refreshWidgets() {
        try {
            widgets.get().triggerUpdate()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Widgets not refreshed: ${e.javaClass.simpleName}")
        }
    }

    /** Safe to repeat (13.4: a return to the app with no session calls it); a cancel creates no channel. */
    fun cancelRunning() {
        context.getSystemService(NotificationManager::class.java)?.cancel(ID_RUNNING)
    }

    /**
     * "Still playing?" (13.1): an alerting notification beside the running one, with Keep playing and
     * Stop. [endsAt] is when the session will be recorded as ending if nobody answers by [answerBy];
     * [largeIcon] is the game's picture (13.4, P1).
     */
    fun postAsk(title: String, startMillis: Long, endsAt: Long, answerBy: Long, largeIcon: Bitmap? = null, copy: PhoneCopy? = null) {
        if (!notificationsAllowed()) return
        val manager = manager() ?: return
        val text = SessionPrompts.stillPlayingText(startMillis, endsAt, answerBy, ZoneId.systemDefault())
        val open = WidgetNav.openIntent(context, WidgetNav.SCREEN_GAMES).let { copy?.mark(it) ?: it }
        val builder = Notification.Builder(context, CHANNEL_CHECK)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(SessionPrompts.stillPlayingTitle(title))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            // Its own request code: the running session's tap (40) never carries the watch's mark (14.1, WO7).
            .setContentIntent(PendingIntent.getActivity(context, 45, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .addAction(
                Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ic_notification), "Keep playing", keepIntent()).build()
            )
            .addAction(
                Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ic_notification), "Stop", stopIntent()).build()
            )
        largeIcon?.let { builder.setLargeIcon(Icon.createWithBitmap(it)) }
        copy?.applyTo(context, builder)
        manager.notify(ID_CHECK, builder.build())
    }

    fun cancelAsk() {
        context.getSystemService(NotificationManager::class.java)?.cancel(ID_CHECK)
    }

    /**
     * The next look at the running session in [delayMs]: one unique job. From a start, Keep playing
     * or a return to the app, the new job replaces the one waiting. From the check itself
     * ([fromCheck], 13.4) it is appended instead: replacing would cancel the job running that very
     * check (WorkManager cancels a replaced job's coroutine wherever it is), so a check never cancels
     * itself and ends by returning; the appended job starts once it has.
     */
    fun scheduleCheck(delayMs: Long, fromCheck: Boolean = false) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            CHECK_WORK,
            if (fromCheck) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<GameSessionCheckWorker>().setInitialDelay(delayMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS).build()
        )
    }

    fun cancelCheck() {
        WorkManager.getInstance(context).cancelUniqueWork(CHECK_WORK)
    }

    /** True when the owner granted Do Not Disturb access: without it the session runs unguarded. */
    fun canGuard(): Boolean = context.getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true

    /**
     * Turns the "Game night" mode on, creating it the first time (or again, when the owner deleted it
     * in Settings). Returns the rule's id, or null when it couldn't be turned on.
     */
    fun startGameNight(knownRuleId: String?): String? {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return null
        if (!manager.isNotificationPolicyAccessGranted) return null
        return try {
            val id = knownRuleId?.takeIf { manager.getAutomaticZenRule(it) != null } ?: manager.addAutomaticZenRule(rule())
            id?.also { manager.setAutomaticZenRuleState(it, condition(Condition.STATE_TRUE)) }
        } catch (e: SecurityException) {
            Log.w(TAG, "Game night refused: no Do Not Disturb access")
            null
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Game night refused by the system", e)
            null
        }
    }

    /** Turns the mode off; the owner's own Do Not Disturb, if it was on, stays as it was. */
    fun endGameNight(ruleId: String?) {
        val id = ruleId ?: return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        try {
            if (manager.isNotificationPolicyAccessGranted && manager.getAutomaticZenRule(id) != null) {
                manager.setAutomaticZenRuleState(id, condition(Condition.STATE_FALSE))
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Game night couldn't be turned off: no Do Not Disturb access")
        }
    }

    /** The system page where the owner grants Do Not Disturb access. */
    fun accessSettingsIntent(): Intent =
        Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun rule(): AutomaticZenRule =
        AutomaticZenRule.Builder("Game night", CONDITION)
            .setType(AutomaticZenRule.TYPE_IMMERSIVE)
            .setConfigurationActivity(ComponentName(context, MainActivity::class.java))
            .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            // The app's own name, as the system's Modes page and Do Not Disturb access list show it.
            .setTriggerDescription("While a game session runs in ${context.getString(R.string.app_name)}")
            .setIconResId(R.drawable.ic_notification)
            .setManualInvocationAllowed(false)
            .build()

    private fun condition(state: Int) = Condition(CONDITION, "Game night", state, Condition.SOURCE_USER_ACTION)

    private fun notificationsAllowed(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun manager(): NotificationManager? {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return null
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_RUNNING, "Game session", NotificationManager.IMPORTANCE_LOW).apply {
                description = "The running game session and its time"
            }
        )
        // "Still playing?" vibrates through Game night (the owner's call, 2026-11-16): no sound, and it
        // passes Do Not Disturb, which Android allows the app because it has Do Not Disturb access
        // (asked for Game night); re-created at each post so the access, once granted, applies.
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_CHECK, "Still playing?", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Asks after 3 hours whether a game session is still running. Vibrates, even during Game night."
                setSound(null, null)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 250, 150, 250)
                setBypassDnd(true)
            }
        )
        return manager
    }

    private fun openGames(): PendingIntent =
        PendingIntent.getActivity(
            context, 40, WidgetNav.openIntent(context, WidgetNav.SCREEN_GAMES),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /** The running game's map: a fixed screen key, no path (the app opens the game being played). */
    private fun openMap(): PendingIntent =
        PendingIntent.getActivity(
            context, 43, WidgetNav.openIntent(context, WidgetNav.SCREEN_GAME_MAP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun stopIntent(): PendingIntent =
        PendingIntent.getBroadcast(
            context, 41, Intent(context, GameReceiver::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun keepIntent(): PendingIntent =
        PendingIntent.getBroadcast(
            context, 42, Intent(context, GameReceiver::class.java).setAction(ACTION_KEEP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /** "Started earlier" (13.6, GV5): the three choices in place of the actions. */
    private fun earlierMenuIntent(): PendingIntent =
        PendingIntent.getBroadcast(
            context, 44, Intent(context, GameReceiver::class.java).setAction(ACTION_EARLIER_MENU),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /** One choice, [minutes] earlier; each its own request code, so the three never share an extra. */
    private fun earlierIntent(minutes: Int, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, requestCode,
            Intent(context, GameReceiver::class.java).setAction(ACTION_EARLIER).putExtra(EXTRA_MINUTES, minutes),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun action(label: String, intent: PendingIntent): Notification.Action =
        Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ic_notification), label, intent).build()

    private fun hhmm(millis: Long): String =
        LocalTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))

    companion object {
        private const val TAG = "GamePlatform"
        const val CHANNEL_RUNNING = "game_running"
        const val ACTION_STOP = "cloud.wafflecommons.pixelbrainreader.games.STOP"
        const val ACTION_KEEP = "cloud.wafflecommons.pixelbrainreader.games.KEEP"
        const val ACTION_EARLIER_MENU = "cloud.wafflecommons.pixelbrainreader.games.EARLIER_MENU"
        const val ACTION_EARLIER = "cloud.wafflecommons.pixelbrainreader.games.EARLIER"
        const val EXTRA_MINUTES = "cloud.wafflecommons.pixelbrainreader.games.extra.MINUTES"

        /** The choices' request codes: 45, 46 and 47 (40 to 44 are the other actions'). */
        private const val REQUEST_EARLIER = 45
        const val CHANNEL_CHECK = "game_check"
        private const val CHECK_WORK = "game_session_check"
        private const val ID_RUNNING = 2020
        private const val ID_CHECK = 2021
        private val CONDITION: Uri = "condition://cloud.wafflecommons.pixelbrainreader/game_night".toUri()
    }
}
