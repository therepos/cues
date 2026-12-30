package io.github.therepos.cues

import android.content.ComponentName
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent

/**
 * Play, pause, skip and volume for whatever app is playing. Notification access is what lets
 * Cues see the playing app; nothing about the song is read. Without it the phone's media keys
 * are used, which resume the last player.
 */
class MusicControl(private val context: Context, private val onChange: () -> Unit) {

    private val handler = Handler(Looper.getMainLooper())
    private val component = ComponentName(context, DockListenerService::class.java)
    private var controller: MediaController? = null
    private var listening = false

    /** False when the phone does not let Cues see the playing app (notification access is off). */
    var allowed = false
        private set

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        pick(list.orEmpty())
        onChange()
    }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            onChange()
        }

        override fun onSessionDestroyed() {
            use(null)
            onChange()
        }
    }

    val playing: Boolean
        get() = isPlaying(controller)

    private fun isPlaying(c: MediaController?): Boolean = try {
        when (c?.playbackState?.state) {
            PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING -> true
            else -> false
        }
    } catch (_: Exception) {
        false
    }

    fun start() {
        stop()
        val manager = context.getSystemService(MediaSessionManager::class.java)
        if (manager == null) {
            allowed = false
            return
        }
        try {
            manager.addOnActiveSessionsChangedListener(sessionsListener, component, handler)
            listening = true
            pick(manager.getActiveSessions(component))
            allowed = true
        } catch (_: Exception) {
            // Notification access is off.
            allowed = false
        }
    }

    fun stop() {
        if (listening) {
            try {
                context.getSystemService(MediaSessionManager::class.java)
                    ?.removeOnActiveSessionsChangedListener(sessionsListener)
            } catch (_: Exception) {
            }
            listening = false
        }
        use(null)
    }

    /** The app that is playing, else the first one the phone lists. */
    private fun pick(list: List<MediaController>) {
        use(list.firstOrNull { isPlaying(it) } ?: list.firstOrNull())
    }

    private fun use(next: MediaController?) {
        val current = controller
        if (current != null && next != null && current.sessionToken == next.sessionToken) return
        try {
            current?.unregisterCallback(callback)
        } catch (_: Exception) {
        }
        controller = next
        try {
            next?.registerCallback(callback, handler)
        } catch (_: Exception) {
            controller = null
        }
    }

    fun playPause() {
        val c = controller
        try {
            if (c != null) {
                if (isPlaying(c)) c.transportControls.pause() else c.transportControls.play()
                return
            }
        } catch (_: Exception) {
        }
        mediaKey(if (allowed) KeyEvent.KEYCODE_MEDIA_PLAY else KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
    }

    fun previous() {
        val c = controller
        try {
            if (c != null) {
                c.transportControls.skipToPrevious()
                return
            }
        } catch (_: Exception) {
        }
        mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    }

    fun next() {
        val c = controller
        try {
            if (c != null) {
                c.transportControls.skipToNext()
                return
            }
        } catch (_: Exception) {
        }
        mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
    }

    fun volume(up: Boolean) {
        try {
            context.getSystemService(AudioManager::class.java)?.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                0
            )
        } catch (_: Exception) {
        }
    }

    /** A press of one of the phone's media keys, which goes to the last app that played. */
    private fun mediaKey(code: Int) {
        try {
            val audio = context.getSystemService(AudioManager::class.java) ?: return
            val now = SystemClock.uptimeMillis()
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
        } catch (_: Exception) {
        }
    }
}

/** The camera light. Switching it needs no permission. */
object Torch {
    /** The first camera with a light, or null when the phone has none. */
    fun cameraId(context: Context): String? = try {
        val manager = context.getSystemService(CameraManager::class.java)
        manager?.cameraIdList?.firstOrNull { id ->
            manager.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    } catch (_: Exception) {
        null
    }

    /** False when the phone refused. */
    fun set(context: Context, id: String, on: Boolean): Boolean = try {
        context.getSystemService(CameraManager::class.java)?.setTorchMode(id, on)
        true
    } catch (_: Exception) {
        false
    }
}
