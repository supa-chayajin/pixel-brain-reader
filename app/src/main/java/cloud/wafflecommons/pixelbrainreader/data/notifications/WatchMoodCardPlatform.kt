package cloud.wafflecommons.pixelbrainreader.data.notifications

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import cloud.wafflecommons.pixelbrainreader.R
import cloud.wafflecommons.pixelbrainreader.data.mood.WatchMoodCard.State
import cloud.wafflecommons.pixelbrainreader.data.mood.WatchMoodCardView
import cloud.wafflecommons.pixelbrainreader.data.workers.WatchMoodCardWorker
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetNav
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The watch mood card's Android side (13.7, WC): the notification and its timeout job, mocked in
 * tests. The phone shows the five faces in a custom view (a notification shows three actions at
 * most); the Pixel Watch bridges the notification and shows the [NotificationCompat.WearableExtender]
 * actions instead: the faces, then the tags, Save and Skip. Every button names its card through the
 * intent's data, so a tap on a card that has been replaced keeps that card's id and does nothing.
 */
@Singleton
class WatchMoodCardPlatform @Inject constructor(@param:ApplicationContext private val context: Context) {

    fun show(view: WatchMoodCardView, alert: Boolean) {
        NotificationHelper.ensureChannels(context)
        val builder = NotificationCompat.Builder(context, NotificationHelper.CHANNEL_WATCH_MOOD)
            .setSmallIcon(R.drawable.ic_notification)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(!alert)
            .setShowWhen(false)
            .setContentIntent(openMood())
            .setDeleteIntent(button(WatchMoodCardReceiver.ACTION_DISMISSED, view.state.id))
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
        when (val state = view.state) {
            is State.Faces -> faces(builder, view, state)
            is State.Tags -> tags(builder, view, state)
            // A card swiped away is never posted (the controller doesn't ask): nothing to draw.
            is State.Away -> return
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        NotificationManagerCompat.from(context).notify(NOTIF_WATCH_MOOD, builder.build())
    }

    fun hide() {
        NotificationManagerCompat.from(context).cancel(NOTIF_WATCH_MOOD)
    }

    /** The face waiting is logged as it stands after [minutes]: one job, replaced at each face. */
    fun scheduleTimeout(minutes: Long) {
        val request = OneTimeWorkRequestBuilder<WatchMoodCardWorker>()
            .setInitialDelay(minutes, TimeUnit.MINUTES)
            .setInputData(workDataOf(WatchMoodCardWorker.KEY_PHASE to WatchMoodCardWorker.PHASE_TIMEOUT))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(TIMEOUT_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancelTimeout() {
        WorkManager.getInstance(context).cancelUniqueWork(TIMEOUT_WORK)
    }

    private fun faces(builder: NotificationCompat.Builder, view: WatchMoodCardView, state: State.Faces) {
        val row = RemoteViews(context.packageName, R.layout.watch_mood_faces)
        val wear = NotificationCompat.WearableExtender()
        FACE_IDS.forEachIndexed { i, id ->
            val score = i + 1
            val tap = button(WatchMoodCardReceiver.ACTION_FACE, state.id, score = score)
            row.setTextViewText(id, view.faces[i])
            row.setContentDescription(id, view.words[i])
            row.setOnClickPendingIntent(id, tap)
            wear.addAction(NotificationCompat.Action.Builder(0, "${view.faces[i]} ${view.words[i]}", tap).build())
        }
        builder.setContentTitle(TITLE)
            .setContentText("One tap for your mood, then tags if you like.")
            .setCustomContentView(row)
            .extend(wear)
    }

    private fun tags(builder: NotificationCompat.Builder, view: WatchMoodCardView, state: State.Tags) {
        val face = "${view.faces[state.score - 1]} ${view.words[state.score - 1]}"
        val summary = if (state.picked.isEmpty()) "Add tags, then Save" else state.picked.joinToString(", ")
        val line = RemoteViews(context.packageName, R.layout.watch_mood_line)
        line.setTextViewText(R.id.watch_mood_line, "$face · $summary")
        val grid = RemoteViews(context.packageName, R.layout.watch_mood_tags)
        grid.setTextViewText(R.id.watch_mood_title, face)
        val wear = NotificationCompat.WearableExtender()
        TAG_IDS.forEachIndexed { i, id ->
            val tag = state.offered.getOrNull(i)
            if (tag == null) {
                grid.setViewVisibility(id, View.GONE)
                return@forEachIndexed
            }
            val on = tag in state.picked
            val label = if (on) "✓ $tag" else tag
            val tap = button(WatchMoodCardReceiver.ACTION_TAG, state.id, index = i, on = !on)
            grid.setViewVisibility(id, View.VISIBLE)
            grid.setTextViewText(id, label)
            grid.setInt(id, "setBackgroundResource", if (on) R.drawable.watch_mood_tag_on else R.drawable.watch_mood_tag)
            grid.setTextColor(id, context.getColor(if (on) R.color.watch_mood_tag_on_text else R.color.watch_mood_tag_text))
            grid.setOnClickPendingIntent(id, tap)
            wear.addAction(NotificationCompat.Action.Builder(0, label, tap).build())
        }
        if (state.offered.size <= TAG_IDS.size / 2) grid.setViewVisibility(R.id.watch_mood_tags_second_row, View.GONE)
        val save = button(WatchMoodCardReceiver.ACTION_SAVE, state.id)
        val skip = button(WatchMoodCardReceiver.ACTION_SKIP, state.id)
        wear.addAction(NotificationCompat.Action.Builder(0, "Save", save).build())
        wear.addAction(NotificationCompat.Action.Builder(0, "Skip", skip).build())
        builder.setContentTitle(face)
            .setContentText(summary)
            .setCustomContentView(line)
            .setCustomBigContentView(grid)
            .addAction(0, "Save", save)
            .addAction(0, "Skip", skip)
            .extend(wear)
    }

    /** A button's intent: explicit, and unique per card and button (its data), so an older card keeps its own extras. */
    private fun button(action: String, cardId: Long, score: Int = 0, index: Int = -1, on: Boolean = false) =
        android.app.PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, WatchMoodCardReceiver::class.java)
                .setAction(action)
                .setData("pixelbrain-watch-mood://card/$cardId/${action.substringAfterLast('.')}/$score/$index/$on".toUri())
                .putExtra(WatchMoodCardReceiver.EXTRA_CARD, cardId)
                .putExtra(WatchMoodCardReceiver.EXTRA_SCORE, score)
                .putExtra(WatchMoodCardReceiver.EXTRA_TAG_INDEX, index)
                .putExtra(WatchMoodCardReceiver.EXTRA_ON, on),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun openMood() = android.app.PendingIntent.getActivity(
        context,
        REQUEST_CODE,
        WidgetNav.openIntent(context, WidgetNav.SCREEN_MOOD),
        android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private companion object {
        const val NOTIF_WATCH_MOOD = 2009
        const val REQUEST_CODE = 3100
        const val TIMEOUT_WORK = "watch_mood_timeout"
        const val TITLE = "How do you feel?"
        val FACE_IDS = intArrayOf(R.id.watch_mood_face_1, R.id.watch_mood_face_2, R.id.watch_mood_face_3, R.id.watch_mood_face_4, R.id.watch_mood_face_5)
        val TAG_IDS = intArrayOf(R.id.watch_mood_tag_1, R.id.watch_mood_tag_2, R.id.watch_mood_tag_3, R.id.watch_mood_tag_4, R.id.watch_mood_tag_5, R.id.watch_mood_tag_6)
    }
}
