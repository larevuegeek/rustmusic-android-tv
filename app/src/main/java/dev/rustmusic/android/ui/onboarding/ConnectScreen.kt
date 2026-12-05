package dev.rustmusic.android.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.rustmusic.android.R
import dev.rustmusic.android.app
import dev.rustmusic.android.data.DiscoveredServer
import dev.rustmusic.android.data.Profil
import dev.rustmusic.android.data.discoverServers
import dev.rustmusic.android.ui.components.RustMusicIcon
import dev.rustmusic.android.ui.components.RustMusicWordmark
import dev.rustmusic.android.ui.theme.NightInk
import dev.rustmusic.android.ui.theme.Rm
import dev.rustmusic.android.ui.theme.SoftWhite
import dev.rustmusic.android.ui.theme.parseColor
import dev.rustmusic.android.ui.tv.ButtonKind
import dev.rustmusic.android.ui.tv.Dim
import dev.rustmusic.android.ui.tv.Eyebrow
import dev.rustmusic.android.ui.tv.FocusFill
import dev.rustmusic.android.ui.tv.OnFocus
import dev.rustmusic.android.ui.tv.TvButton
import dev.rustmusic.android.ui.tv.TvFocusable
import dev.rustmusic.android.ui.tv.mono
import dev.rustmusic.android.ui.tv.sora
import dev.rustmusic.android.ui.tv.titleStyle
import kotlinx.coroutines.delay

/** Les 32 caractères d'un code d'appairage (ni 0/O ni 1/I, pour ne pas les confondre). */
private const val CodeAlphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
private const val CodeLength = 10

/** La connexion de la TV : serveur trouvé sur le réseau, code d'appairage, puis profil. */
@Composable
fun ConnectScreen() {
    val vm: OnboardingViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    BackHandler(enabled = state.step !is Step.Pair) { vm.back() }

    Box(Modifier.fillMaxSize().background(NightInk)) {
        Glow(Color(0xFF22C55E).copy(alpha = 0.16f), (-140).dp, (-160).dp)
        Glow(Color(0xFF14B8A6).copy(alpha = 0.10f), 320.dp, 260.dp, 520.dp)
        Glow(Color(0xFF8B5CF6).copy(alpha = 0.10f), 580.dp, (-120).dp)
        AnimatedContent(state.step, transitionSpec = { fadeIn() togetherWith fadeOut() }, contentKey = { it::class }, label = "step") { step ->
            when (step) {
                is Step.Pair -> PairStep(step, state, vm)
                is Step.Server -> ServerStep(state, vm)
                is Step.Login -> LoginStep(step, state, vm)
                is Step.TwoFactor -> TwoFactorStep(step, state, vm)
                is Step.Profiles -> ProfilesStep(step.profils, vm)
            }
        }
    }
}

@Composable
private fun Glow(color: Color, x: androidx.compose.ui.unit.Dp, y: androidx.compose.ui.unit.Dp, size: androidx.compose.ui.unit.Dp = 560.dp) =
    Box(Modifier.offset(x, y).size(size).background(Brush.radialGradient(listOf(color, Color.Transparent)), CircleShape))

/** La colonne de gauche : logo, titre, explication, et ce qu'on veut dessous. */
@Composable
private fun Intro(eyebrow: String, title: String, text: String, below: @Composable () -> Unit = {}) {
    Column(Modifier.padding(start = 72.dp, top = 70.dp).width(360.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RustMusicIcon(48.dp, rim = false)
            RustMusicWordmark(Modifier.padding(start = 12.dp), fontSize = 24.sp)
        }
        Spacer(Modifier.height(34.dp))
        Eyebrow(eyebrow)
        Spacer(Modifier.height(8.dp))
        Text(title, color = SoftWhite, style = titleStyle(34.sp))
        Text(text, Modifier.padding(top = 14.dp), color = SoftWhite.copy(alpha = 0.72f), style = sora(14.sp, line = 21.sp))
        Spacer(Modifier.height(26.dp))
        below()
    }
}

@Composable
private fun ErrorLine(message: String?) {
    if (message != null) Text(message, Modifier.padding(top = 12.dp), color = Rm.colors.danger, style = sora(13.sp, FontWeight.SemiBold))
}

// ─── Code d'appairage ───

