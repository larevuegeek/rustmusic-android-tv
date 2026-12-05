package dev.rustmusic.android.data

import kotlin.coroutines.cancellation.CancellationException

/**
 * Comme `runCatching`, mais l'annulation d'une coroutine passe toujours : un écran quitté ou une
 * recherche remplacée ne doit jamais devenir une erreur affichée ni un retour en arrière.
 */
inline fun <T> catching(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }
