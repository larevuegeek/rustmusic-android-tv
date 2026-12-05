package dev.rustmusic.android

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dev.rustmusic.android.data.ApiClient
import dev.rustmusic.android.data.demo.DemoServer
import dev.rustmusic.android.data.Reachability
import dev.rustmusic.android.data.Repository
import dev.rustmusic.android.data.SessionStore
import dev.rustmusic.android.playback.AudioCache
import dev.rustmusic.android.playback.MediaItemFactory
import dev.rustmusic.android.playback.PlayerConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Les objets partagés de l'application (pas de framework d'injection : il y en a peu). */
class AppContainer(context: Context) {
    /**
     * Portée des actions qui doivent aller au bout même si l'écran ou la feuille qui les lance
     * disparaît (j'aime, déconnexion, changement de profil). Vit aussi longtemps que le processus ;
     * chaque action attrape ses erreurs (`catching`), sans quoi l'application s'arrêterait.
     */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val store = SessionStore(context)
    val reach = Reachability(context)
    val client = ApiClient(store, reach, context.cacheDir, DemoServer(context.assets))
    /** Ouvert hors du thread principal au lancement ([RustMusicApp.onCreate]) ; `lazy` le garde unique. */
    val audioCache by lazy { AudioCache(context, store.current.audioCacheMb * 1024L * 1024L) }
    val repository = Repository(client, store, context.filesDir.resolve("offline"))
    /** Les éléments à lire (flux, pochettes), pour l'app et pour le service. */
    val mediaItems = MediaItemFactory(context, client, store) { audioCache }
    val player = PlayerConnection(context, repository, client, mediaItems)
}

class RustMusicApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Texts.context = this
        container = AppContainer(this)
        // Le cache d'écoute lit son index sur disque à l'ouverture : le faire ici, hors du thread
        // principal, plutôt qu'au premier morceau lancé
        container.scope.launch(Dispatchers.IO) { runCatching { container.audioCache.usedBytes } }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { container.client.http })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.25).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("covers"))
                    .maxSizeBytes(256L * 1024 * 1024)
                    .build()
            }
            .crossfade(true)
            .build()
}

val Context.app: AppContainer get() = (applicationContext as RustMusicApp).container
