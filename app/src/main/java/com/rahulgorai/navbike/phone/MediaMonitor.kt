package com.rahulgorai.navbike.phone

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import com.rahulgorai.navbike.AppState
import com.rahulgorai.navbike.MapsNotificationListener
import com.rahulgorai.navbike.NowPlaying
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.protocol.ClusterFrames
import com.rahulgorai.navbike.protocol.PlayState

/**
 * Feature 6: now-playing from *any* player (Spotify, YouTube Music, ...) and the cluster's
 * play / pause / skip buttons driving it. Works through MediaSessionManager, which any app
 * holding notification access may use — no per-player integration.
 */
object MediaMonitor {
    private lateinit var ctx: Context
    private val main = Handler(Looper.getMainLooper())
    private var manager: MediaSessionManager? = null
    private var controller: MediaController? = null
    private var lastFrame: ByteArray? = null

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list.orEmpty()) }

    private val cb = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = push()
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            // A different app starting playback should take over the cluster.
            manager?.let { m -> runCatching { pick(m.getActiveSessions(component())) } }
            push()
        }
        override fun onSessionDestroyed() { main.post { manager?.let { m -> runCatching { pick(m.getActiveSessions(component())) } } } }
    }

    private fun component() = ComponentName(ctx, MapsNotificationListener::class.java)

    fun start(context: Context) = main.post {
        ctx = context.applicationContext
        if (manager != null) return@post
        val m = ctx.getSystemService(MediaSessionManager::class.java) ?: return@post
        try {
            m.addOnActiveSessionsChangedListener(sessionsListener, component(), main)
            manager = m
            pick(m.getActiveSessions(component()))
            main.postDelayed(ticker, 5000)
        } catch (e: SecurityException) {
            AppState.log("Music needs notification access")
        }
    }

    fun shutdown() = main.post {
        manager?.removeOnActiveSessionsChangedListener(sessionsListener)
        controller?.unregisterCallback(cb)
        manager = null; controller = null
        main.removeCallbacks(ticker)
    }

    private fun pick(list: List<MediaController>) {
        val best = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
        if (best?.sessionToken == controller?.sessionToken) return
        controller?.unregisterCallback(cb)
        controller = best
        best?.registerCallback(cb, main)
        push()
    }

    private val ticker = object : Runnable {
        override fun run() {
            // Position only moves while playing; refresh so the cluster's progress keeps up.
            if (controller?.playbackState?.state == PlaybackState.STATE_PLAYING) push(force = true)
            main.postDelayed(this, 5000)
        }
    }

    fun repush() = main.post { lastFrame = null; push() }

    private fun push(force: Boolean = false) {
        val c = controller
        val md = c?.metadata
        val st = c?.playbackState
        val state = when (st?.state) {
            PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING -> PlayState.PLAYING
            null, PlaybackState.STATE_NONE, PlaybackState.STATE_STOPPED -> if (md == null) PlayState.NONE else PlayState.PAUSED
            else -> PlayState.PAUSED
        }
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val artist = (md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty()
        val album = md?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty()
        val dur = ((md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L) / 1000).toInt()
        val pos = st?.let {
            val p = it.position + if (it.state == PlaybackState.STATE_PLAYING)
                ((android.os.SystemClock.elapsedRealtime() - it.lastPositionUpdateTime) * it.playbackSpeed).toLong() else 0L
            (p / 1000).toInt()
        } ?: 0
        AppState.set {
            it.copy(music = if (title.isEmpty()) null else NowPlaying(title, artist, appLabel(c?.packageName), state))
        }
        if (!Settings.now.musicEnabled) return
        val frame = ClusterFrames.music(title, album, artist, pos, dur, state)
        if (!force && lastFrame?.contentEquals(frame) == true) return
        lastFrame = frame
        ClusterLink.sendMusic(frame)
    }

    private fun appLabel(pkg: String?): String = try {
        if (pkg == null) "" else ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg ?: "" }

    private fun t(block: MediaController.TransportControls.() -> Unit) = main.post {
        val c = controller
        if (c == null) AppState.log("No music session to control") else c.transportControls.block()
    }

    fun play() = t { play() }
    fun pause() = t { pause() }
    fun next() = t { skipToNext() }
    fun previous() = t { skipToPrevious() }
    fun stopMusic() = t { stop() }
    fun togglePlay() = main.post {
        if (controller?.playbackState?.state == PlaybackState.STATE_PLAYING) pause() else play()
    }

    fun openPlayer() = main.post {
        val pkg = controller?.packageName ?: "com.spotify.music"
        ctx.packageManager.getLaunchIntentForPackage(pkg)?.let { RideActions.launch(it, "Open music") }
    }
}
