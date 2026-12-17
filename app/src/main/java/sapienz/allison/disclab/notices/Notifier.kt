package sapienz.allison.disclab.notices

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import sapienz.allison.disclab.R
import sapienz.allison.disclab.hole.parText
import kotlin.math.abs

/** The app's three notifications. */
interface Notifier {
    /** Posts that the tier that the Auto route can use changed, as [notice] says. */
    fun routeChanged(notice: RouteNotice)

    /** Posts that [count] throws whose saves waited on the phone were saved in the cloud. */
    fun waitingSavesSaved(count: Int)

    /** Posts that the player finished a hole of [par] in [strokes]. */
    fun holeFinished(strokes: Int, par: Int)
}

/** Returns true when the app may post notifications: below Android 13, or with the notification permission. */
fun Context.mayPostNotifications(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

/**
 * [Notifier] that posts through Android's notification manager in [context], on the channels
 * [ROUTE_CHANNEL], [SAVES_CHANNEL] and [HOLE_CHANNEL]; each expands to its whole text, and a tap opens the app. It
 * posts nothing without the permission or with the app's notifications switched off, and each
 * notification replaces the last of its kind.
 */
class AndroidNotifier(private val context: Context) : Notifier {
    init {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannels(
            listOf(
                NotificationChannel(ROUTE_CHANNEL, context.getString(R.string.notify_channel_route), NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = context.getString(R.string.notify_channel_route_detail) },
                NotificationChannel(SAVES_CHANNEL, context.getString(R.string.notify_channel_saves), NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = context.getString(R.string.notify_channel_saves_detail) },
                NotificationChannel(HOLE_CHANNEL, context.getString(R.string.notify_channel_hole), NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = context.getString(R.string.notify_channel_hole_detail) },
            ),
        )
    }

    override fun routeChanged(notice: RouteNotice) = when (notice) {
        RouteNotice.EDGE_LOST -> post(
            ROUTE_CHANNEL, ROUTE_ID, context.getString(R.string.notify_edge_lost_title), context.getString(R.string.notify_edge_lost_text),
        )

        RouteNotice.EDGE_BACK -> post(
            ROUTE_CHANNEL, ROUTE_ID, context.getString(R.string.notify_edge_back_title), context.getString(R.string.notify_edge_back_text),
        )
    }

    override fun waitingSavesSaved(count: Int) = post(
        SAVES_CHANNEL,
        SAVES_ID,
        context.resources.getQuantityString(R.plurals.notify_saves_title, count, count),
        context.getString(R.string.notify_saves_text),
    )

    override fun holeFinished(strokes: Int, par: Int) = post(
        HOLE_CHANNEL,
        HOLE_ID,
        context.resources.getQuantityString(
            R.plurals.hole_finished, strokes, strokes, context.getString(parText(strokes - par), "${abs(strokes - par)}"),
        ),
        context.getString(R.string.notify_hole_text),
    )

    /** Posts the notification [id] with [title] and [text] on [channel], when the app may. */
    private fun post(channel: String, id: Int, title: String, text: String) {
        val manager = NotificationManagerCompat.from(context)
        if (!context.mayPostNotifications() || !manager.areNotificationsEnabled()) return
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, id, it, PendingIntent.FLAG_IMMUTABLE)
        }
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            // Lets the shade expand the notification to the whole text.
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(id, notification)
        } catch (_: SecurityException) {
            // The permission was withdrawn after the check.
        }
    }

    private companion object {
        /** ID of the route notification's channel. */
        const val ROUTE_CHANNEL = "route"

        /** ID of the saves notification's channel. */
        const val SAVES_CHANNEL = "saves"

        /** ID of the finished hole's channel. */
        const val HOLE_CHANNEL = "hole"

        /** ID of the route notification, which each change replaces. */
        const val ROUTE_ID = 1

        /** ID of the saves notification, which each delivery replaces. */
        const val SAVES_ID = 2

        /** ID of the finished hole's notification, which each finished hole replaces. */
        const val HOLE_ID = 3
    }
}
