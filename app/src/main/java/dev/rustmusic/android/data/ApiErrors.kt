package dev.rustmusic.android.data

import dev.rustmusic.android.R
import dev.rustmusic.android.text
import retrofit2.HttpException
import java.io.IOException

/** Un refus de l'API, avec le message du serveur. */
class ApiException(message: String) : Exception(message)

/** Message lisible pour une erreur réseau ou de l'API. */
fun Throwable.readable(): String = when (this) {
    is ApiException -> message ?: text(R.string.common_err_server)
    is HttpException -> when (code()) {
        401 -> text(R.string.common_err_session)
        403 -> text(R.string.common_err_denied)
        404 -> text(R.string.common_err_not_found)
        503 -> text(R.string.common_err_busy)
        else -> text(R.string.common_err_server_code, code())
    }
    is IOException -> text(R.string.common_err_unreachable)
    else -> message ?: text(R.string.common_err_unexpected)
}

/**
 * Pour les écritures dont on n'attend rien : le serveur répond souvent `data: null` quand tout va
 * bien. Une requête refusée lève le premier message du serveur, sinon [fallback].
 */
fun Envelope<*>.requireValid(fallback: String = text(R.string.common_err_refused)) {
    if (!valid) throw ApiException(errors.values.firstOrNull() ?: fallback)
}

/** Les données d'une réponse acceptée ; une réponse refusée ou vide lève une [ApiException]. */
fun <T> Envelope<T>.unwrap(): T {
    requireValid()
    return data ?: throw ApiException(text(R.string.common_err_empty))
}
