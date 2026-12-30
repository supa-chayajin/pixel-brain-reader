package cloud.wafflecommons.pixelbrainreader.data.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import cloud.wafflecommons.pixelbrainreader.MainActivity
import cloud.wafflecommons.pixelbrainreader.R
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptKinds
import cloud.wafflecommons.pixelbrainreader.data.capture.CheckInRouting
import cloud.wafflecommons.pixelbrainreader.data.guard.SecondDeviceHold
import cloud.wafflecommons.pixelbrainreader.data.meetings.MeetingTitles
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodFeelings
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import cloud.wafflecommons.pixelbrainreader.data.sync.PingNotice
import cloud.wafflecommons.pixelbrainreader.data.wear.PhoneCopy
import cloud.wafflecommons.pixelbrainreader.ui.privatevault.PrivateJournalActivity
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetNav
import java.time.LocalDate

/**
 * Single home for the app's notifications: reminders (Phase 3) and sync alerts. Stateless object — callers
 * (the reminder workers) pass a Context. Channels are created lazily/idempotently
 * before every post so we never depend on init order.
 */
object NotificationHelper {

    const val CHANNEL_VAULT = "reminder_vault"
    const val CHANNEL_CHORES = "reminder_chores_habits"
    const val CHANNEL_SYNC = "sync_alerts"
    const val CHANNEL_WORK = "work_nudges"
    const val CHANNEL_CHECKIN = "evening_checkin"
    /** v14 (MM4): the evening check-in's line step after the energy is skipped, popped up (heads-up), silent. */
    const val CHANNEL_CHECKIN_NEXT = "evening_checkin_next"
    const val CHANNEL_REVIEWS = "reviews"
    const val CHANNEL_ONE_ON_ONE = "one_on_one"
    /** 15.0 (VP): what the desktop left on GitHub, before a sync. Quiet. */
    const val CHANNEL_VAULT_PINGS = "vault_pings"

    // Groups both reminder channels under one "Reminders" category in system settings.
    private const val GROUP_REMINDERS = "reminders"

    private const val NOTIF_VAULT = 2001
    private const val NOTIF_CHORES = 2002
    private const val NOTIF_GUARD = 2003
    private const val NOTIF_OBJECTIVES = 2004
    private const val NOTIF_CHECKIN = 2005
    private const val NOTIF_MONTHLY_REPORTS = 2007
    private const val NOTIF_SECURITY_WATCH = 2008
    // 2009 stays the retired watch mood card's: WatchCardRetirement cancels it at each start (14.1).
    private const val NOTIF_VAULT_PINGS = 2012
    /** One per meeting: this base plus a hash of the entry, so two meetings never replace each other. */
    private const val NOTIF_MEETING_BASE = 2100
    private const val NOTIF_ONE_ON_ONE_BASE = 4200

