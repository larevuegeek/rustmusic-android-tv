package dev.rustmusic.android

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import dev.rustmusic.android.ui.components.formatCount

/**
 * Les textes de l'app, dans la langue du téléviseur (français par défaut, comme le serveur).
 * Dans un écran, préférer `stringResource` / `pluralStringResource` ; ces fonctions servent là où
 * il n'y a pas de composition : messages d'erreur, notification, catalogue des mix, ViewModel.
 */
object Texts {
    internal lateinit var context: Context
}

/** Un texte traduit, avec ses arguments (`%1$s`, `%1$d`…). */
fun text(@StringRes id: Int, vararg args: Any): String = Texts.context.getString(id, *args)

/** « 10 638 titres » : le nombre groupé selon la langue, puis le mot accordé ([id] : un pluriel à `%1$s`). */
fun quantity(@PluralsRes id: Int, n: Long): String =
    Texts.context.resources.getQuantityString(id, n.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), formatCount(n))
