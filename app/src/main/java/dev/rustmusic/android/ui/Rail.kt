package dev.rustmusic.android.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.annotation.StringRes
import dev.rustmusic.android.R
import dev.rustmusic.android.data.Track
import dev.rustmusic.android.ui.components.Artwork
import dev.rustmusic.android.ui.components.RustMusicIcon
import dev.rustmusic.android.ui.components.RustMusicWordmark
import dev.rustmusic.android.ui.theme.NightInk
import dev.rustmusic.android.ui.theme.Rm
import dev.rustmusic.android.ui.theme.SoftWhite
import dev.rustmusic.android.ui.theme.parseColor
import dev.rustmusic.android.ui.tv.FocusFill
import dev.rustmusic.android.ui.tv.Glass
import dev.rustmusic.android.ui.tv.OnFocus
import dev.rustmusic.android.ui.tv.TvFocusable
import dev.rustmusic.android.ui.tv.sora

private data class RailEntry(val section: Section, @StringRes val label: Int, val icon: ImageVector)

private val Entries = listOf(
    RailEntry(Section.Home, R.string.rail_listen, Icons.Rounded.Headphones),
    RailEntry(Section.Mixes, R.string.rail_mixes, Icons.Rounded.Album),
    RailEntry(Section.Library, R.string.rail_library, Icons.Rounded.LibraryMusic),
    RailEntry(Section.Search, R.string.rail_search, Icons.Rounded.Search),
)

/**
 * Le menu latéral : replié (icônes seules) tant qu'on est dans le contenu, déplié par-dessus
 * dès qu'on y entre (← depuis le bord gauche). On y arrive toujours sur la section ouverte ;
 * → ramène au contenu, là où on l'avait laissé ([content]).
 */
@Composable
fun Rail(
    active: Section,
    content: FocusRequester,
    onOpen: (Section) -> Unit,
    onExpanded: (Boolean) -> Unit,
    nowPlaying: Track?,
    onNowPlaying: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val t by animateFloatAsState(if (expanded) 1f else 0f, tween(220), label = "rail")
    val requesters = remember { Section.entries.associateWith { FocusRequester() } }
    val profil = LocalProfil.current

    Column(
        modifier
            .fillMaxHeight()
            .width(lerp(84.dp, 236.dp, t))
            .background(
                Brush.horizontalGradient(
                    0f to NightInk.copy(alpha = 0.97f * t),
                    0.7f to NightInk.copy(alpha = 0.92f * t),
                    1f to Color.Transparent,
                ),
            )
            .onFocusChanged { if (expanded != it.hasFocus) { expanded = it.hasFocus; onExpanded(it.hasFocus) } }
            .focusProperties {
                onEnter = { requesters.getValue(active).requestFocus() }
                // → ramène au contenu ; ↑ ↓ ← au bout du menu ne mènent nulle part (pas de saut au hasard dans la page)
                onExit = {
                    when (requestedFocusDirection) {
                        FocusDirection.Right -> content.requestFocus()
                        FocusDirection.Up, FocusDirection.Down, FocusDirection.Left -> cancelFocusChange()
                        else -> Unit
                    }
                }
            }
            .focusGroup()
            .padding(start = 20.dp, top = 30.dp, bottom = 26.dp),
    ) {
        Row(Modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            RustMusicIcon(44.dp, rim = false)
            if (t > 0.01f) RustMusicWordmark(Modifier.padding(start = 12.dp).graphicsLayer { alpha = t }, fontSize = 20.sp)
        }
        Spacer(Modifier.weight(1f))
        Entries.forEach { e ->
            RailItem(stringResource(e.label), e.icon, e.section == active, t, Modifier.focusRequester(requesters.getValue(e.section))) { onOpen(e.section) }
            Spacer(Modifier.height(10.dp))
        }
        // Le morceau en cours, pour rouvrir le lecteur depuis n'importe quelle page
        if (nowPlaying != null) {
            Spacer(Modifier.height(6.dp))
            NowPlayingItem(nowPlaying, t, onNowPlaying)
        }
        Spacer(Modifier.weight(1.4f))
        RailItem(stringResource(R.string.rail_settings), Icons.Rounded.Settings, active == Section.Settings, t, Modifier.focusRequester(requesters.getValue(Section.Settings))) { onOpen(Section.Settings) }
        Spacer(Modifier.height(12.dp))
        // Le profil d'écoute, en pastille
        Row(Modifier.height(44.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(parseColor(profil?.color) ?: Rm.colors.accent),
                contentAlignment = Alignment.Center,
            ) {
                Text(profil?.name?.firstOrNull()?.uppercase() ?: "·", color = Color.White, style = sora(15.sp, FontWeight.Bold))
            }
            if (t > 0.01f) Text(
                profil?.name ?: "", Modifier.padding(start = 12.dp).graphicsLayer { alpha = t },
                color = SoftWhite.copy(alpha = 0.8f), style = sora(13.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RailItem(label: String, icon: ImageVector, active: Boolean, t: Float, modifier: Modifier, onClick: () -> Unit) {
    TvFocusable(
        onClick,
        modifier.width(lerp(44.dp, 190.dp, t)).height(44.dp).graphicsLayer { transformOrigin = TransformOrigin(0f, 0.5f) },
        RoundedCornerShape(22.dp),
        focusedScale = 1.04f,
    ) { focused ->
        val bg = when {
            focused -> FocusFill
            active -> Glass
            else -> Color.Transparent
        }
        val fg = when {
            focused -> OnFocus
            active -> Rm.colors.accent
            else -> SoftWhite.copy(alpha = 0.6f)
        }
        Row(Modifier.fillMaxSize().background(bg).padding(start = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, label, Modifier.size(22.dp), tint = fg)
            if (t > 0.01f) Text(
                label, Modifier.padding(start = 14.dp).graphicsLayer { alpha = t },
                color = if (focused) OnFocus else if (active) SoftWhite else SoftWhite.copy(alpha = 0.75f),
                style = sora(15.sp, if (focused || active) FontWeight.Bold else FontWeight.Medium), maxLines = 1,
            )
        }
    }
}

@Composable
private fun NowPlayingItem(track: Track, t: Float, onClick: () -> Unit) {
    TvFocusable(
        onClick,
        Modifier.width(lerp(44.dp, 190.dp, t)).height(52.dp).graphicsLayer { transformOrigin = TransformOrigin(0f, 0.5f) },
        RoundedCornerShape(14.dp),
        focusedScale = 1.04f,
    ) { focused ->
        Row(
            Modifier.fillMaxSize().background(if (focused) FocusFill else Color.Transparent).padding(start = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(track.thumbnailPath, track.album ?: track.title, Modifier.size(36.dp), RoundedCornerShape(8.dp))
            if (t > 0.01f) Column(Modifier.padding(start = 12.dp, end = 8.dp).graphicsLayer { alpha = t }) {
                Text(stringResource(R.string.rail_now_playing), color = if (focused) OnFocus.copy(alpha = 0.6f) else Rm.colors.accentText, style = sora(9.sp, FontWeight.Bold), maxLines = 1)
                Text(track.title, color = if (focused) OnFocus else SoftWhite, style = sora(13.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
