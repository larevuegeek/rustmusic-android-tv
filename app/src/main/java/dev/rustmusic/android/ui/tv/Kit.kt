package dev.rustmusic.android.ui.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusable
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.rustmusic.android.R
import dev.rustmusic.android.data.Mix
import dev.rustmusic.android.ui.components.Artwork
import dev.rustmusic.android.ui.components.Quality
import dev.rustmusic.android.ui.components.VinylDisc
import dev.rustmusic.android.ui.components.coverShadow
import dev.rustmusic.android.ui.theme.Gold
import dev.rustmusic.android.ui.theme.MonoFamily
import dev.rustmusic.android.ui.theme.NightInk
import dev.rustmusic.android.ui.theme.Rm
import dev.rustmusic.android.ui.theme.SoftWhite
import dev.rustmusic.android.ui.theme.TextFamily
import kotlin.math.abs

// ─── Mise en page : une TV 1080p fait 960 × 540 dp ───

/** Largeur du menu latéral replié. */
val RailWidth = 84.dp

/** Début du contenu : le menu, plus la marge de sécurité des téléviseurs qui rognent l'image. */
val ContentStart = 124.dp
val ContentEnd = 48.dp
val ContentTop = 34.dp

/** Texte secondaire et tertiaire posé sur fond sombre. */
val Dim = SoftWhite.copy(alpha = 0.68f)
val Faint = SoftWhite.copy(alpha = 0.5f)

// ─── Textes ───

fun sora(size: TextUnit, weight: FontWeight = FontWeight.Normal, spacing: TextUnit = TextUnit.Unspecified, line: TextUnit = TextUnit.Unspecified) =
    TextStyle(fontFamily = TextFamily, fontSize = size, fontWeight = weight, letterSpacing = spacing, lineHeight = line)

fun mono(size: TextUnit, weight: FontWeight = FontWeight.Medium) = TextStyle(fontFamily = MonoFamily, fontSize = size, fontWeight = weight)

/** Grand titre d'écran ou de page. */
fun titleStyle(size: TextUnit) = sora(size, FontWeight.ExtraBold, (-0.035).em, size * 1.06f)

/** Petite ligne en capitales au-dessus d'un titre (« REPRENDRE L'ÉCOUTE »). */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = Rm.colors.accentText) =
    Text(text.uppercase(), modifier, color = color, style = sora(11.sp, FontWeight.SemiBold, 0.16.em), maxLines = 1)

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(start = ContentStart, bottom = 12.dp), color = SoftWhite, style = sora(17.sp, FontWeight.Bold, (-0.01).em), maxLines = 1)

/** Étiquette plate (qualité, format). */
@Composable
fun Tag(text: String, fg: Color, bg: Color, modifier: Modifier = Modifier, size: TextUnit = 11.5.sp) =
    Text(text, modifier.background(bg, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp), color = fg, style = sora(size, FontWeight.Bold), maxLines = 1)

/** L'étiquette dorée du Hi-Res, ou verte du sans-perte. */
@Composable
fun QualityChip(q: Quality?, modifier: Modifier = Modifier, small: Boolean = false) {
    q ?: return
    val size = if (small) 9.5.sp else 11.5.sp
    when {
        q.hiRes -> Tag(q.label, Gold, Gold.copy(alpha = 0.12f), modifier, size)
        q.lossless -> Tag(q.label, Color(0xFF4ADE80), Color(0x1F22C55E), modifier, size)
        else -> Tag(q.label, Dim, Glass, modifier, size)
    }
}

// ─── Cartes ───

/**
 * Une pochette dans une rangée ou une grille : agrandie et cerclée de blanc quand elle est
 * sélectionnée, titre et sous-titre dessous. [round] : portrait d'artiste.
 */