@Composable
private fun PairStep(step: Step.Pair, state: OnboardingState, vm: OnboardingViewModel) {
    val context = LocalContext.current
    val store = context.app.store
    val found by remember { discoverServers(context) }.collectAsStateWithLifecycle(emptyList())
    var waited by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(6000); waited = true }
    // Le serveur : celui choisi, sinon celui de la dernière connexion, sinon le premier trouvé
    val server: DiscoveredServer? = step.url?.let { DiscoveredServer(step.name ?: it, it) }
        ?: store.current.serverUrl?.let { DiscoveredServer(store.current.serverName ?: it, it) }
        ?: found.firstOrNull()
    var code by rememberSaveable { mutableStateOf("") }
    val firstKey = remember { FocusRequester() }
    LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { firstKey.requestFocus() } }
    // Code refusé : on le vide pour une nouvelle saisie
    LaunchedEffect(state.errorId) { if (state.errorId > 0) code = "" }

    // Sans serveur connu, le ViewModel le dit (« Choisissez d'abord un serveur ») au lieu de ne rien faire
    fun submit() { if (code.length == CodeLength && !state.busy) vm.pair(server?.url, code) }

    Row(Modifier.fillMaxSize()) {
        Intro(
            stringResource(R.string.connect_eyebrow), stringResource(R.string.connect_pair_title),
            stringResource(R.string.connect_pair_text),
        ) {
            ServerChip(server, searching = server == null && !waited) { vm.go(Step.Server) }
            TvFocusable(
                { server?.let { vm.go(Step.Login(it.url, it.name)) } ?: vm.go(Step.Server) },
                Modifier.padding(top = 14.dp), RoundedCornerShape(16.dp), focusedScale = 1.04f,
            ) { focused ->
                Text(
                    stringResource(R.string.connect_with_password), Modifier.background(if (focused) FocusFill else Color.Transparent).padding(horizontal = 12.dp, vertical = 7.dp),
                    color = if (focused) OnFocus else Dim, style = sora(13.sp, FontWeight.SemiBold),
                )
            }
            // Sans serveur : une bibliothèque de démonstration, intégrée à l'app
            TvFocusable({ vm.startDemo() }, Modifier.padding(top = 4.dp), RoundedCornerShape(16.dp), focusedScale = 1.04f) { focused ->
                Row(
                    Modifier.background(if (focused) FocusFill else Color.Transparent).padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.PlayCircle, null, Modifier.size(16.dp), tint = if (focused) OnFocus else Rm.colors.accentText)
                    Text(
                        stringResource(R.string.connect_demo), Modifier.padding(start = 7.dp),
                        color = if (focused) OnFocus else Dim, style = sora(13.sp, FontWeight.SemiBold),
                    )
                }
            }
        }
        Column(
            Modifier.padding(start = 46.dp, top = 70.dp).width(410.dp)
                .background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(28.dp))
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(28.dp))
                .padding(horizontal = 24.dp, vertical = 26.dp),
        ) {
            // Les dix cases, en deux groupes de cinq
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                (0 until CodeLength).forEach { i ->
                    if (i == 5) Spacer(Modifier.width(12.dp))
                    val ch = code.getOrNull(i)
                    val caret = i == code.length
                    Box(
                        Modifier.padding(horizontal = 2.5.dp).size(29.dp, 42.dp)
                            .background(
                                when { caret -> Rm.colors.accent.copy(alpha = 0.1f); ch != null -> Color.White.copy(alpha = 0.1f); else -> Color.White.copy(alpha = 0.04f) },
                                RoundedCornerShape(10.dp),
                            )
                            .border(if (caret) 1.5.dp else 1.dp, if (caret) Rm.colors.accent else Color.White.copy(alpha = if (ch == null) 0.1f else 0f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center,
                    ) { if (ch != null) Text(ch.toString(), color = SoftWhite, style = mono(20.sp, FontWeight.Bold)) }
                }
            }
            Spacer(Modifier.height(22.dp))
            CodeAlphabet.chunked(8).forEachIndexed { r, row ->
                Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEachIndexed { c, ch ->
                        CodeKey(ch.toString(), Modifier.weight(1f).then(if (r == 0 && c == 0) Modifier.focusRequester(firstKey) else Modifier)) {
                            if (code.length < CodeLength) code += ch
                            if (code.length == CodeLength) submit()
                        }
                    }
                }
            }
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvButton(stringResource(R.string.connect_erase), { code = code.dropLast(1) }, Modifier.weight(1f), Icons.AutoMirrored.Rounded.Backspace, height = 40.dp)
                // Le bouton reste là pendant la connexion : le focus ne se perd pas, et revient après une erreur
                TvButton(
                    stringResource(if (state.busy) R.string.connect_connecting else R.string.connect_connect), ::submit, Modifier.weight(1f), kind = if (code.length == CodeLength) ButtonKind.Accent else ButtonKind.Glass,
                    height = 40.dp, enabled = code.length == CodeLength,
                )
            }
            ErrorLine(state.error)
        }
    }
}

