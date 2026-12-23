package com.muffledduck.app.record

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FileInputStream
import java.io.IOException

/**
 * [FilePlayer] on Android's MediaPlayer. It holds audio focus only while playing, and pauses when it
 * loses it (ducking counts) or when the headphones are unplugged. It never resumes by itself.
 *
 * [open] runs on the audio-control thread and prepares the new player outside the lock, so that the
 * main thread never waits for it.
 * [log] takes one line for each failure, never with a name or a path.
 */
class AndroidFilePlayer(private val context: Context, private val log: (String) -> Unit = {}) : FilePlayer {
    private class Loaded(val player: MediaPlayer, val durationMs: Long, val onStopped: (failed: Boolean) -> Unit)

    private val audio: AudioManager = context.getSystemService(AudioManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()
    private var loaded: Loaded? = null
    private var listeningForNoise = false

    private val attributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val focusRequest: AudioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes)
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener(
            { change -> if (change < 0) pauseByItself() }, // every kind of loss
            mainHandler,
        )
        .build()

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                pauseByItself()
            }
        }
    }

    override fun open(file: File, onStopped: (failed: Boolean) -> Unit): Boolean {
        close()
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(attributes)
            // A descriptor, not a path: no character of a name can be read as part of a URI.
            FileInputStream(file).use { player.setDataSource(it.fd) }
            player.prepare()
        } catch (e: IOException) {
            return giveUp(player, file, e)
        } catch (e: RuntimeException) { // MediaPlayer's IllegalState, IllegalArgument, Security
            return giveUp(player, file, e)
        }
        player.setOnCompletionListener { mainHandler.post { onCompletion(player) } }
        player.setOnErrorListener { _, what, extra ->
            log("playback error: what $what, extra $extra")
            mainHandler.post { onError(player) }
            true // handled: no completion callback on top
        }
        synchronized(lock) {
            loaded = Loaded(player, player.duration.toLong().coerceAtLeast(0), onStopped)
        }
        return true
    }

    private fun giveUp(player: MediaPlayer, file: File, e: Exception): Boolean {
        player.release()
        log("cannot open for playback: ${e.describedWithout(file)}")
        return false
    }

    override fun play(): Boolean = synchronized(lock) {
        val current = loaded ?: return false
        val focus = audio.requestAudioFocus(focusRequest)
        if (focus != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            log("playback refused: audio focus result $focus")
            return false
        }
        current.player.start()
        if (!listeningForNoise) {
            context.registerReceiver(noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
            listeningForNoise = true
        }
        true
    }

    override fun pause() {
        synchronized(lock) {
            val player = loaded?.player ?: return
            if (player.isPlaying) {
                player.pause()
            }
            stopListening()
        }
    }

    override fun seekTo(positionMs: Long) {
        synchronized(lock) {
            val current = loaded ?: return
            current.player.seekTo(positionMs.coerceIn(0, current.durationMs), MediaPlayer.SEEK_CLOSEST)
        }
    }

    override val positionMs: Long
        get() = synchronized(lock) { loaded?.player?.currentPosition?.toLong() ?: 0 }

    override val durationMs: Long
        get() = synchronized(lock) { loaded?.durationMs ?: 0 }

    override fun close() {
        synchronized(lock) {
            val current = loaded ?: return
            loaded = null
            stopListening()
            current.player.release()
        }
    }

    /** Focus lost or headphones unplugged, main thread. */
    private fun pauseByItself() {
        val onStopped = synchronized(lock) {
            val current = loaded ?: return
            if (!current.player.isPlaying) {
                return
            }
            current.player.pause()
            stopListening()
            current.onStopped
        }
        onStopped(false)
    }

    private fun onCompletion(player: MediaPlayer) {
        val onStopped = synchronized(lock) {
            val current = loaded?.takeIf { it.player === player } ?: return // closed meanwhile
            if (current.player.isPlaying) {
                return // played again before this arrived
            }
            current.player.seekTo(0)
            stopListening()
            current.onStopped
        }
        onStopped(false)
    }

    private fun onError(player: MediaPlayer) {
        val onStopped = synchronized(lock) {
            val current = loaded?.takeIf { it.player === player } ?: return
            close() // a player in error cannot be used again
            current.onStopped
        }
        onStopped(true)
    }

    /** Not playing any more: gives up the focus and the headphones receiver. Under [lock]. */
    private fun stopListening() {
        if (listeningForNoise) {
            context.unregisterReceiver(noisyReceiver)
            listeningForNoise = false
        }
        audio.abandonAudioFocusRequest(focusRequest)
    }
}
