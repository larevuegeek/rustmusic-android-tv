package dev.rustmusic.android.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.rustmusic.android.ui.tv.PivotSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.rustmusic.android.BuildConfig
import dev.rustmusic.android.R
import dev.rustmusic.android.app
import dev.rustmusic.android.data.RefreshRequest
import dev.rustmusic.android.data.StreamQuality
import dev.rustmusic.android.data.catching
import dev.rustmusic.android.quantity
import dev.rustmusic.android.playback.Normalization
import dev.rustmusic.android.ui.LocalProfil
import dev.rustmusic.android.ui.components.Load
import dev.rustmusic.android.ui.components.rememberLoad
import dev.rustmusic.android.ui.theme.AccentPresets
import dev.rustmusic.android.ui.theme.NightInk
import dev.rustmusic.android.ui.theme.Rm
import dev.rustmusic.android.ui.theme.SoftWhite
import dev.rustmusic.android.ui.theme.parseColor
import dev.rustmusic.android.ui.theme.toHex
import dev.rustmusic.android.ui.tv.ContentStart
import dev.rustmusic.android.ui.tv.ContentTop
import dev.rustmusic.android.ui.tv.Dim
import dev.rustmusic.android.ui.tv.Faint
import dev.rustmusic.android.ui.tv.FocusFill
import dev.rustmusic.android.ui.tv.OnFocus
import dev.rustmusic.android.ui.tv.TvFocusable
import dev.rustmusic.android.ui.tv.mono
import dev.rustmusic.android.ui.tv.rememberFocusMemory
import dev.rustmusic.android.ui.tv.remembered
import dev.rustmusic.android.ui.tv.sora
import dev.rustmusic.android.ui.tv.titleStyle
import kotlinx.coroutines.launch

/** Une liste de choix ouverte par une ligne de réglage. */
private data class Choice(val title: String, val options: List<Pair<String, String?>>, val selected: Int, val onPick: (Int) -> Unit)

