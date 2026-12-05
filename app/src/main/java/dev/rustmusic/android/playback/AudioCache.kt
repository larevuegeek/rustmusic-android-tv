package dev.rustmusic.android.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import java.util.TreeSet

/**
 * Cache d'écoute : chaque morceau lu est gardé sur le téléphone (dans la limite choisie, les
 * moins récemment écoutés partent en premier). Une réécoute ne retélécharge rien, et un morceau
 * déjà écouté en entier se relit sans réseau.
 *
 * La clé ne retient que le morceau et sa qualité (pas l'adresse du serveur ni le profil) : le
 * même fichier sert en Wi-Fi local comme à distance.
 */
class AudioCache(context: Context, maxBytes: Long) {

    private val evictor = ResizableLruEvictor(maxBytes)
    val cache: SimpleCache = SimpleCache(File(context.cacheDir, "audio"), evictor, StandaloneDatabaseProvider(context))

    fun dataSource(upstream: DataSource.Factory): CacheDataSource.Factory =
        CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
            .setCacheKeyFactory(Keys)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    /** Place occupée, en octets. */
    val usedBytes: Long get() = cache.cacheSpace

    /** Nombre de morceaux gardés en entier. */
    val completeCount: Int get() = cache.keys.count { isComplete(it) }

    fun resize(bytes: Long) = synchronized(cache) { evictor.resize(cache, bytes) }

    fun clear() = cache.keys.toList().forEach { runCatching { cache.removeResource(it) } }

    /** Ce flux est-il entièrement sur le téléphone ? (lisible sans réseau) */
    fun isComplete(uri: Uri): Boolean = isComplete(keyOf(uri))

    private fun isComplete(key: String): Boolean {
        val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        return length > 0 && cache.isCached(key, 0, length)
    }

    companion object {
        val Keys = CacheKeyFactory { spec -> keyOf(spec.uri) }

        /** « id|format|débit » : le même morceau en sans perte et en AAC 320 font deux entrées. */
        fun keyOf(uri: Uri): String =
            listOf(uri.lastPathSegment.orEmpty(), uri.getQueryParameter("format").orEmpty(), uri.getQueryParameter("bitrate").orEmpty())
                .joinToString("|")
    }
}

/**
 * L'éviction « moins récemment utilisé » de Media3, avec une taille qu'on peut changer sans
 * relancer l'application. Appelé sous le verrou du cache.
 */
private class ResizableLruEvictor(private var maxBytes: Long) : CacheEvictor {
    private val spans = TreeSet<CacheSpan> { a, b ->
        val byTime = a.lastTouchTimestamp.compareTo(b.lastTouchTimestamp)
        if (byTime != 0) byTime else a.compareTo(b)
    }
    private var size = 0L

    override fun requiresCacheSpanTouches() = true
    override fun onCacheInitialized() = Unit

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != C.LENGTH_UNSET.toLong()) evict(cache, length)
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        spans.add(span); size += span.length
        evict(cache, 0)
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        spans.remove(span); size -= span.length
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        onSpanRemoved(cache, oldSpan)
        onSpanAdded(cache, newSpan)
    }

    fun resize(cache: Cache, bytes: Long) {
        maxBytes = bytes
        evict(cache, 0)
    }

    private fun evict(cache: Cache, required: Long) {
        while (size + required > maxBytes && spans.isNotEmpty()) cache.removeSpan(spans.first())
    }
}
