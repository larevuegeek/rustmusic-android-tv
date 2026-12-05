package dev.rustmusic.android.data

import android.content.Context
import dev.rustmusic.android.data.demo.DemoServer
import androidx.annotation.StringRes
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.rustmusic.android.R
import dev.rustmusic.android.playback.Normalization
import dev.rustmusic.android.text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.dataStore by preferencesDataStore(name = "rustmusic")

/** Qualité d'écoute : l'original (bit-perfect quand le téléphone le lit) ou de l'AAC pour économiser les données. */
enum class StreamQuality(@StringRes private val labelId: Int, val bitrate: Int?) {
    LOSSLESS(R.string.data_quality_lossless, null),
    HIGH(R.string.data_quality_high, 320),
    EFFICIENT(R.string.data_quality_efficient, 160);

    val label: String get() = text(labelId)

    /** « AAC 320 kbit/s », ou ce que fait « Sans perte ». */
    val detail: String get() = bitrate?.let { text(R.string.data_quality_aac, it) } ?: text(R.string.data_quality_lossless_detail)
}

data class Session(
    val serverUrl: String? = null,
    val serverName: String? = null,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val sessionId: String? = null,
    val profilId: Long? = null,
    val libraryId: Long? = null,
    val wifiQuality: StreamQuality = StreamQuality.LOSSLESS,
    val cellularQuality: StreamQuality = StreamQuality.HIGH,
    /** Couleur d'accent choisie (#RRGGBB), sinon le vert RustMusic. */
    val accent: String? = null,
    /** 0 : sombre, 1 : clair, 2 : comme le système. */
    val themeMode: Int = 0,
    /** Raccourcis masqués de l'accueil, sous la forme « profil|clé ». */
    val hiddenShortcuts: Set<String> = emptySet(),
    /** Onglets du bas, dans l'ordre (noms de `Tab`) ; vide : ceux par défaut. */
    val bottomTabs: List<String> = emptyList(),
    /** Taille maximale du cache d'écoute, en Mo. */
    val audioCacheMb: Int = 2048,
    /** Dernière durée personnalisée de la minuterie, en minutes. */
    val sleepCustomMin: Int = 20,
    /** Normalisation du volume (ReplayGain). */
    val normalization: Normalization = Normalization.Track,
) {
    val isSignedIn: Boolean get() = serverUrl != null && refreshToken != null
}

/**
 * La session de l'appareil : serveur, jetons, profil et réglages d'écoute.
 * Gardée en mémoire (lecture synchrone par les intercepteurs HTTP) et sur disque (DataStore).
 */
class SessionStore(private val context: Context) {

    private object Keys {
        val server = stringPreferencesKey("server_url")
        val serverName = stringPreferencesKey("server_name")
        val access = stringPreferencesKey("access_token")
        val refresh = stringPreferencesKey("refresh_token")
        val sessionId = stringPreferencesKey("session_id")
        val profil = longPreferencesKey("profil_id")
        val library = longPreferencesKey("library_id")
        val wifi = intPreferencesKey("quality_wifi")
        val cellular = intPreferencesKey("quality_cellular")
        val accent = stringPreferencesKey("accent")
        val theme = intPreferencesKey("theme_mode")
        val hidden = stringSetPreferencesKey("hidden_shortcuts")
        val tabs = stringPreferencesKey("bottom_tabs")
        val audioCache = intPreferencesKey("audio_cache_mb")
        val sleepCustom = intPreferencesKey("sleep_custom_min")
        val normalization = stringPreferencesKey("normalization")
    }

    /**
     * La lecture du disque part dès la création, hors du thread principal (le lancement de l'app
     * n'attend plus) ; le premier accès à la session l'attend si elle n'est pas finie, pour ne
     * jamais montrer une session vide à qui est connecté.
     */
    private val loading = CoroutineScope(Dispatchers.IO).async { read(context.dataStore.data.first()) }
    private val _state by lazy { MutableStateFlow(runBlocking { loading.await() }) }
    val state: StateFlow<Session> by lazy { _state.asStateFlow() }
    val current: Session get() = _state.value

    private fun read(p: Preferences) = Session(
        serverUrl = p[Keys.server],
        serverName = p[Keys.serverName],
        accessToken = p[Keys.access],
        refreshToken = p[Keys.refresh],
        sessionId = p[Keys.sessionId],
        profilId = p[Keys.profil],
        libraryId = p[Keys.library],
        wifiQuality = StreamQuality.entries.getOrElse(p[Keys.wifi] ?: 0) { StreamQuality.LOSSLESS },
        cellularQuality = StreamQuality.entries.getOrElse(p[Keys.cellular] ?: 1) { StreamQuality.HIGH },
        accent = p[Keys.accent],
        themeMode = p[Keys.theme] ?: 0,
        hiddenShortcuts = p[Keys.hidden].orEmpty(),
        bottomTabs = p[Keys.tabs]?.split(',')?.filter { it.isNotBlank() }.orEmpty(),
        audioCacheMb = p[Keys.audioCache] ?: 2048,
        sleepCustomMin = p[Keys.sleepCustom] ?: 20,
        normalization = Normalization.entries.firstOrNull { it.name == p[Keys.normalization] } ?: Normalization.Track,
    )

    /** Une écriture à la fois : OkHttp (jetons renouvelés) et l'interface écrivent en même temps. */
    private val writes = Mutex()

    /**
     * Lecture, transformation et écriture d'un seul tenant : deux mises à jour simultanées ne
     * peuvent plus remettre un refresh token déjà remplacé, ni s'écrire sur disque dans le désordre.
     */
    suspend fun update(transform: (Session) -> Session): Unit = writes.withLock {
        val next = _state.updateAndGet(transform)
        context.dataStore.edit { p ->
            fun <T> put(key: Preferences.Key<T>, value: T?) {
                if (value == null) p.remove(key) else p[key] = value
            }
            put(Keys.server, next.serverUrl)
            put(Keys.serverName, next.serverName)
            put(Keys.access, next.accessToken)
            put(Keys.refresh, next.refreshToken)
            put(Keys.sessionId, next.sessionId)
            put(Keys.profil, next.profilId)
            put(Keys.library, next.libraryId)
            p[Keys.wifi] = next.wifiQuality.ordinal
            p[Keys.cellular] = next.cellularQuality.ordinal
            put(Keys.accent, next.accent)
            p[Keys.theme] = next.themeMode
            p[Keys.hidden] = next.hiddenShortcuts
            put(Keys.tabs, next.bottomTabs.takeIf { it.isNotEmpty() }?.joinToString(","))
            p[Keys.audioCache] = next.audioCacheMb
            p[Keys.sleepCustom] = next.sleepCustomMin
            p[Keys.normalization] = next.normalization.name
        }
    }

    /** Variante bloquante, pour l'authenticator d'OkHttp (déjà hors du thread principal). */
    fun updateBlocking(transform: (Session) -> Session) = runBlocking { update(transform) }

    suspend fun signOut() = update {
        val signedOut = it.copy(accessToken = null, refreshToken = null, sessionId = null, profilId = null, libraryId = null)
        // Sortir de la démo : l'accueil ne doit pas reproposer son adresse factice
        if (it.serverUrl == DemoServer.URL) signedOut.copy(serverUrl = null, serverName = null) else signedOut
    }
}
