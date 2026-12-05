package dev.rustmusic.android.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.random.Random

// Le catalogue des mix, partagé par l'app (accueil, onglet Mix) et Android Auto.

data class Mix(
    val kind: String,
    val title: String,
    val subtitle: String,
    val tag: String,
    val genre: String? = null,
    val decade: Int? = null,
    val hue: Float,
    /** Pochettes à montrer sur la carte (4 pour une mosaïque). */
    val covers: List<String> = emptyList(),
    /** Un de vos mix (« perso ») : sa playlist auto. */
    val playlist: Long? = null,
)

/** Clé d'un mix : sa recette (type, genre, décennie). */
val Mix.key: String get() = "$kind:${genre.orEmpty()}:${decade ?: ""}:${playlist ?: ""}"

private fun today(): Int = (System.currentTimeMillis() / 86_400_000L).toInt()

/**
 * Les trois mix fixes : redécouvrir, Hi-Res, au hasard. L'onglet Mix étiquette le Hi-Res
 * « QUALITÉ STUDIO » ; l'accueil et Android Auto, « 24 BIT + ».
 */
val FixedMixes: List<Mix> = listOf(
    Mix("oublies", "Redécouvrir", "Des titres que vous n'avez pas écoutés depuis longtemps", "OUBLIÉS", hue = 195f),
    Mix("hires", "Hi-Res", "Qualité studio, 24 bits et plus", "24 BIT +", hue = 40f),
    Mix("hasard", "Au hasard", "Toute votre bibliothèque, mélangée", "ALÉATOIRE", hue = 280f),
)

/** Les trois mix fixes, avec les pochettes de leur tirage (gardé en cache pour la lecture). */
suspend fun Repository.featuredMixes(): List<Mix> = coroutineScope {
    FixedMixes.map { m ->
        async {
            val tracks = catching { mix(m.kind) }.getOrDefault(emptyList())
            m.copy(covers = tracks.distinctBy { it.albumId ?: it.album }.mapNotNull { it.thumbnailPath }.take(4))
        }
    }.awaitAll()
}

/** Pochettes des albums d'un genre, tirées au sort chaque jour. */
fun genreCovers(albums: List<Album>, genre: String, count: Int = 4): List<String> =
    albums.filter { !it.participation && it.genre.equals(genre, ignoreCase = true) }
        .mapNotNull { it.cover }.distinct().shuffled(Random(today() + genre.hashCode())).take(count)

/**
 * Teinte stable d'un genre : la même formule que `ui.components.hueOf` (pochettes de repli), sans
 * que les données dépendent de l'interface.
 */
private fun hueOf(text: String): Float = Math.floorMod(text.lowercase().hashCode(), 360).toFloat()

/** Un mix par genre assez fourni, pochettes comprises. */
fun genreMixes(genres: List<GenreMix>, albums: List<Album>): List<Mix> =
    genres.filter { it.tracks >= 10 }.map { g ->
        Mix("genre", g.name, "${g.tracks} titres · ${g.artists} artistes", "GENRE", genre = g.name, hue = hueOf(g.name), covers = genreCovers(albums, g.name))
    }

/** Les deux mix de genre du jour (ils tournent chaque jour). */
fun dailyGenreMixes(all: List<Mix>): List<Mix> {
    val usable = all.take(8)
    if (usable.isEmpty()) return emptyList()
    return (0 until minOf(2, usable.size)).map { usable[(today() + it) % usable.size].let { m -> m.copy(subtitle = "Mix du jour · ${m.subtitle.substringAfter(" · ")}") } }
}

/** Un mix par décennie qui compte au moins quelques albums. */
fun decadeMixes(albums: List<Album>): List<Mix> =
    albums.filter { !it.participation && (it.year ?: 0) in 1900..2100 }
        .groupBy { it.year!! / 10 * 10 }
        .filterValues { it.size >= 5 }
        .toSortedMap(compareByDescending { it })
        .map { (decade, list) ->
            // « Années 60 », mais « Années 1900 » (pas « Années 0 ») et « Années 2000 »
            val label = if (decade in 1910..1999) "Années ${decade % 100}" else "Années $decade"
            Mix(
                "decennie", label, "${list.size} albums de $decade à ${decade + 9}", "$decade", decade = decade,
                hue = (decade * 7 % 360).toFloat(),
                covers = list.mapNotNull { it.cover }.distinct().shuffled(Random(today() + decade)).take(4),
            )
        }