@Composable
private fun ServerChip(server: DiscoveredServer?, searching: Boolean, onChange: () -> Unit) {
    TvFocusable(onChange, Modifier.fillMaxWidth(), RoundedCornerShape(14.dp), focusedScale = 1.03f) { focused ->
        Row(
            Modifier.fillMaxWidth().background(if (focused) FocusFill else Color.White.copy(alpha = 0.06f)).padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).background(if (server != null) Rm.colors.accent else Color(0xFFF59E0B), CircleShape))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    when { server != null -> server.name.takeIf { it != server.url } ?: stringResource(R.string.connect_server_found); searching -> stringResource(R.string.connect_searching_server); else -> stringResource(R.string.connect_no_server) },
                    color = if (focused) OnFocus else SoftWhite, style = sora(12.5.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    server?.url?.removePrefix("http://")?.removePrefix("https://") ?: stringResource(R.string.connect_enter_address),
                    color = if (focused) OnFocus.copy(alpha = 0.6f) else Dim, style = mono(11.sp), maxLines = 1,
                )
            }
            Text(stringResource(R.string.connect_change), color = if (focused) OnFocus else Rm.colors.accentText, style = sora(12.sp, FontWeight.SemiBold))
        }
    }
}

@Composable
private fun CodeKey(ch: String, modifier: Modifier, onClick: () -> Unit) {
    TvFocusable(onClick, modifier.height(36.dp), RoundedCornerShape(10.dp), focusedScale = 1.12f) { focused ->
        Box(Modifier.fillMaxSize().background(if (focused) FocusFill else Color.White.copy(alpha = 0.07f)), contentAlignment = Alignment.Center) {
            Text(ch, color = if (focused) OnFocus else SoftWhite, style = mono(15.sp, FontWeight.Bold))
        }
    }
}

// ─── Choix du serveur ───

@Composable
private fun ServerStep(state: OnboardingState, vm: OnboardingViewModel) {
    val context = LocalContext.current
    val found by remember { discoverServers(context) }.collectAsStateWithLifecycle(emptyList())
    var address by rememberSaveable { mutableStateOf(context.app.store.current.serverUrl.orEmpty()) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { first.requestFocus() } }
    Row(Modifier.fillMaxSize()) {
        Intro(stringResource(R.string.connect_server_eyebrow), stringResource(R.string.connect_server_title), stringResource(R.string.connect_server_text))
        Column(Modifier.padding(start = 46.dp, top = 70.dp).width(410.dp)) {
            Text(stringResource(R.string.connect_on_network), Modifier.padding(bottom = 10.dp), color = SoftWhite, style = sora(15.sp, FontWeight.Bold))
            if (found.isEmpty()) Text(stringResource(R.string.connect_searching), Modifier.padding(bottom = 14.dp), color = Dim, style = sora(13.sp))
            found.forEachIndexed { i, s ->
                ChoiceRow(s.name, s.url, Icons.Rounded.Dns, if (i == 0) Modifier.focusRequester(first) else Modifier) { vm.connect(s.url) }
            }
            Text(stringResource(R.string.connect_by_address), Modifier.padding(top = 18.dp, bottom = 10.dp), color = SoftWhite, style = sora(15.sp, FontWeight.Bold))
            TvField(address, { address = it }, "http://192.168.1.20:3000", if (found.isEmpty()) Modifier.focusRequester(first) else Modifier, KeyboardType.Uri) {
                if (address.isNotBlank()) vm.connect(address)
            }
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvButton(stringResource(R.string.connect_back), { vm.back() })
                TvButton(stringResource(if (state.busy) R.string.connect_connecting else R.string.connect_continue), { if (address.isNotBlank()) vm.connect(address) }, kind = ButtonKind.Accent, enabled = address.isNotBlank())
            }
            ErrorLine(state.error)
        }
    }
}

@Composable
private fun ChoiceRow(title: String, detail: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    TvFocusable(onClick, modifier.fillMaxWidth().padding(bottom = 8.dp), RoundedCornerShape(14.dp), focusedScale = 1.03f) { focused ->
        Row(Modifier.fillMaxWidth().background(if (focused) FocusFill else Color.White.copy(alpha = 0.06f)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(22.dp), tint = if (focused) OnFocus else Rm.colors.accent)
            Column(Modifier.padding(start = 12.dp)) {
                Text(title, color = if (focused) OnFocus else SoftWhite, style = sora(14.sp, FontWeight.SemiBold), maxLines = 1)
                Text(detail, color = if (focused) OnFocus.copy(alpha = 0.6f) else Dim, style = mono(11.sp), maxLines = 1)
            }
        }
    }
}

