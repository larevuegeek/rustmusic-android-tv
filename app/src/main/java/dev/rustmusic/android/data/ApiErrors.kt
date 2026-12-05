package dev.rustmusic.android.data

import retrofit2.HttpException
import java.io.IOException

/** Un refus de l'API, avec le message du serveur. */
class ApiException(message: String) : Exception(message)

/** Message lisible pour une erreur réseau ou de l'API. */
fun Throwable.readable(): String = when (this) {
    is ApiException -> message ?: "Erreur du serveur"
    is HttpException -> when (code()) {
        401 -> "Session expirée, reconnectez-vous"
        403 -> "Accès refusé"
        404 -> "Introuvable"
        503 -> "Serveur occupé, réessayez dans un instant"
        else -> "Erreur du serveur (${code()})"
    }
    is IOException -> "Serveur injoignable. Vérifiez votre connexion."
    else -> message ?: "Erreur inattendue"
}

/**
 * Pour les écritures dont on n'attend rien : le serveur répond souvent `data: null` quand tout va
 * bien. Une requête refusée lève le premier message du serveur, sinon [fallback].
 */
fun Envelope<*>.requireValid(fallback: String = "Requête refusée") {
    if (!valid) throw ApiException(errors.values.firstOrNull() ?: fallback)
}

/** Les données d'une réponse acceptée ; une réponse refusée ou vide lève une [ApiException]. */
fun <T> Envelope<T>.unwrap(): T {
    requireValid()
    return data ?: throw ApiException("Réponse vide")
}