    /** A meeting's reminder takes one of the ids from its base to this many after it. */
    private const val SLOTS = 0x7FF

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        // Category group first — channels below reference it so they nest under
        // one "Reminders" heading in the system notification settings.
        nm.createNotificationChannelGroup(NotificationChannelGroup(GROUP_REMINDERS, "Reminders"))
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_VAULT,
                "Private vault reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Nudges to write in your private vault"
                group = GROUP_REMINDERS
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_CHORES,
                "Chores & habits reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Reminders for due chores and unfinished habits"
                group = GROUP_REMINDERS
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_SYNC,
                "Sync alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Changes held back before they reach your git remote"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_WORK,
                "Work nudges",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Your weekly objectives slot. Muted outside Work mode."
                group = GROUP_REMINDERS
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_CHECKIN,
                "Evening check-in",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "One minute at night: your mood, one line, one thing you're thankful for"
                group = GROUP_REMINDERS
            }
        )
        // A tap on a notification's text always closes the shade: the step it leads to pops up instead of
        // waiting there unseen (the owner's call). It follows a tap, so it makes no sound.
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_CHECKIN_NEXT,
                "Evening check-in: next step",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "The line step, shown at the top of the screen after you skip the energy"
                group = GROUP_REMINDERS
                setSound(null, null)
                enableVibration(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ONE_ON_ONE,
                "1:1 reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Thirty minutes before a meeting linked to a person, or titled like a 1:1"
                group = GROUP_REMINDERS
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_REVIEWS,
                "Monthly reports",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "When a monthly report is written. Quiet."
                group = GROUP_REMINDERS
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_VAULT_PINGS,
                "Vault pings",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "What the desktop left you on GitHub, before you sync. Quiet."
                group = GROUP_REMINDERS
            }
        )
    }

    /** Last month's reports are written (12.13, opt-in): opens the one the mode shows. */
    fun postMonthlyReports(context: Context, month: java.time.YearMonth, copy: PhoneCopy? = null) {
        ensureChannels(context)
        val builder = baseBuilder(context, CHANNEL_REVIEWS, title = ReminderPrompts.monthlyTitle(month), text = ReminderPrompts.MONTHLY_TEXT)
            .setContentIntent(activityPending(context, 6, marked(WidgetNav.openIntent(context, WidgetNav.SCREEN_MONTHLY_REPORT), copy)))
        notify(context, NOTIF_MONTHLY_REPORTS, builder.withCopy(context, copy))
    }

    /**
     * The week's security watch is written (13.6, WM1): Work mode only, on the work channel; opens
     * the note. Counts only: never a package or an advisory in the notification.
     */
    fun postSecurityWatch(context: Context, week: Int, advisories: Int, packages: Int, unchecked: Int) {
        ensureChannels(context)
        val found = when (advisories) {
            0 -> "No advisory"
            1 -> "1 advisory"
            else -> "$advisories advisories"
        } + " for " + if (packages == 1) "1 package" else "$packages packages"
        val text = if (unchecked > 0) "$found; $unchecked couldn't be checked." else "$found."
        val builder = baseBuilder(context, CHANNEL_WORK, title = "Security watch: week $week", text = text)
            .setContentIntent(activityPending(context, 7, WidgetNav.openIntent(context, WidgetNav.SCREEN_SECURITY_WATCH)))
        notify(context, NOTIF_SECURITY_WATCH, builder)
    }

    /**
     * The vault pings' one notice (15.0's VP): every item still waiting on GitHub, in the sync digest's
     * words; updated in place, quietly. Its tap opens Daily and syncs, through the app's own alias
     * ([WidgetNav.vaultPingIntent]). A locked phone that hides sensitive content (the owner's Android
     * setting) shows its count only. False when Android can't show it.
     */
    fun postVaultPings(context: Context, notice: PingNotice): Boolean {
        ensureChannels(context)
        val waiting = if (notice.count == 1) "1 new item on GitHub" else "${notice.count} new items on GitHub"
        val public = baseBuilder(context, CHANNEL_VAULT_PINGS, title = notice.name, text = waiting)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        val big = notice.bigLines.joinToString("\n")
        val builder = baseBuilder(context, CHANNEL_VAULT_PINGS, title = notice.title, text = notice.text)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setStyle(NotificationCompat.BigTextStyle().bigText(big))
            .setNumber(notice.count)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public.build())
            .setContentIntent(activityPending(context, 8, WidgetNav.vaultPingIntent(context)))
        notify(context, NOTIF_VAULT_PINGS, builder)
        return canShow(context, CHANNEL_VAULT_PINGS)
    }

    /** Whether a notification on [channelId] can show: the permission, the app's notifications and the channel on. */
    private fun canShow(context: Context, channelId: String): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
            manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(channelId)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    /** True while the vault pings' notice shows (neither tapped, swiped nor cleared). */
    fun vaultPingsShowing(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java)?.activeNotifications?.any { it.id == NOTIF_VAULT_PINGS } == true

    fun cancelVaultPings(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIF_VAULT_PINGS)
    }

    /** Deep-links to [PrivateJournalActivity]. [copy] (14.1, WO7): the watch posts its own. */
    fun postVaultReminder(context: Context, copy: PhoneCopy? = null) {
        ensureChannels(context)
        val intent = Intent(context, PrivateJournalActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val builder = baseBuilder(context, CHANNEL_VAULT, title = ReminderPrompts.VAULT_TITLE, text = ReminderPrompts.VAULT_TEXT)
            .setContentIntent(activityPending(context, 0, marked(intent, copy)))
        notify(context, NOTIF_VAULT, builder.withCopy(context, copy))
    }

    /** Summary of due chores + unfinished habits; deep-links to [MainActivity]. */
    fun postChoresHabitsReminder(context: Context, title: String, lines: List<String>, copy: PhoneCopy? = null) {
        ensureChannels(context)
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val text = lines.joinToString("\n")
        val builder = baseBuilder(context, CHANNEL_CHORES, title, lines.firstOrNull() ?: text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(activityPending(context, 1, marked(intent, copy)))
        notify(context, NOTIF_CHORES, builder.withCopy(context, copy))
    }

    /**
     * The confidentiality guard held a commit. Counts only: the lock screen must never show what
     * was found. Deep-links to the review screen.
     */
    fun postGuardHold(context: Context, items: Int, notes: Int) {
        ensureChannels(context)
        val intent = WidgetNav.openIntent(context, WidgetNav.SCREEN_CONFIDENTIALITY)
        val what = if (items == 1) "1 item" else "$items items"
        val where = if (notes == 1) "1 note" else "$notes notes"
        val builder = baseBuilder(
            context,
            CHANNEL_SYNC,
            title = "Sync held",
            text = "$what in $where to review before your notes can sync."
        )
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setOnlyAlertOnce(true)
            .setContentIntent(activityPending(context, 2, intent))
        notify(context, NOTIF_GUARD, builder)
    }

    /**
     * A second device's commit held before the guard's review (15.0's SD8, the owner's answer of
     * 2026-12-19): the guard's notice, in its own words. Waiting for the phone's list opens the guard,
     * where its code is photographed; a change in the phone's places opens Changed files.
     */
    fun postSecondDeviceHold(context: Context, reason: SecondDeviceHold) {
        ensureChannels(context)
        val waiting = reason == SecondDeviceHold.WAITING_FOR_LIST
        val screen = if (waiting) WidgetNav.SCREEN_CONFIDENTIALITY else WidgetNav.SCREEN_CHANGED_FILES
        val builder = baseBuilder(
            context,
            CHANNEL_SYNC,
            title = "Sync held",
            text = if (waiting) {
                "Waiting for your phone's list: your changes stay on this device."
            } else {
                "A change touches your phone's files: your changes stay on this device."
            }
        )
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setOnlyAlertOnce(true)
            .setContentIntent(activityPending(context, if (waiting) 2 else 5, WidgetNav.openIntent(context, screen)))
        notify(context, NOTIF_GUARD, builder)
    }

    /** The weekly objectives slot starts. Counts only; deep-links to the objectives. */
    fun postObjectiveSlot(context: Context, minutes: Int, objectives: Int, dueSoon: Int, stalled: Int) {
        ensureChannels(context)
        val intent = WidgetNav.openIntent(context, WidgetNav.SCREEN_OBJECTIVES)
        val parts = buildList {
            add(if (objectives == 1) "1 objective" else "$objectives objectives")
            if (dueSoon > 0) add("$dueSoon with a milestone due within 2 weeks")
            if (stalled > 0) add("$stalled without progress for 3 weeks")
        }
        val builder = baseBuilder(context, CHANNEL_WORK, title = "Objectives time: $minutes min", text = parts.joinToString(" · "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(parts.joinToString("\n")))
            .setContentIntent(activityPending(context, 3, intent))
        notify(context, NOTIF_OBJECTIVES, builder)
    }

    /**
     * The screen starts being shared (15.1's MT): a meeting's reminder already in the shade loses its title too,
     * silently, the rest of it as it was.
     */
    fun hideMeetingTitles(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.activeNotifications.forEach { shown ->
            val title = when (shown.id) {
                in NOTIF_MEETING_BASE..NOTIF_MEETING_BASE + SLOTS -> ReminderPrompts.meetingTitle(MeetingTitles.HIDDEN)
                in NOTIF_ONE_ON_ONE_BASE..NOTIF_ONE_ON_ONE_BASE + SLOTS -> ReminderPrompts.oneOnOneTitle(MeetingTitles.HIDDEN)
                else -> return@forEach
            }
            val hidden = Notification.Builder.recoverBuilder(context, shown.notification).setContentTitle(title).setOnlyAlertOnce(true)
            manager.notify(shown.tag, shown.id, hidden.build())
        }
    }

    /** A meeting starts in 10 minutes (D4): what the vault holds about it, counts only; opens the prep. */
    fun postMeetingPrep(context: Context, entryId: String, topic: String, notes: Int, decisions: Int, copy: PhoneCopy? = null) {
        ensureChannels(context)
        val intent = WidgetNav.openIntent(context, WidgetNav.SCREEN_MEETING_PREP, entry = entryId)
        val slot = entryId.hashCode() and SLOTS
        val builder = baseBuilder(context, CHANNEL_WORK, title = ReminderPrompts.meetingTitle(topic), text = ReminderPrompts.meetingText(notes, decisions))
            .setContentIntent(activityPending(context, 100 + slot, marked(intent, copy)))
        notify(context, NOTIF_MEETING_BASE + slot, builder.withCopy(context, copy))
    }

    /**
     * A 1:1 in 30 minutes (12.19, D6): the calendar's title only, never a name or a point from a
     * People note (the lock screen shows it). Opens the prep, where the person's card unlocks.
     */
    fun postOneOnOne(context: Context, entryId: String, topic: String, linked: Boolean, copy: PhoneCopy? = null) {
        ensureChannels(context)
        val intent = WidgetNav.openIntent(context, WidgetNav.SCREEN_MEETING_PREP, entry = entryId)
        val slot = entryId.hashCode() and SLOTS
        val builder = baseBuilder(context, CHANNEL_ONE_ON_ONE, title = ReminderPrompts.oneOnOneTitle(topic), text = ReminderPrompts.oneOnOneText(linked))
            .setContentIntent(activityPending(context, 3000 + slot, marked(intent, copy)))
        notify(context, NOTIF_ONE_ON_ONE_BASE + slot, builder.withCopy(context, copy))
    }

    /**
     * Evening check-in, step 1: three one-tap moods, their faces from [emojiSet] (the device's set) and
     * their words from [words] (the owner's, 14.1). Tapping the body opens the Daily screen.
     */
    fun postCheckInMood(context: Context, emojiSet: MoodEmojiSet, words: MoodScoreWords, copy: PhoneCopy? = null) {
        ensureChannels(context)
        val builder = baseBuilder(context, CHANNEL_CHECKIN, title = CheckInPrompts.TITLE, text = CheckInPrompts.PHONE_TEXT)
            .setContentIntent(activityPending(context, 4, marked(WidgetNav.openIntent(context, WidgetNav.SCREEN_DAILY), copy)))
        CheckInRouting.MOODS.forEachIndexed { i, mood ->
            val intent = checkInIntent(context, CheckInReceiver.ACTION_MOOD).putExtra(CheckInReceiver.EXTRA_SCORE, mood.first)
            builder.addAction(0, CheckInRouting.buttonLabel(mood, emojiSet, words), broadcastPending(context, 10 + i, intent, mutable = false))
        }
        notify(context, NOTIF_CHECKIN, builder.withCopy(context, copy))
    }

    /**
     * Step 2 (v14, MM4; the owner's Q6 and Q9): the mood is saved; its energy in one tap. The actions
     * carry the check-in's day and id (explicit, immutable), so the energy changes that check-in only.
     * Three buttons leave no room for a Skip: tapping the text skips to the line step (the owner's call);
     * a swipe leaves the mood without energy and ends the check-in, as a face left alone is logged.
     * [copy] (14.1, WO7): the watch asks the same energy; a swipe here takes the watch's away.
     */
    fun postCheckInEnergy(context: Context, moodLabel: String, date: LocalDate, entryId: String, score: Int, copy: PhoneCopy? = null) {
        ensureChannels(context)
        val skip = checkInIntent(context, CheckInReceiver.ACTION_ENERGY_SKIP)
            .putExtra(CheckInReceiver.EXTRA_DATE, date.toString())
            .putExtra(CheckInReceiver.EXTRA_ENTRY_ID, entryId)
            .putExtra(CheckInReceiver.EXTRA_SCORE, score)
        val builder = baseBuilder(context, CHANNEL_CHECKIN, title = CheckInRouting.savedTitle(moodLabel, null), text = "${CheckInPrompts.ENERGY_TEXT} Tap here to skip.")
            .setContentIntent(broadcastPending(context, 33, skip, mutable = false))
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
        MoodEnergy.entries.forEachIndexed { i, energy ->
            val intent = checkInIntent(context, CheckInReceiver.ACTION_ENERGY)
                .putExtra(CheckInReceiver.EXTRA_DATE, date.toString())
                .putExtra(CheckInReceiver.EXTRA_ENTRY_ID, entryId)
                .putExtra(CheckInReceiver.EXTRA_SCORE, score)
                .putExtra(CheckInReceiver.EXTRA_ENERGY, energy.key)
            builder.addAction(0, MoodFeelings.label(energy), broadcastPending(context, 30 + i, intent, mutable = false))
        }
        notify(context, NOTIF_CHECKIN, builder.withCopy(context, copy))
    }

    /**
     * Step 3: one line about the day (filed by CheckInRouting) or one thing to be thankful for; [title] says
     * what was saved. [popUp] (v14, MM4): after the energy step's text was tapped, which closed the shade,
     * the step comes back as a new, silent heads-up on [CHANNEL_CHECKIN_NEXT] instead of an unseen update.
     * [localOnly] (14.1, WO7; Q53): off the wrist while the watch asks the check-in, so no typing reaches it.
     */
    fun postCheckInLine(context: Context, title: String, popUp: Boolean = false, localOnly: Boolean = false) {
        ensureChannels(context)
        if (popUp) NotificationManagerCompat.from(context).cancel(NOTIF_CHECKIN)
        val builder = baseBuilder(context, if (popUp) CHANNEL_CHECKIN_NEXT else CHANNEL_CHECKIN, title = title, text = "One line about today? Or something you're thankful for?")
            .setContentIntent(activityPending(context, 4, WidgetNav.openIntent(context, WidgetNav.SCREEN_DAILY)))
            .setOnlyAlertOnce(!popUp)
            .setAutoCancel(false)
            .addAction(replyAction(context, CheckInReceiver.ACTION_REPLY, 20, "One line", "What happened today?"))
            .addAction(replyAction(context, CheckInReceiver.ACTION_GRATITUDE, 21, "Thankful for…", "Thankful for…"))
            .addAction(0, "Done", broadcastPending(context, 22, checkInIntent(context, CheckInReceiver.ACTION_DONE), mutable = false))
            .setLocalOnly(localOnly)
        notify(context, NOTIF_CHECKIN, builder)
    }

    /** Step 4: what was saved; it clears itself after a few seconds. [localOnly] as the line step's. */
    fun postCheckInDone(context: Context, message: String, localOnly: Boolean = false) {
        ensureChannels(context)
        val builder = baseBuilder(context, CHANNEL_CHECKIN, title = "Check-in", text = message)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(5_000)
            .setLocalOnly(localOnly)
        notify(context, NOTIF_CHECKIN, builder)
    }

    fun cancelCheckIn(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIF_CHECKIN)
    }

    private fun checkInIntent(context: Context, action: String) =
        Intent(context, CheckInReceiver::class.java).setAction(action)

    private fun replyAction(context: Context, action: String, requestCode: Int, label: String, hint: String): NotificationCompat.Action {
        val input = androidx.core.app.RemoteInput.Builder(CheckInReceiver.KEY_TEXT).setLabel(hint).build()
        // A RemoteInput needs a MUTABLE PendingIntent (the system adds the typed text to it); the
        // explicit component keeps it safe.
        return NotificationCompat.Action.Builder(0, label, broadcastPending(context, requestCode, checkInIntent(context, action), mutable = true))
            .addRemoteInput(input)
            .setAllowGeneratedReplies(false)
            .build()
    }

    private fun broadcastPending(context: Context, requestCode: Int, intent: Intent, mutable: Boolean): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, requestCode, intent, flags)
    }

    /**
     * The phone's copy of a prompt the watch cleared (14.1, WO7), by its kind; a meeting's and a 1:1's
     * by their entry, as they were posted. Focus done and "Still playing?" are their platforms'.
     */
    fun cancelPromptCopy(context: Context, kind: String, promptId: String) {
        val manager = NotificationManagerCompat.from(context)
        val occurrence = promptId.substringAfter(':')
        when (kind) {
            WatchPromptKinds.VAULT -> manager.cancel(NOTIF_VAULT)
            WatchPromptKinds.CHORES -> manager.cancel(NOTIF_CHORES)
            WatchPromptKinds.REVIEWS -> manager.cancel(NOTIF_MONTHLY_REPORTS)
            WatchPromptKinds.MEETING_PREP -> manager.cancel(NOTIF_MEETING_BASE + (occurrence.hashCode() and SLOTS))
            WatchPromptKinds.ONE_ON_ONE -> manager.cancel(NOTIF_ONE_ON_ONE_BASE + (occurrence.hashCode() and SLOTS))
            WatchPromptKinds.CHECK_IN -> manager.cancel(NOTIF_CHECKIN)
        }
    }

    fun cancelGuardHold(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIF_GUARD)
    }

    private fun baseBuilder(context: Context, channel: String, title: String, text: String) =
        NotificationCompat.Builder(context, channel)
            // Small icon (status bar) = the Pixel Brain logo silhouette (alpha-only / monochrome).
            .setSmallIcon(R.drawable.ic_notification)
            // Large icon (notification body) = the full-colour app launcher logo.
            .setLargeIcon(ContextCompat.getDrawable(context, R.mipmap.ic_launcher)?.toBitmap(width = 128, height = 128))
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

    /** A copy the watch posts too (14.1, WO7): off the wrist while it does, and cleared, it takes the watch's away. */
    private fun NotificationCompat.Builder.withCopy(context: Context, copy: PhoneCopy?): NotificationCompat.Builder =
        copy?.applyTo(context, this) ?: this

    /** The content tap's intent, marked so the activity it opens takes the watch's copy away. */
    private fun marked(intent: Intent, copy: PhoneCopy?): Intent = copy?.mark(intent) ?: intent

    private fun activityPending(context: Context, requestCode: Int, intent: Intent): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, requestCode, intent, flags)
    }

    private fun notify(context: Context, id: Int, builder: NotificationCompat.Builder) {
        // POST_NOTIFICATIONS is a runtime permission (no API gate needed at minSdk 36).
        // If it isn't granted we silently drop rather than crash — the Settings toggle
        // + the runtime request in MainActivity are the user's opt-in path.
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        NotificationManagerCompat.from(context).notify(id, builder.build())
    }
}
