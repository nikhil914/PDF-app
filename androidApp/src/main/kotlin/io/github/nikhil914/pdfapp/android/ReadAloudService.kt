package io.github.nikhil914.pdfapp.android

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import io.github.nikhil914.pdfapp.R
import io.github.nikhil914.pdfapp.speech.Narrator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Keeps the app running, and allowed to make a sound, while it reads aloud out of sight. */
class ReadAloudService : Service() {
    private val readAloud get() = (application as PdfApplication).readAloud
    private val handler = Handler(Looper.getMainLooper())
    private val rest = Runnable { stopForeground(STOP_FOREGROUND_DETACH) }
    private var lastStart = 0

    override fun onBind(intent: Intent): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val readAloud = readAloud
        val narrator = readAloud?.narrator
        // First of all and in every case, because the system ends an app that leaves this out after such a start.
        show(readAloud?.notification ?: notificationBase(this).build(), isPlaying = narrator?.state?.value?.isPlaying == true)
        if (narrator == null || !narrator.state.value.isOn) {
            // A button of a notification that outlived its reading.
            finish()
            return START_NOT_STICKY
        }
        readAloud.service = this
        when (intent?.action) {
            PLAY -> narrator.play()
            PAUSE -> narrator.pause()
            PREVIOUS -> narrator.previous()
            NEXT -> narrator.next()
            STOP -> narrator.stop()
        }
        return START_NOT_STICKY
    }

    /** False when the system does not let the service into the foreground. */
    internal fun show(notification: Notification, isPlaying: Boolean): Boolean {
        handler.removeCallbacks(rest)
        if (!isPlaying) handler.postDelayed(rest, REST_AFTER)
        return try {
            startForeground(NOTIFICATION, notification)
            true
        } catch (_: IllegalStateException) {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification)
            false
        }
    }

    internal fun finish() {
        readAloud?.service = null
        handler.removeCallbacks(rest)
        stopForeground(STOP_FOREGROUND_REMOVE)
        // By its number, so that a start on its way still arrives.
        stopSelf(lastStart)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        readAloud?.narrator?.stop()
    }

    override fun onDestroy() {
        handler.removeCallbacks(rest)
        readAloud?.let { if (it.service === this) it.service = null }
    }

    private companion object {
        /** Android wants a player that makes no sound to stay in the foreground no longer than this. */
        const val REST_AFTER = 10 * 60_000L
    }
}

/**
 * The controls of [narrator] outside the app: the notification, the lock screen and the buttons of headphones.
 * They live here and not in the service, which the system ends some time into a long pause.
 */
internal class ReadAloud(private val context: Context, val narrator: Narrator, scope: CoroutineScope) {
    private data class Shown(val title: String, val page: Int?, val pageCount: Int, val isPlaying: Boolean)

    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val wakeLock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pdfapp:read-aloud")
        .apply { setReferenceCounted(false) }
    private var session: MediaSession? = null

    var service: ReadAloudService? = null

    /** Null while nothing is read. */
    var notification: Notification? = null
        private set

    init {
        // The state changes with every word.
        scope.launch {
            narrator.state.map { now ->
                now.document?.let { Shown(it.name, now.page, it.pageCount, now.isPlaying) }
            }.distinctUntilChanged().collect { if (it == null) hide() else show(it) }
        }
        scope.launch {
            narrator.state.map { it.isPlaying to it.sentence }.distinctUntilChanged().collect { (isPlaying) -> stayAwake(isPlaying) }
        }
    }

    private fun show(shown: Shown) {
        val session = session ?: startSession().also { session = it }
        val notification = describe(shown, session)
        this.notification = notification
        val service = service
        val isKeptAlive = when {
            service != null -> service.show(notification, shown.isPlaying)
            shown.isPlaying -> start()
            else -> {
                notifications.notify(NOTIFICATION, notification)
                false
            }
        }
        // A long call ended while the app was out of sight. From Android 17 on nobody would hear what is read now.
        if (shown.isPlaying && !isKeptAlive && !isVisible()) narrator.pause()
    }

