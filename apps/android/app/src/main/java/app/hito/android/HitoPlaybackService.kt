package app.hito.android

import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.hito.android.player.HitoPlayer
import java.lang.ref.WeakReference

object PlaybackSessionRegistry {
    private var activePlayerRef: WeakReference<HitoPlayer>? = null
    private var activeExoRef: WeakReference<ExoPlayer>? = null
    private var activeServiceRef: WeakReference<HitoPlaybackService>? = null
    private var latestMetadata: MediaMetadata? = null

    fun attach(player: HitoPlayer, exoPlayer: ExoPlayer) {
        activePlayerRef = WeakReference(player)
        activeExoRef = WeakReference(exoPlayer)
        activeServiceRef?.get()?.bindActiveSession()
    }

    fun detach(player: HitoPlayer) {
        if (activePlayerRef?.get() === player) {
            activePlayerRef = null
            activeExoRef = null
            latestMetadata = null
            activeServiceRef?.get()?.unbindActiveSession()
        }
    }

    fun registerService(service: HitoPlaybackService) {
        activeServiceRef = WeakReference(service)
        service.bindActiveSession()
    }

    fun unregisterService(service: HitoPlaybackService) {
        if (activeServiceRef?.get() === service) {
            activeServiceRef = null
        }
    }

    fun updateMetadata(metadata: MediaMetadata?) {
        latestMetadata = metadata
    }

    fun currentHitoPlayer(): HitoPlayer? = activePlayerRef?.get()

    fun currentExoPlayer(): ExoPlayer? = activeExoRef?.get()

    fun currentMetadata(): MediaMetadata? = latestMetadata
}

@OptIn(UnstableApi::class)
class HitoPlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var fallbackPlayer: ExoPlayer? = null

    override fun onCreate() {
        super.onCreate()
        PlaybackSessionRegistry.registerService(this)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        if (mediaSession == null) {
            bindActiveSession()
        }
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = PlaybackSessionRegistry.currentHitoPlayer()
        if (player == null || player.state.value != HitoPlayer.State.Playing) {
            stopSelf()
        }
    }

    fun bindActiveSession() {
        val exo = PlaybackSessionRegistry.currentExoPlayer() ?: ensureFallbackPlayer()
        val wrapped = createForwardingPlayer(exo)
        val existing = mediaSession
        if (existing != null) {
            existing.player = wrapped
        } else {
            mediaSession = MediaSession.Builder(this, wrapped).build()
        }
    }

    fun unbindActiveSession() {
        val existing = mediaSession ?: return
        existing.player = ensureFallbackPlayer()
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun ensureFallbackPlayer(): ExoPlayer {
        fallbackPlayer?.let { return it }
        return ExoPlayer.Builder(this).build().also { fallbackPlayer = it }
    }

    private fun createForwardingPlayer(exoPlayer: ExoPlayer): Player {
        return object : ForwardingPlayer(exoPlayer) {
            override fun play() {
                val hitoPlayer = PlaybackSessionRegistry.currentHitoPlayer()
                if (hitoPlayer != null) {
                    if (hitoPlayer.state.value != HitoPlayer.State.Playing) {
                        hitoPlayer.toggle()
                    }
                } else {
                    super.play()
                }
            }

            override fun pause() {
                val hitoPlayer = PlaybackSessionRegistry.currentHitoPlayer()
                if (hitoPlayer != null) {
                    hitoPlayer.pause()
                } else {
                    super.pause()
                }
            }

            override fun seekTo(positionMs: Long) {
                val hitoPlayer = PlaybackSessionRegistry.currentHitoPlayer()
                if (hitoPlayer != null) {
                    hitoPlayer.seek(positionMs.toDouble() / 1000.0)
                } else {
                    super.seekTo(positionMs)
                }
            }

            override fun seekToNext() {
                val hitoPlayer = PlaybackSessionRegistry.currentHitoPlayer()
                if (hitoPlayer != null) {
                    hitoPlayer.next()
                } else {
                    super.seekToNext()
                }
            }

            override fun seekToNextMediaItem() {
                val hitoPlayer = PlaybackSessionRegistry.currentHitoPlayer()
                if (hitoPlayer != null) {
                    hitoPlayer.next()
                } else {
                    super.seekToNextMediaItem()
                }
            }

            override fun seekToPrevious() {
                val hitoPlayer = PlaybackSessionRegistry.currentHitoPlayer()
                if (hitoPlayer != null) {
                    hitoPlayer.previous()
                } else {
                    super.seekToPrevious()
                }
            }

            override fun seekToPreviousMediaItem() {
                val hitoPlayer = PlaybackSessionRegistry.currentHitoPlayer()
                if (hitoPlayer != null) {
                    hitoPlayer.previous()
                } else {
                    super.seekToPreviousMediaItem()
                }
            }

            override fun hasNextMediaItem(): Boolean {
                val hitoPlayer = PlaybackSessionRegistry.currentHitoPlayer()
                return hitoPlayer?.queueState?.value?.hasNext ?: super.hasNextMediaItem()
            }

            override fun hasPreviousMediaItem(): Boolean {
                val hitoPlayer = PlaybackSessionRegistry.currentHitoPlayer()
                return hitoPlayer?.current != null || super.hasPreviousMediaItem()
            }

            override fun getMediaMetadata(): MediaMetadata {
                return PlaybackSessionRegistry.currentMetadata() ?: super.getMediaMetadata()
            }

            override fun getAvailableCommands(): Player.Commands {
                return super.getAvailableCommands()
                    .buildUpon()
                    .addAll(
                        COMMAND_PLAY_PAUSE,
                        COMMAND_SEEK_TO_NEXT,
                        COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                        COMMAND_SEEK_TO_PREVIOUS,
                        COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                        COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                        COMMAND_GET_CURRENT_MEDIA_ITEM,
                        COMMAND_GET_METADATA
                    )
                    .build()
            }
        }
    }

    override fun onDestroy() {
        PlaybackSessionRegistry.unregisterService(this)
        mediaSession?.release()
        mediaSession = null
        fallbackPlayer?.release()
        fallbackPlayer = null
        super.onDestroy()
    }
}