@Composable
fun SettingsScreen() {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val session by app.store.state.collectAsStateWithLifecycle()
    val profil = LocalProfil.current
    val memory = rememberFocusMemory()
    val me = rememberLoad("settings-me", library = false) { app.repository.me() }
    val libraries = rememberLoad("settings-libs", library = false) { app.repository.libraries() }
    var choice by remember { mutableStateOf<Choice?>(null) }
    var confirmLogout by remember { mutableStateOf(false) }
    var showPrivacy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { memory.restore("profil") }

    Box(Modifier.fillMaxSize().background(NightInk)) {
        Box(Modifier.offset((-160).dp, (-200).dp).size(520.dp).background(Brush.radialGradient(listOf(Rm.colors.accent.copy(alpha = 0.12f), Color.Transparent))))
        CompositionLocalProvider(LocalBringIntoViewSpec provides remember { PivotSpec(0.45f) }) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = ContentStart, end = 200.dp, top = ContentTop, bottom = 48.dp)) {
                item { Text(stringResource(R.string.settings_title), Modifier.padding(bottom = 18.dp), color = SoftWhite, style = titleStyle(30.sp)) }

                item { Group(stringResource(R.string.settings_group_listening)) }
                item {
                    val profils = (me.state as? Load.Ok)?.value?.profils.orEmpty()
                    val dialogTitle = stringResource(R.string.settings_profile_dialog)
                    SettingLine(stringResource(R.string.settings_profile), profil?.name ?: "…", Modifier.remembered(memory, "profil")) {
                        if (profils.size > 1) choice = Choice(
                            dialogTitle, profils.map { it.name to it.role.ifBlank { null } }, profils.indexOfFirst { it.id == session.profilId },
                        ) { i ->
                            val p = profils[i]
                            if (p.id != session.profilId) app.scope.launch {
                                // Attendre l'arrêt : la file vidée ne doit pas s'enregistrer sous le nouveau profil
                                app.player.stop().join()
                                app.repository.clearCaches()
                                app.store.update { it.copy(profilId = p.id, libraryId = null) }
                            }
                        }
                    }
                }
                item {
                    val libs = (libraries.state as? Load.Ok)?.value.orEmpty()
                    val active = libs.firstOrNull { it.id == session.libraryId } ?: libs.firstOrNull { it.isDefault } ?: libs.firstOrNull()
                    val title = stringResource(R.string.settings_library)
                    SettingLine(title, active?.name ?: "…", Modifier.remembered(memory, "library")) {
                        if (libs.size > 1) choice = Choice(title, libs.map { it.name to quantity(R.plurals.common_albums, it.totalAlbums) }, libs.indexOf(active)) { i ->
                            scope.launch { app.store.update { it.copy(libraryId = libs[i].id) } }
                        }
                    }
                }
                item {
                    val title = stringResource(R.string.settings_quality)
                    SettingLine(title, session.wifiQuality.label, Modifier.remembered(memory, "quality")) {
                        choice = Choice(title, StreamQuality.entries.map { it.label to it.detail }, session.wifiQuality.ordinal) { i ->
                            scope.launch { app.store.update { it.copy(wifiQuality = StreamQuality.entries[i], cellularQuality = StreamQuality.entries[i]) } }
                        }
                    }
                }
                item {
                    val title = stringResource(R.string.settings_normalization)
                    SettingLine(title, session.normalization.label, Modifier.remembered(memory, "norm")) {
                        choice = Choice(title, Normalization.entries.map { it.label to it.detail }, session.normalization.ordinal) { i ->
                            scope.launch { app.store.update { it.copy(normalization = Normalization.entries[i]) } }
                        }
                    }
                }

                item { Group(stringResource(R.string.settings_group_appearance)) }
                item {
                    val current = parseColor(session.accent) ?: AccentPresets.first().second
                    // En entrant dans la rangée, on arrive sur la couleur choisie, pas sur la plus proche
                    val chosen = remember { FocusRequester() }
                    Row(
                        Modifier.padding(top = 4.dp, bottom = 8.dp)
                            .focusProperties { onEnter = { runCatching { chosen.requestFocus() } } }
                            .focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AccentPresets.forEach { (nameRes, color) ->
                            val name = stringResource(nameRes)
                            TvFocusable(
                                { scope.launch { app.store.update { it.copy(accent = color.toHex()) } } },
                                Modifier.size(40.dp).remembered(memory, "accent:$nameRes").then(if (color == current) Modifier.focusRequester(chosen) else Modifier),
                                CircleShape, focusedScale = 1.2f, ring = true,
                            ) {
                                Box(Modifier.fillMaxSize().background(color), contentAlignment = Alignment.Center) {
                                    if (color == current) Icon(Icons.Rounded.Check, name, Modifier.size(20.dp), tint = Color.White)
                                }
                            }
                        }
                    }
                }

                item { Group(stringResource(R.string.settings_group_server)) }
                item {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(session.serverName ?: stringResource(R.string.settings_server_fallback), color = SoftWhite, style = sora(15.sp, FontWeight.SemiBold))
                        Text(session.serverUrl ?: "", color = Dim, style = mono(12.sp))
                        (me.state as? Load.Ok)?.value?.user?.let { u ->
                            Text(stringResource(R.string.settings_account, u.displayName ?: u.username), Modifier.padding(top = 4.dp), color = Dim, style = sora(12.5.sp))
                        }
                    }
                }
                item {
                    TvFocusable({ confirmLogout = true }, Modifier.padding(top = 8.dp).remembered(memory, "logout"), RoundedCornerShape(22.dp), focusedScale = 1.05f) { focused ->
                        Row(Modifier.background(if (focused) FocusFill else Color.White.copy(alpha = 0.07f)).padding(horizontal = 20.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.AutoMirrored.Rounded.Logout, null, Modifier.size(18.dp), tint = if (focused) OnFocus else Rm.colors.danger)
                            Text(stringResource(R.string.settings_logout), Modifier.padding(start = 10.dp), color = if (focused) OnFocus else Rm.colors.danger, style = sora(14.sp, FontWeight.Bold))
                        }
                    }
                }
                item { Group(stringResource(R.string.settings_group_about)) }
                item {
                    SettingLine(stringResource(R.string.settings_privacy_policy), "rustmusic.dev", Modifier.remembered(memory, "privacy")) { showPrivacy = true }
                }
                item {
                    Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME), Modifier.padding(top = 22.dp), color = Faint, style = mono(11.sp))
                }
            }
        }
    }

    choice?.let { c -> ChoiceDialog(c) { choice = null } }
    if (showPrivacy) PrivacyDialog { showPrivacy = false }
    if (confirmLogout) ConfirmDialog(
        stringResource(R.string.settings_logout_confirm_title), stringResource(R.string.settings_logout_confirm_text),
        stringResource(R.string.settings_logout_confirm), onDismiss = { confirmLogout = false },
    ) {
        confirmLogout = false
        val refresh = app.store.current.refreshToken
        app.scope.launch {
            app.player.stop().join()
            app.repository.clearCaches()
            app.store.signOut()
            if (refresh != null) catching { app.client.api.logout(RefreshRequest(refresh)) }
        }
    }
}

@Composable
private fun Group(text: String) = Text(
    text.uppercase(), Modifier.padding(top = 22.dp, bottom = 8.dp),
    color = Rm.colors.accentText, style = sora(11.sp, FontWeight.SemiBold, 0.16.em),
)