    private fun hide() {
        notification = null
        session?.release()
        session = null
        service?.finish()
        notifications.cancel(NOTIFICATION)
    }

    /** The service must be in the foreground before the sound is asked for. */
    private fun play() {
        if (!start(PLAY)) narrator.play()
    }

    private fun start(action: String? = null): Boolean = try {
        context.startForegroundService(order(action))
        true
    } catch (_: IllegalStateException) {
        false
    }

    private fun isVisible(): Boolean {
        val process = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        return process.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }

    /** The time limit is there in case a voice hangs, and starts anew with each sentence. */
    private fun stayAwake(isPlaying: Boolean) {
        if (isPlaying) wakeLock.acquire(LONGEST_SENTENCE) else if (wakeLock.isHeld) wakeLock.release()
    }

    private fun startSession() = MediaSession(context, "read-aloud").apply {
        setCallback(object : MediaSession.Callback() {
            override fun onPlay() = play()

            override fun onPause() = narrator.pause()

            override fun onSkipToNext() = narrator.next()

            override fun onSkipToPrevious() = narrator.previous()

            override fun onStop() = narrator.stop()

            override fun onCustomAction(action: String, extras: Bundle?) {
                if (action == STOP) narrator.stop()
            }
        })
        setSessionActivity(openApp())
        isActive = true
    }

    private fun describe(shown: Shown, session: MediaSession): Notification {
        val place = shown.page?.let { context.getString(R.string.read_aloud_page, it + 1, shown.pageCount) }
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, shown.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, place)
                .build(),
        )
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(ACTIONS)
                .setState(
                    if (shown.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                    1f,
                )
                // From Android 13 on the buttons come from here and not from the notification.
                .addCustomAction(STOP, context.getString(R.string.read_aloud_stop), R.drawable.ic_stop)
                .build(),
        )
        return notificationBase(context)
            .setContentTitle(shown.title)
            .setContentText(place)
            .setContentIntent(openApp())
            .setDeleteIntent(press(STOP))
            .setOngoing(shown.isPlaying)
            .addAction(button(R.drawable.ic_previous, R.string.read_aloud_previous, PREVIOUS))
            .addAction(
                if (shown.isPlaying) {
                    button(R.drawable.ic_pause, R.string.read_aloud_pause, PAUSE)
                } else {
                    button(R.drawable.ic_play, R.string.read_aloud_play, PLAY)
                },
            )
            .addAction(button(R.drawable.ic_next, R.string.read_aloud_next, NEXT))
            .addAction(button(R.drawable.ic_stop, R.string.read_aloud_stop, STOP))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun button(icon: Int, title: Int, action: String) =
        Notification.Action.Builder(Icon.createWithResource(context, icon), context.getString(title), press(action)).build()

    private fun press(action: String) = PendingIntent.getForegroundService(context, 0, order(action), PendingIntent.FLAG_IMMUTABLE)

    private fun order(action: String?) = Intent(context, ReadAloudService::class.java).setAction(action)

    private fun openApp() =
        PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private companion object {
        const val LONGEST_SENTENCE = 10 * 60_000L
        const val ACTIONS = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP
    }
}

private fun notificationBase(context: Context): Notification.Builder {
    val channel = NotificationChannel(CHANNEL, context.getString(R.string.read_aloud), NotificationManager.IMPORTANCE_LOW)
    channel.setShowBadge(false)
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    return Notification.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_read_aloud)
        .setCategory(Notification.CATEGORY_TRANSPORT)
        .setShowWhen(false)
}

private const val CHANNEL = "read-aloud"
private const val NOTIFICATION = 1
private const val PLAY = "play"
private const val PAUSE = "pause"
private const val PREVIOUS = "previous"
private const val NEXT = "next"
private const val STOP = "stop"
