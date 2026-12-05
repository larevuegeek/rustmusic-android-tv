package dev.rustmusic.android.data

import android.os.Build
import dev.rustmusic.android.BuildConfig
import dev.rustmusic.android.R
import dev.rustmusic.android.data.demo.DemoServer
import dev.rustmusic.android.text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Authenticator
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

val AppJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    isLenient = true
}

/** Formats que Media3 décode sur tous les téléphones : le reste est converti en FLAC par le serveur. */
const val SUPPORTED_CODECS = "flac,mp3,aac,vorbis,opus,wav"

/**
 * Client HTTP partagé (API, pochettes, flux audio).
 *
 * Les requêtes de l'API partent vers un hôte factice, réécrit vers le serveur courant : le
 * même Retrofit sert même quand on change de serveur. Le jeton d'accès (15 min) est renouvelé
 * sur un 401 avec le refresh token, qui tourne à chaque renouvellement.
 */
class ApiClient(private val store: SessionStore, val reach: Reachability, cacheDir: File, private val demo: DemoServer) {

    private val _signedOut = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Émis quand la session est révoquée côté serveur : retour à l'écran de connexion. */
    val signedOut: SharedFlow<Unit> = _signedOut

    private val deviceName = listOfNotNull(Build.MANUFACTURER.replaceFirstChar { it.uppercase() }, Build.MODEL)
        .distinct().joinToString(" ")

    private fun server(): HttpUrl? = store.current.serverUrl?.toHttpUrlOrNull()

    private val rewriteHost = Interceptor { chain ->
        val request = chain.request()
        if (request.url.host != PLACEHOLDER_HOST) return@Interceptor chain.proceed(request)
        val base = server() ?: throw IOException(text(R.string.data_err_no_server))
        val url = base.newBuilder()
            .addPathSegments(request.url.encodedPath.trimStart('/'))
            .encodedQuery(request.url.encodedQuery)
            .build()
        chain.proceed(request.newBuilder().url(url).build())
    }

    /** Qui appelle : l'application mobile, et le nom du téléphone (liste des appareils connectés). */
    private fun Request.Builder.clientHeaders(): Request.Builder = this
        .header("X-RustMusic-Client", "mobile")
        .header("X-RustMusic-Device", deviceName)

    private val headers = Interceptor { chain ->
        val request = chain.request()
        val builder = request.newBuilder()
            .clientHeaders()
            .header("User-Agent", "RustMusic-Android/${BuildConfig.VERSION_NAME}")
        val session = store.current
        if (isOurServer(request.url)) {
            session.accessToken?.let { if (request.header("Authorization") == null) builder.header("Authorization", "Bearer $it") }
            session.profilId?.let { builder.header("X-Profil-Id", it.toString()) }
            session.sessionId?.let { builder.header("X-RustMusic-Session", it) }
            builder.header("X-RustMusic-Codecs", SUPPORTED_CODECS)
            // Les messages du serveur, dans la langue du téléviseur s'il la connaît
            builder.header("Accept-Language", java.util.Locale.getDefault().toLanguageTag())
        }
        chain.proceed(builder.build())
    }

    /** Chaque réponse ou échec réseau du serveur renseigne [Reachability] (pas les lectures du cache). */
    private val reachReport = Interceptor { chain ->
        val request = chain.request()
        if (!isOurServer(request.url) || request.cacheControl.onlyIfCached) return@Interceptor chain.proceed(request)
        try {
            chain.proceed(request).also { reach.reportSuccess() }
        } catch (e: IOException) {
            if (!chain.call().isCanceled()) reach.reportFailure()
            throw e
        }
    }

    /**
     * Hors ligne ou serveur injoignable : une page de l'API déjà vue est resservie depuis le
     * cache HTTP (sa dernière version), plutôt qu'un écran d'erreur.
     */
    private val offlineFallback = Interceptor { chain ->
        val request = chain.request()
        val api = request.method == "GET" && isOurServer(request.url) && isCachedApi(request.url.encodedPath)
        // Serveur déjà connu injoignable : le cache tout de suite, plutôt qu'attendre le délai de connexion
        // (la sonde de [Reachability] prévient quand il revient, et les écrans se rechargent)
        if (api && (reach.isOffline || reach.isServerDown)) {
            val cached = chain.proceed(request.newBuilder().cacheControl(CacheControl.FORCE_CACHE).build())
            if (cached.code != 504) return@Interceptor cached
            cached.close()
        }
        try {
            chain.proceed(request)
        } catch (e: IOException) {
            if (!api || chain.call().isCanceled()) throw e
            val cached = chain.proceed(request.newBuilder().cacheControl(CacheControl.FORCE_CACHE).build())
            if (cached.code == 504) { cached.close(); throw e }
            cached
        }
    }