/** Une ligne de réglage : son nom, sa valeur, et OK pour la changer. */
@Composable
private fun SettingLine(title: String, value: String, modifier: Modifier, onClick: () -> Unit) {
    TvFocusable(onClick, modifier.fillMaxWidth().height(54.dp), RoundedCornerShape(14.dp), focusedScale = 1.02f) { focused ->
        Row(
            Modifier.fillMaxSize().background(if (focused) FocusFill else Color.White.copy(alpha = 0.05f)).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), color = if (focused) OnFocus else SoftWhite, style = sora(15.sp, FontWeight.SemiBold))
            Text(value, color = if (focused) OnFocus.copy(alpha = 0.7f) else Dim, style = sora(14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Rounded.ChevronRight, null, Modifier.padding(start = 6.dp).size(20.dp), tint = if (focused) OnFocus else Faint)
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun ChoiceDialog(c: Choice, onDismiss: () -> Unit) {
    val requesters = remember(c) { c.options.map { FocusRequester() } }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
            Column(Modifier.width(460.dp).background(Color(0xF2131715), RoundedCornerShape(24.dp)).padding(24.dp)) {
                Text(c.title, Modifier.padding(bottom = 14.dp), color = SoftWhite, style = titleStyle(22.sp))
                c.options.forEachIndexed { i, (label, detail) ->
                    TvFocusable({ onDismiss(); c.onPick(i) }, Modifier.fillMaxWidth().padding(bottom = 6.dp).focusRequester(requesters[i]), RoundedCornerShape(12.dp), focusedScale = 1.03f) { focused ->
                        Row(Modifier.fillMaxWidth().background(if (focused) FocusFill else Color.Transparent).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(label, color = if (focused) OnFocus else SoftWhite, style = sora(15.sp, FontWeight.SemiBold))
                                if (detail != null) Text(detail, color = if (focused) OnFocus.copy(alpha = 0.6f) else Dim, style = sora(12.sp), maxLines = 2)
                            }
                            if (i == c.selected) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = if (focused) OnFocus else Rm.colors.accent)
                        }
                    }
                }
            }
        }
        LaunchedEffect(Unit) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { requesters.getOrNull(c.selected.coerceAtLeast(0))?.requestFocus() }
        }
    }
}

/**
 * Politique de confidentialité : un résumé et l'adresse en clair, à ouvrir sur un téléphone ou
 * un ordinateur ; le bouton du navigateur n'apparaît que si la TV en a un.
 */
@Composable
private fun PrivacyDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val url = stringResource(R.string.settings_privacy_url)
    val intent = remember(url) {
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val hasBrowser = remember(intent) { intent.resolveActivity(context.packageManager) != null }
    val first = remember { FocusRequester() }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
            Column(Modifier.width(560.dp).background(Color(0xF2131715), RoundedCornerShape(24.dp)).padding(26.dp)) {
                Text(stringResource(R.string.settings_privacy_policy), color = SoftWhite, style = titleStyle(22.sp))
                Text(stringResource(R.string.settings_privacy_text), Modifier.padding(top = 10.dp), color = Dim, style = sora(14.sp, line = 21.sp))
                Text(
                    url.removePrefix("https://"), Modifier.padding(top = 14.dp),
                    color = Rm.colors.accentText, style = mono(17.sp),
                )
                Row(Modifier.padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (hasBrowser) dev.rustmusic.android.ui.tv.TvButton(
                        stringResource(R.string.settings_privacy_open),
                        { runCatching { context.startActivity(intent) }; onDismiss() },
                        Modifier.focusRequester(first), kind = dev.rustmusic.android.ui.tv.ButtonKind.Accent,
                    )
                    dev.rustmusic.android.ui.tv.TvButton(
                        stringResource(R.string.player_close), onDismiss,
                        if (hasBrowser) Modifier else Modifier.focusRequester(first),
                    )
                }
            }
        }
        LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { first.requestFocus() } }
    }
}

@Composable
private fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val cancel = remember { FocusRequester() }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
            Column(Modifier.width(460.dp).background(Color(0xF2131715), RoundedCornerShape(24.dp)).padding(26.dp)) {
                Text(title, color = SoftWhite, style = titleStyle(22.sp))
                Text(text, Modifier.padding(top = 10.dp), color = Dim, style = sora(14.sp, line = 21.sp))
                Row(Modifier.padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    dev.rustmusic.android.ui.tv.TvButton(stringResource(R.string.settings_cancel), onDismiss, Modifier.focusRequester(cancel))
                    dev.rustmusic.android.ui.tv.TvButton(confirm, onConfirm, kind = dev.rustmusic.android.ui.tv.ButtonKind.Accent)
                }
            }
        }
        LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { cancel.requestFocus() } }
    }
}