@Composable
fun CoverCard(
    path: String?,
    seed: String,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 128.dp,
    round: Boolean = false,
    quality: Quality? = null,
    onLongClick: (() -> Unit)? = null,
    covers: List<String>? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, tween(160), label = "card")
    val shape = if (round) CircleShape else RoundedCornerShape(12.dp)
    Column(
        modifier
            .width(size)
            .combinedClickable(interactionSource = interaction, indication = null, onLongClick = onLongClick, onClick = onClick),
    ) {
        Box(
            Modifier
                .size(size)
                .graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f) }
                .coverShadow(shape, if (focused) 22.dp else 8.dp)
                .then(if (focused) Modifier.border(2.5.dp, FocusFill, shape) else Modifier),
        ) {
            if (!covers.isNullOrEmpty()) dev.rustmusic.android.ui.components.Mosaic(covers, seed, Modifier.fillMaxSize(), shape)
            else Artwork(path, seed, Modifier.fillMaxSize(), shape)
        }
        Spacer(Modifier.height(8.dp))
        // Sélectionnée, la légende descend un peu sous la pochette agrandie : un simple décalage au
        // dessin, la hauteur de la carte (et de toute la rangée) ne change pas
        val shift = Modifier.graphicsLayer { translationY = if (focused) 4.dp.toPx() else 0f }
        Text(
            title, color = if (focused) SoftWhite else SoftWhite.copy(alpha = 0.92f),
            style = sora(12.5.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = shift.then(if (round) Modifier.fillMaxWidth() else Modifier),
            textAlign = if (round) androidx.compose.ui.text.style.TextAlign.Center else null,
        )
        if (subtitle != null || quality != null) Row(shift.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            if (subtitle != null) Text(
                subtitle, Modifier.weight(1f, fill = false), color = SoftWhite.copy(alpha = 0.6f),
                style = sora(11.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (quality?.hiRes == true) QualityChip(quality, Modifier.padding(start = 6.dp), small = true)
        }
    }
}

/** Couleurs d'un mix, d'après sa teinte. */
fun mixBrush(hue: Float): Brush {
    val top = Color.hsv(hue, 0.62f, 0.52f)
    val bottom = Color.hsv((hue + 28f) % 360f, 0.7f, 0.22f)
    return Brush.linearGradient(listOf(top, bottom))
}

/** Une carte de mix : dégradé de sa teinte, étiquette, titre, et ses pochettes en éventail. */
@Composable
fun MixCard(mix: Mix, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp = 236.dp, onLongClick: (() -> Unit)? = null) {
    TvFocusable(onClick, modifier.width(width).height(width * 0.56f), RoundedCornerShape(16.dp), focusedScale = 1.06f, onLongClick = onLongClick, ring = true) { focused ->
        Box(Modifier.fillMaxSize().background(mixBrush(mix.hue))) {
            // Les pochettes du tirage, en éventail à droite
            mix.covers.take(3).asReversed().forEachIndexed { i, c ->
                val n = minOf(3, mix.covers.size)
                val k = n - 1 - i
                Artwork(
                    c, mix.title,
                    // En haut à droite, hors de la colonne de texte
                    Modifier.align(Alignment.TopEnd)
                        .offset(x = (-16 - k * 20).dp, y = 14.dp)
                        .rotate(7f - k * 6f)
                        .size(width * 0.25f)
                        .coverShadow(RoundedCornerShape(8.dp), 10.dp),
                    RoundedCornerShape(8.dp),
                )
            }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.45f))))
            Column(Modifier.align(Alignment.BottomStart).padding(16.dp).fillMaxWidth()) {
                Text(mix.tag, color = SoftWhite.copy(alpha = 0.78f), style = sora(9.5.sp, FontWeight.Bold, 0.14.em), maxLines = 1)
                Spacer(Modifier.height(3.dp))
                Text(mix.title, color = SoftWhite, style = sora(18.sp, FontWeight.ExtraBold, (-0.02).em), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(mix.subtitle, color = SoftWhite.copy(alpha = 0.75f), style = sora(10.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Pochette posée sur son vinyle, qui dépasse à droite (accueil, album, lecteur). [spin] : angle de
 * l'étiquette, en degrés (le disque tourne pendant la lecture).
 */
@Composable
fun SleeveWithVinyl(path: String?, seed: String, size: Dp, modifier: Modifier = Modifier, spin: () -> Float = { 0f }) {
    Box(modifier.size(width = size * 1.32f, height = size)) {
        val disc = size * 0.92f
        VinylDisc(
            disc,
            Modifier.offset(x = size * 0.30f, y = (size - disc) / 2).coverShadow(CircleShape, 14.dp),
            labelFraction = 0.3f, hole = 4.dp,
        ) { m -> Artwork(path, seed, m.graphicsLayer { rotationZ = spin() }, CircleShape) }
        Artwork(path, seed, Modifier.size(size).coverShadow(RoundedCornerShape(14.dp), 22.dp), RoundedCornerShape(14.dp), full = true)
    }
}

// ─── Rangées ───

/** Une rangée horizontale qui garde en mémoire l'élément sélectionné quand on la quitte. */
@Composable
fun TvRow(
    modifier: Modifier = Modifier,
    spacing: Dp = 18.dp,
    state: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val spec = remember(density) { with(density) { EdgeSpec(ContentStart.toPx(), ContentEnd.toPx()) } }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec) {
        LazyRow(
            modifier.fillMaxWidth().focusRestorer(),
            state = state,
            contentPadding = PaddingValues(start = ContentStart, end = ContentEnd, top = 12.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            content = content,
        )
    }
}

/** Défilement horizontal au plus court, sans jamais laisser l'élément sous le menu latéral ([lead]). */
@Stable
class EdgeSpec(private val lead: Float, private val trail: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val end = offset + size
        return when {
            offset >= lead && end <= containerSize - trail -> 0f
            offset < lead -> offset - lead
            else -> end - (containerSize - trail)
        }
    }
}

/**
 * Défilement vertical « à pivot » : l'élément sélectionné se cale à [fraction] de la hauteur,
 * plutôt que de coller au bord comme au doigt. Les rangées de pochettes restent ainsi lisibles.
 */
@Stable
class PivotSpec(private val fraction: Float = 0.3f) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val target = containerSize * fraction
        // Élément tout en haut (en-tête) : on ne remonte pas au-delà du début
        val delta = offset - target
        return if (abs(delta) < 1f) 0f else delta
    }
}

// ─── Mémoire du focus ───

/**
 * Retient l'élément sélectionné d'un écran (par sa clé), pour le resélectionner au retour sur
 * l'écran (« retour » depuis un album, par exemple).
 */
@Stable
class FocusMemory(initial: String?) {
    var last: String? by mutableStateOf(initial)
    private val requesters = HashMap<String, FocusRequester>()
    fun requester(key: String): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    /** Resélectionne le dernier élément, ou [fallback] ; vrai si l'un des deux a pris le focus. */
    suspend fun restore(fallback: String?): Boolean {
        // Laisser le temps à la première mise en page
        withFrameNanos { }
        withFrameNanos { }
        for (key in listOfNotNull(last, fallback)) {
            val r = requesters[key] ?: continue
            if (runCatching { r.requestFocus() }.getOrDefault(false)) return true
        }
        return false
    }

    companion object {
        val Saver = Saver<FocusMemory, String>({ it.last ?: "" }, { FocusMemory(it.ifEmpty { null }) })
    }
}

@Composable
fun rememberFocusMemory(): FocusMemory = rememberSaveable(saver = FocusMemory.Saver) { FocusMemory(null) }

/** Inscrit l'élément dans la mémoire sous [key]. */
fun Modifier.remembered(memory: FocusMemory, key: String): Modifier =
    focusRequester(memory.requester(key)).onFocusChanged { if (it.isFocused) memory.last = key }

// ─── Fond ───

/** Le fond des pages : un halo vert discret en haut à gauche, comme l'app mobile. */
@Composable
fun AmbientBackground(modifier: Modifier = Modifier) {
    val accent = Rm.colors.accent
    Box(
        modifier.fillMaxSize().background(NightInk).background(
            Brush.radialGradient(listOf(accent.copy(alpha = 0.13f), Color.Transparent), center = androidx.compose.ui.geometry.Offset(60f, 40f), radius = 900f),
        ),
    )
}

/** Fin de liste : un peu d'air sous la dernière rangée. */
fun LazyListScope.bottomSpace(height: Dp = 48.dp) = item(key = "bottom-space") { Spacer(Modifier.height(height)) }

/** Durée courte « 3:48 » en police à chasse fixe. */
@Composable
fun Duration(text: String, modifier: Modifier = Modifier, color: Color = Faint) = Text(text, modifier, color = color, style = mono(12.sp))

/** Chargement, erreur (avec « Réessayer », sélectionné d'office) ou page vide, centrés. */
@Composable
fun StatusScreen(
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    message: String? = null,
    title: String = stringResource(R.string.kit_oops),
    onRetry: (() -> Unit)? = null,
) {
    Box(modifier.fillMaxSize().padding(start = ContentStart, end = ContentEnd), contentAlignment = Alignment.Center) {
        if (loading) {
            // Garde le focus dans la page le temps du chargement : sans lui, la télécommande
            // tomberait sur le menu latéral. La page chargée le reprend ensuite.
            val holder = remember { FocusRequester() }
            androidx.compose.runtime.LaunchedEffect(Unit) { withFrameNanos { }; runCatching { holder.requestFocus() } }
            Box(Modifier.size(1.dp).focusRequester(holder).focusable())
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(36.dp), color = Rm.colors.accent, strokeWidth = 3.dp)
            return@Box
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = SoftWhite, style = titleStyle(28.sp))
            if (message != null) Text(
                message, Modifier.padding(top = 10.dp).width(460.dp), color = Dim, style = sora(15.sp, line = 22.sp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            if (onRetry != null) {
                val first = remember { FocusRequester() }
                androidx.compose.runtime.LaunchedEffect(Unit) { withFrameNanos { }; runCatching { first.requestFocus() } }
                TvButton(stringResource(R.string.kit_retry), onRetry, Modifier.padding(top = 22.dp).focusRequester(first), androidx.compose.material.icons.Icons.Rounded.Refresh, ButtonKind.Accent)
            }
        }
    }
}

/**
 * Fond les bords d'un visuel (pochette floutée, teinte) dans le fond uni [ground] posé dessous :
 * il ne dessine jamais d'arête nette. Plutôt qu'un masque (un grand calque hors écran à chaque
 * page), un voile de la couleur du fond, transparent au centre, opaque au bord : sur un fond uni,
 * le rendu est le même.
 */
fun Modifier.softEdges(alpha: Float = 1f, ground: Color = NightInk): Modifier = this
    .drawWithContent {
        drawContent()
        drawRect(
            Brush.radialGradient(0f to ground.copy(alpha = 0f), 0.55f to ground.copy(alpha = 0.25f), 1f to ground, center = center, radius = size.minDimension / 2),
        )
    }
    // L'opacité appliquée à chaque tracé, sans calque intermédiaire
    .graphicsLayer { this.alpha = alpha; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }

/** Fond le haut et le bas d'une zone qui défile (paroles) : pas de ligne coupée net. */
fun Modifier.fadeVertical(top: Float = 0.08f, bottom: Float = 0.14f): Modifier = this
    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(
            Brush.verticalGradient(0f to Color.Transparent, top to Color.Black, (1f - bottom) to Color.Black, 1f to Color.Transparent),
            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
    }