    /**
     * Ce que le cache HTTP garde : les réponses de l'API (toujours revalidées en ligne, propres
     * à chaque profil), jamais les flux ni les pochettes, qui ont leurs propres caches.
     */
    private val cachePolicy = Interceptor { chain ->
        val request = chain.request()
        val response = chain.proceed(request)
        if (request.method != "GET" || !isOurServer(request.url)) return@Interceptor response
        if (response.isSuccessful && isCachedApi(request.url.encodedPath)) {
            response.newBuilder()
                .header("Cache-Control", "max-age=0")
                .header("Vary", "X-Profil-Id")
                .removeHeader("Pragma").removeHeader("Expires")
                .build()
        } else {
            response.newBuilder().header("Cache-Control", "no-store").build()
        }
    }

    private fun isCachedApi(path: String) =
        path.startsWith("/api/") && !path.startsWith("/api/stream") && !path.startsWith("/api/covers") && !path.startsWith("/api/auth") &&
            // L'état d'un lecteur du réseau change sans cesse : jamais resservi depuis le cache
            !path.startsWith("/api/network")

    /** Le serveur répond-il ? (pour la sonde de [Reachability]) */
    suspend fun ping(): Boolean = withContext(Dispatchers.IO) {
        val base = server() ?: return@withContext false
        if (base.host == DemoServer.HOST) return@withContext true
        catching { bare.newCall(serverInfoRequest(base)).execute().use { it.isSuccessful } }.getOrDefault(false)
    }

    /** La fiche du serveur (`api/server`), ouverte sans session. */
    private fun serverInfoRequest(base: HttpUrl): Request =
        Request.Builder().url(base.newBuilder().addPathSegments("api/server").build()).build()

    private fun isOurServer(url: HttpUrl): Boolean {
        val base = server() ?: return false
        return url.host == base.host && url.port == base.port
    }

    private val refreshLock = Any()

    private val authenticator = object : Authenticator {
        override fun authenticate(route: Route?, response: Response): Request? {
            val request = response.request
            if (!isOurServer(request.url) || isPublicAuth(request.url.encodedPath)) return null
            if (responseCount(response) >= 2) return null
            val sentToken = request.header("Authorization")?.removePrefix("Bearer ")

            synchronized(refreshLock) {
                val session = store.current
                // Un autre appel a déjà renouvelé la session : rejouer avec le nouveau jeton
                if (session.accessToken != null && session.accessToken != sentToken) {
                    return request.newBuilder().header("Authorization", "Bearer ${session.accessToken}").build()
                }
                val refresh = session.refreshToken ?: return null
                when (val result = refreshSession(refresh)) {
                    is Refresh.Renewed -> {
                        val fresh = result.session
                        store.updateBlocking {
                            it.copy(accessToken = fresh.accessToken, refreshToken = fresh.refreshToken, sessionId = fresh.sessionId ?: it.sessionId)
                        }
                        return request.newBuilder().header("Authorization", "Bearer ${fresh.accessToken}").build()
                    }
                    // Le serveur a refusé le refresh token : la session est finie
                    Refresh.Rejected -> {
                        store.updateBlocking { it.copy(accessToken = null, refreshToken = null) }
                        _signedOut.tryEmit(Unit)
                        return null
                    }
                    // Serveur injoignable ou en difficulté : on garde la session, seule cette requête échoue
                    // (en erreur réseau : le cache hors ligne peut encore servir, et rien ne se lit comme un refus)
                    Refresh.Failed -> {
                        response.close()
                        throw IOException(text(R.string.data_err_session_not_renewed))
                    }
                }
            }
        }
    }

    /**
     * Les routes d'authentification sans session (connexion, renouvellement, code de double
     * authentification, appairage, mot de passe oublié) : jamais de renouvellement sur leur 401.
     * Les autres (`auth/sessions`, `auth/2fa`, `auth/password`…) demandent une session comme le reste.
     */
    private fun isPublicAuth(path: String): Boolean {
        val p = path.trimEnd('/')
        return PUBLIC_AUTH.any { p.endsWith("/api/auth/$it") }
    }

