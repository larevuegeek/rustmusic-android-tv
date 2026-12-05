package dev.rustmusic.android.ui.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rustmusic.android.ui.theme.NightInk
import dev.rustmusic.android.ui.theme.Rm
import dev.rustmusic.android.ui.theme.SoftWhite
import dev.rustmusic.android.ui.theme.TextFamily

/** Verre des boutons secondaires posés sur un fond sombre ou flouté. */
val Glass = Color(0x1AFFFFFF)
val GlassStrong = Color(0x29FFFFFF)

/** Le blanc de l'élément sélectionné, et le texte posé dessus. */
val FocusFill = SoftWhite
val OnFocus = NightInk

/**
 * Un élément qu'on atteint à la télécommande : cliquable (OK de la croix), avec un état
 * « sélectionné » lu par [content]. Agrandi de [focusedScale] quand il a le focus.
 */
@Composable
fun TvFocusable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    focusedScale: Float = 1.06f,
    onLongClick: (() -> Unit)? = null,
    ring: Boolean = false,
    enabled: Boolean = true,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) focusedScale else 1f, tween(160), label = "focus-scale")
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (focused) Modifier.shadow(18.dp, shape, ambientColor = Color.Black, spotColor = Color.Black) else Modifier)
            .then(if (focused && ring) Modifier.border(2.5.dp, FocusFill, shape) else Modifier)
            .clip(shape)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onLongClick = onLongClick,
                onClick = onClick,
            ),
    ) { content(focused) }
}

enum class ButtonKind { Accent, Glass, Plain }

/** Bouton en pilule : accent (action principale) ou verre ; blanc quand il est sélectionné. */
@Composable
fun TvButton(
    text: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    kind: ButtonKind = ButtonKind.Glass,
    height: Dp = 44.dp,
    iconTint: Color? = null,
    enabled: Boolean = true,
) {
    val round = text == null
    TvFocusable(onClick, modifier, CircleShape, focusedScale = 1.08f, enabled = enabled) { focused ->
        val bg = when {
            focused -> FocusFill
            kind == ButtonKind.Accent -> Rm.colors.accent
            kind == ButtonKind.Glass -> Glass
            else -> Color.Transparent
        }
        val fg = when {
            focused -> OnFocus
            !enabled -> SoftWhite.copy(alpha = 0.45f)
            kind == ButtonKind.Accent -> Rm.colors.onAccent
            else -> SoftWhite
        }
        Row(
            Modifier
                .background(bg, CircleShape)
                .then(if (round) Modifier.size(height) else Modifier.height(height).padding(horizontal = 24.dp)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        ) {
            if (icon != null) Icon(icon, text, Modifier.size(if (round) height * 0.44f else 19.dp), tint = if (focused) fg else iconTint ?: fg)
            if (icon != null && text != null) Spacer(Modifier.width(9.dp))
            if (text != null) Text(text, color = fg, style = TextStyle(fontFamily = TextFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Une rangée de boutons espacés comme sur les maquettes. */
@Composable
fun ButtonRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Row(modifier, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically, content = content)
