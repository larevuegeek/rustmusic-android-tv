package dev.rustmusic.android.playback

import android.content.Intent
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.rustmusic.android.MainActivity
import dev.rustmusic.android.app
import dev.rustmusic.android.data.Track
import dev.rustmusic.android.data.catching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Le lecteur en tâche de fond : ExoPlayer, session média (notification, écran de verrouillage,
 * casque Bluetooth) et bibliothèque à parcourir pour Android Auto ([AutoLibrary]).
 * Les flux passent par le cache d'écoute.
 */
class PlaybackService : MediaLibraryService() {

    private var session: MediaLibrarySession? = null
    private var exo: ExoPlayer? = null
    private var resumePoint: ResumePoint? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val library by lazy { AutoLibrary(app) }
    private val searches = ConcurrentHashMap<String, List<MediaItem>>()

    override fun onCreate() {
        super.onCreate()
        val http = app.client.http
        val dataSource = OkHttpDataSource.Factory(http)
        // Les flux passent par le cache d'écoute ; les pochettes de la notification, non. Le cache
        // (index lu sur disque) n'est ouvert qu'à la première lecture, sur le fil du lecteur
        val audio = DataSource.Factory { app.audioCache.dataSource(dataSource).createDataSource() }

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(audio))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        exo = player

        // Aléatoire : le morceau choisi (ou en cours, à l'activation) joue en premier, puis tout le reste
        player.setShuffleOrder(StartFirstShuffleOrder(0))
        player.addListener(object : Player.Listener {
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (shuffleModeEnabled && player.mediaItemCount > 0) {
                    player.setShuffleOrder(StartFirstShuffleOrder(player.mediaItemCount, player.currentMediaItemIndex))
                }
            }
        })

        // ReplayGain : le gain du morceau en cours, au changement de morceau ou de réglage
        val gainPlayer = GainPlayer(player)
        fun applyGain() = gainPlayer.setGain(player.currentMediaItem.gainFactor(app.store.current.normalization))
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = applyGain()
        })
        scope.launch { app.store.state.map { it.normalization }.distinctUntilChanged().collect { applyGain() } }

        // Un appareil du réseau joue : « lecture » (notification, casque, widget) le pilote lui, au
        // lieu de relancer aussi le téléphone
        val sessionPlayer = RemoteAwarePlayer(gainPlayer) { app.player.playOnRemote() }

        session = MediaLibrarySession.Builder(this, sessionPlayer, Callback())
            .setSessionActivity(MainActivity.openIntent(this, requestCode = 0, openPlayer = true))
            .setBitmapLoader(CacheBitmapLoader(DataSourceBitmapLoader.Builder(this).setDataSourceFactory(dataSource).build()))
            .build()

        resumePoint = ResumePoint(sessionPlayer, app.repository, scope)
    }

    private inner class Callback : MediaLibrarySession.Callback {

        private val signedIn get() = app.store.current.let { it.isSignedIn && it.profilId != null }

        // La commande « pause à la fin du morceau » de la minuterie, en plus des commandes usuelles
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon().add(PauseAtEnd.command).build(),
                )
                .build()

        override fun onCustomCommand(
            session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == PauseAtEnd.ACTION) {
                exo?.pauseAtEndOfMediaItems = args.getBoolean(PauseAtEnd.ARG_ON)
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val extras = Bundle().apply {
                putBoolean("android.media.browse.SEARCH_SUPPORTED", true)
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
            }
            return Futures.immediateFuture(LibraryResult.ofItem(library.root, LibraryParams.Builder().setExtras(extras).build()))
        }

        override fun onGetChildren(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String,
            page: Int, pageSize: Int, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            if (!signedIn && parentId != AutoLibrary.ROOT) return@future LibraryResult.ofError(SessionError.ERROR_SESSION_AUTHENTICATION_EXPIRED)
            catching { library.children(parentId) }
                .map { LibraryResult.ofItemList(it.page(page, pageSize), params) }
                .getOrElse { LibraryResult.ofError(SessionError.ERROR_IO) }
        }

        override fun onGetItem(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(
            library.item(mediaId)?.let { LibraryResult.ofItem(it, null) } ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE),
        )

        override fun onSearch(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> = scope.future {
            val found = catching { library.search(query) }.getOrDefault(emptyList())
            searches[query] = found
            session.notifySearchResultChanged(browser, query, found.size, params)
            LibraryResult.ofVoid()
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String,
            page: Int, pageSize: Int, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val found = searches[query] ?: catching { library.search(query) }.getOrDefault(emptyList())
            LibraryResult.ofItemList(found.page(page, pageSize), params)
        }

        /**
         * Les éléments de l'app arrivent avec l'adresse de leur flux ; ceux de la voiture n'ont
         * qu'un identifiant (ou une recherche vocale) : on les remplace par la liste à jouer.
         */
        override fun onSetMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val single = mediaItems.singleOrNull()
            if (single == null || single.requestMetadata.mediaUri != null || single.localConfiguration != null) {
                return Futures.immediateFuture(
                    MediaSession.MediaItemsWithStartPosition(mediaItems.map { it.withPlayableUri() }, startIndex, startPositionMs),
                )
            }
            return scope.future {
                val query = single.requestMetadata.searchQuery
                val (tracks, start) = if (single.mediaId.isBlank() || query != null) {
                    library.playFromSearch(query.orEmpty())
                } else {
                    library.resolve(single.mediaId)
                }
                MediaSession.MediaItemsWithStartPosition(items(tracks), start.coerceIn(0, (tracks.size - 1).coerceAtLeast(0)), C.TIME_UNSET)
            }
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = scope.future {
            mediaItems.flatMap { item ->
                if (item.requestMetadata.mediaUri != null || item.localConfiguration != null) listOf(item.withPlayableUri())
                else catching { items(library.resolve(item.mediaId).first) }.getOrDefault(emptyList())
            }.toMutableList()
        }

        /** Bouton lecture du casque ou de la voiture, lecteur vide : reprendre la dernière écoute. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            // D'abord la dernière écoute de ce téléphone (celle que montre le widget, lue hors du
            // thread principal), sinon l'historique du serveur
            withContext(Dispatchers.IO) { app.repository.localResume() }?.let {
                return@future MediaSession.MediaItemsWithStartPosition(items(it.tracks), it.index, it.positionMs)
            }
            val resume = app.repository.resumeQueue()
            MediaSession.MediaItemsWithStartPosition(
                items(resume?.tracks.orEmpty()), resume?.index ?: 0, resume?.positionMs ?: 0,
            )
        }

        /** Les éléments à lire, préparés hors du thread principal (JSON, adresses, cache d'écoute). */
        private suspend fun items(tracks: List<Track>): List<MediaItem> = withContext(Dispatchers.Default) { app.mediaItems.items(tracks) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        resumePoint?.release()
        resumePoint = null
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}

/**
 * Le lecteur vu par la session. Pendant l'écoute sur un appareil du réseau, une demande de lecture
 * venue d'ailleurs que l'app ([interceptPlay] rend vrai) va à l'appareil : sinon le téléphone
 * jouerait en même temps que lui.
 */
private class RemoteAwarePlayer(player: Player, private val interceptPlay: () -> Boolean) : ForwardingPlayer(player) {
    override fun play() {
        if (!interceptPlay()) super.play()
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (!playWhenReady || !interceptPlay()) super.setPlayWhenReady(playWhenReady)
    }
}

private fun <T> List<T>.page(page: Int, size: Int): ImmutableList<T> =
    if (size <= 0 || size == Int.MAX_VALUE) ImmutableList.copyOf(this)
    else ImmutableList.copyOf(drop(page * size).take(size))