/** Un champ de saisie : OK ouvre le clavier du téléviseur. */
@Composable
private fun TvField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    type: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
    onDone: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    BasicTextField(
        value, onChange,
        modifier.fillMaxWidth().height(50.dp)
            .background(if (focused) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.06f), RoundedCornerShape(14.dp))
            .border(if (focused) 2.dp else 1.dp, if (focused) FocusFill else Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp)),
        textStyle = sora(15.sp, FontWeight.SemiBold).copy(color = SoftWhite),
        singleLine = true,
        cursorBrush = SolidColor(Rm.colors.accent),
        interactionSource = interaction,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else type, imeAction = ImeAction.Done, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        decorationBox = { inner ->
            Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(placeholder, color = SoftWhite.copy(alpha = 0.35f), style = sora(15.sp))
                inner()
            }
        },
    )
}

// ─── Mot de passe et double authentification ───

@Composable
private fun LoginStep(step: Step.Login, state: OnboardingState, vm: OnboardingViewModel) {
    var login by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { first.requestFocus() } }
    Row(Modifier.fillMaxSize()) {
        Intro(
            stringResource(R.string.connect_eyebrow), stringResource(R.string.connect_login_title),
            step.name?.let { stringResource(R.string.connect_login_text, it) } ?: stringResource(R.string.connect_login_text_default),
        )
        Column(Modifier.padding(start = 46.dp, top = 70.dp).width(410.dp)) {
            Text(stringResource(R.string.connect_username), Modifier.padding(bottom = 8.dp), color = Dim, style = sora(13.sp, FontWeight.SemiBold))
            TvField(login, { login = it }, stringResource(R.string.connect_username_hint), Modifier.focusRequester(first)) { focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }
            Text(stringResource(R.string.connect_password), Modifier.padding(top = 16.dp, bottom = 8.dp), color = Dim, style = sora(13.sp, FontWeight.SemiBold))
            TvField(password, { password = it }, "••••••••", password = true) { if (login.isNotBlank() && password.isNotEmpty()) vm.login(step.url, login, password) }
            Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                TvButton(stringResource(R.string.connect_back), { vm.back() })
                TvButton(stringResource(if (state.busy) R.string.connect_connecting else R.string.connect_sign_in), { vm.login(step.url, login, password) }, kind = ButtonKind.Accent, enabled = login.isNotBlank() && password.isNotEmpty())
            }
            ErrorLine(state.error)
        }
    }
}

@Composable
private fun TwoFactorStep(step: Step.TwoFactor, state: OnboardingState, vm: OnboardingViewModel) {
    var code by rememberSaveable { mutableStateOf("") }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { first.requestFocus() } }
    Row(Modifier.fillMaxSize()) {
        Intro(stringResource(R.string.connect_verify_eyebrow), stringResource(R.string.connect_verify_title), stringResource(R.string.connect_verify_text))
        Column(Modifier.padding(start = 46.dp, top = 70.dp).width(410.dp)) {
            TvField(code, { code = it.filter(Char::isDigit).take(8) }, "123 456", Modifier.focusRequester(first), KeyboardType.NumberPassword) { if (code.length >= 6) vm.verify(step.challenge, code) }
            Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                TvButton(stringResource(R.string.connect_back), { vm.back() })
                TvButton(stringResource(if (state.busy) R.string.connect_verifying else R.string.connect_verify), { vm.verify(step.challenge, code) }, kind = ButtonKind.Accent, enabled = code.length >= 6)
            }
            ErrorLine(state.error)
        }
    }
}

// ─── Profil ───

@Composable
private fun ProfilesStep(profils: List<Profil>, vm: OnboardingViewModel) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { first.requestFocus() } }
    Column(Modifier.fillMaxSize().padding(top = 90.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        RustMusicIcon(48.dp, rim = false)
        Text(stringResource(R.string.connect_profiles_title), Modifier.padding(top = 20.dp), color = SoftWhite, style = titleStyle(38.sp))
        Text(stringResource(R.string.connect_profiles_text), Modifier.padding(top = 8.dp), color = Dim, style = sora(14.sp))
        Row(Modifier.padding(top = 40.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            profils.forEachIndexed { i, p ->
                val color = parseColor(p.color) ?: Rm.colors.accent
                TvFocusable({ vm.choose(p) }, if (i == 0) Modifier.focusRequester(first) else Modifier, RoundedCornerShape(20.dp), focusedScale = 1.1f) { focused ->
                    Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.size(104.dp).background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.55f))), CircleShape)
                                .then(if (focused) Modifier.border(3.dp, FocusFill, CircleShape) else Modifier),
                            contentAlignment = Alignment.Center,
                        ) { Text(p.name.take(1).uppercase(), color = Color.White, style = titleStyle(40.sp)) }
                        Text(p.name, Modifier.padding(top = 12.dp), color = if (focused) SoftWhite else SoftWhite.copy(alpha = 0.7f), style = sora(15.sp, if (focused) FontWeight.Bold else FontWeight.Medium))
                    }
                }
            }
        }
    }
}