    private sealed interface Refresh {
        class Renewed(val session: AppSession) : Refresh
        data object Rejected : Refresh
        data object Failed : Refresh
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) { count++; prior = prior.priorResponse }
        return count
    }

    /**
     * Renouvelle la session. Seul un refus explicite du serveur (400, 401, 403) y met fin ; une
     * coupure, un délai dépassé ou une erreur 5xx/429 laissent les jetons en place.
     */
    private fun refreshSession(refreshToken: String): Refresh {
        val base = server() ?: return Refresh.Failed
        val body = AppJson.encodeToString(RefreshRequest.serializer(), RefreshRequest(refreshToken))
            .toRequestBody(JSON)
        val request = Request.Builder()
            .url(base.newBuilder().addPathSegments("api/auth/refresh").build())
            .post(body)
            .clientHeaders()
            .build()
        return runCatching {
            bare.newCall(request).execute().use { res ->
                when {
                    res.code == 400 || res.code == 401 || res.code == 403 -> Refresh.Rejected
                    !res.isSuccessful -> Refresh.Failed
                    else -> {
                        val envelope = AppJson.decodeFromString(Envelope.serializer(AppSession.serializer()), res.body.string())
                        envelope.data?.let { Refresh.Renewed(it) } ?: Refresh.Failed
                    }
                }
            }
        }.getOrDefault(Refresh.Failed)
    }

    /** Client sans session, pour sonder un serveur et renouveler les jetons. */
    private val bare: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    init { reach.ping = { ping() } }

    /** Client complet : API, pochettes (Coil) et flux audio (Media3). */
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .cache(Cache(cacheDir.resolve("http"), 50L * 1024 * 1024))
        .addInterceptor(rewriteHost)
        // Mode démo : le serveur intégré répond avant tout le reste (ni cache, ni réseau)
        .addInterceptor(demo)
        .addInterceptor(offlineFallback)
        .addInterceptor(reachReport)
        .addInterceptor(headers)
        .addNetworkInterceptor(cachePolicy)
        .authenticator(authenticator)
        .apply {
            if (BuildConfig.DEBUG) {
                addInterceptor(HttpLoggingInterceptor().setLevel(HttpLoggingInterceptor.Level.BASIC))
            }
        }
        .build()

    val api: RustMusicApi = Retrofit.Builder()
        .baseUrl("http://$PLACEHOLDER_HOST/")
        .client(http)
        .addConverterFactory(AppJson.asConverterFactory(JSON))
        .build()
        .create(RustMusicApi::class.java)

    /** Vérifie qu'une adresse répond comme un serveur RustMusic ; renvoie l'adresse normalisée. */
    suspend fun probe(rawUrl: String): Pair<String, ServerInfo> = withContext(Dispatchers.IO) {
        val candidates = normalizeCandidates(rawUrl)
        var lastError: Exception? = null
        for (candidate in candidates) {
            try {
                val url = candidate.toHttpUrlOrNull() ?: continue
                bare.newCall(serverInfoRequest(url)).execute().use { res ->
                    if (!res.isSuccessful) throw IOException(text(R.string.data_err_http_status, res.code))
                    val info = AppJson.decodeFromString(Envelope.serializer(ServerInfo.serializer()), res.body.string()).data
                        ?: throw IOException(text(R.string.data_err_unexpected_response))
                    if (info.product != null && info.product != "rustmusic-server") {
                        throw IOException(text(R.string.data_err_not_rustmusic))
                    }
                    return@withContext candidate.trimEnd('/') to info
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalArgumentException(text(R.string.data_err_invalid_address))
    }

    private fun normalizeCandidates(raw: String): List<String> {
        val input = raw.trim().trimEnd('/')
        if (input.startsWith("http://") || input.startsWith("https://")) return listOf(input)
        val hasPort = Regex(":\\d+$").containsMatchIn(input.substringBefore('/'))
        return buildList {
            if (hasPort) {
                add("http://$input"); add("https://$input")
            } else {
                add("https://$input"); add("http://$input:3000"); add("http://$input")
            }
        }
    }

    // ─── Adresses de flux et d'images ───

    fun coverUrl(path: String?, full: Boolean = false): String? {
        if (path.isNullOrBlank()) return null
        val base = server() ?: return null
        return base.newBuilder()
            .addPathSegments("api/covers")
            .addQueryParameter("path", path)
            .apply { if (!full) addQueryParameter("size", "thumb") }
            .build().toString()
    }

    fun streamUrl(trackId: String, quality: StreamQuality): String {
        val base = server() ?: return ""
        return base.newBuilder()
            .addPathSegments("api/stream/$trackId")
            .apply {
                store.current.profilId?.let { addQueryParameter("profil", it.toString()) }
                addQueryParameter("codecs", SUPPORTED_CODECS)
                if (quality.bitrate != null) {
                    addQueryParameter("format", "aac")
                    addQueryParameter("bitrate", quality.bitrate.toString())
                } else {
                    addQueryParameter("format", "auto")
                }
            }
            .build().toString()
    }

    companion object {
        const val PLACEHOLDER_HOST = "rustmusic.invalid"
        /** Routes de `/api/auth/` ouvertes sans session (voir `AuthController` du serveur). */
        private val PUBLIC_AUTH = listOf("login", "refresh", "logout", "2fa/verify", "pairing/claim", "password/forgot", "password/reset")
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
