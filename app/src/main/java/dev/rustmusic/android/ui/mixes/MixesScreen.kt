package dev.rustmusic.android.ui.mixes

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.annotation.StringRes
import dev.rustmusic.android.R
import dev.rustmusic.android.app
import dev.rustmusic.android.data.Mix
import dev.rustmusic.android.data.catching
import dev.rustmusic.android.data.dailyGenreMixes
import dev.rustmusic.android.data.decadeMixes
import dev.rustmusic.android.data.featuredMixes
import dev.rustmusic.android.data.genreMixes
import dev.rustmusic.android.quantity
import dev.rustmusic.android.text
import dev.rustmusic.android.ui.LocalNav
import dev.rustmusic.android.ui.components.Load
import dev.rustmusic.android.ui.components.hueOf
import dev.rustmusic.android.ui.components.rememberLoad
import dev.rustmusic.android.ui.route
import dev.rustmusic.android.ui.theme.NightInk
import dev.rustmusic.android.ui.theme.SoftWhite
import dev.rustmusic.android.ui.tv.ContentStart
import dev.rustmusic.android.ui.tv.ContentTop
import dev.rustmusic.android.ui.tv.Dim
import dev.rustmusic.android.ui.tv.MixCard
import dev.rustmusic.android.ui.tv.PivotSpec
import dev.rustmusic.android.ui.tv.SectionTitle
import dev.rustmusic.android.ui.tv.StatusScreen
import dev.rustmusic.android.ui.tv.TvRow
import dev.rustmusic.android.ui.tv.bottomSpace
import dev.rustmusic.android.ui.tv.rememberFocusMemory
import dev.rustmusic.android.ui.tv.remembered
import dev.rustmusic.android.ui.tv.sora
import dev.rustmusic.android.ui.tv.titleStyle
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

private data class MixesPage(val forYou: List<Mix>, val yours: List<Mix>, val genres: List<Mix>, val decades: List<Mix>)

/** L'onglet Mix : pour vous (renouvelés chaque jour), les vôtres, par genre, par décennie. */
@Composable
fun MixesScreen() {
    val app = LocalContext.current.app
    val nav = LocalNav.current
    val memory = rememberFocusMemory()
    val version by app.repository.playlistsVersion.collectAsStateWithLifecycle()
    val loaded = rememberLoad("mixes", version) {
        coroutineScope {
            val albums = async { catching { app.repository.albums() }.getOrDefault(emptyList()) }
            val genres = async { app.repository.mixGenres() }
            val featured = async { app.repository.featuredMixes() }
            val yours = async { catching { app.repository.customMixes() }.getOrDefault(emptyList()) }
            val byGenre = genreMixes(genres.await(), albums.await())
            MixesPage(
                forYou = featured.await() + dailyGenreMixes(byGenre),
                yours = yours.await().map { p ->
                    Mix("perso", p.name, quantity(R.plurals.mixes_yours_subtitle, p.trackCount), text(R.string.mixes_yours_tag), hue = hueOf(p.name), playlist = p.id)
                },
                genres = byGenre,
                decades = decadeMixes(albums.await()),
            )
        }
    }
    val data = (loaded.state as? Load.Ok)?.value
    LaunchedEffect(data != null) { if (data != null) memory.restore(data.forYou.firstOrNull()?.let { "for-you:${it.kind}:${it.genre}:${it.decade}:${it.playlist}" }) }

    Box(Modifier.fillMaxSize().background(NightInk)) {
        Box(Modifier.offset((-160).dp, (-200).dp).size(560.dp).background(Brush.radialGradient(listOf(Color(0xFFA855F7).copy(alpha = 0.12f), Color.Transparent))))
        when (val s = loaded.state) {
            is Load.Loading -> StatusScreen(loading = true)
            is Load.Failed -> StatusScreen(message = s.message, onRetry = loaded.reload)
            is Load.Ok -> CompositionLocalProvider(LocalBringIntoViewSpec provides remember { PivotSpec(0.3f) }) {
                LazyColumn(Modifier.fillMaxSize()) {
                    item(key = "title") {
                        Column(Modifier.padding(start = ContentStart, top = ContentTop, bottom = 18.dp)) {
                            Text(stringResource(R.string.mixes_title), color = SoftWhite, style = titleStyle(30.sp))
                            Text(stringResource(R.string.mixes_subtitle), Modifier.padding(top = 4.dp), color = Dim, style = sora(13.sp))
                        }
                    }
                    fun row(key: String, @StringRes title: Int, mixes: List<Mix>) {
                        if (mixes.isEmpty()) return
                        item(key = "$key-h") { SectionTitle(stringResource(title), Modifier.padding(top = 6.dp)) }
                        item(key = key) {
                            TvRow {
                                items(mixes, key = { "${it.kind}:${it.genre}:${it.decade}:${it.playlist}" }) { m ->
                                    MixCard(
                                        m, onClick = { nav.open(m.route()) },
                                        modifier = Modifier.remembered(memory, "$key:${m.kind}:${m.genre}:${m.decade}:${m.playlist}"),
                                        onLongClick = { nav.playMix(m) },
                                    )
                                }
                            }
                        }
                    }
                    row("for-you", R.string.mixes_for_you, s.value.forYou)
                    row("yours", R.string.mixes_yours, s.value.yours)
                    row("genres", R.string.mixes_by_genre, s.value.genres)
                    row("decades", R.string.mixes_by_decade, s.value.decades)
                    bottomSpace()
                }
            }
        }
    }
}
