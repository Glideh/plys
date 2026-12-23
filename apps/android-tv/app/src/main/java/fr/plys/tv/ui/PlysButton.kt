package fr.plys.tv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ButtonDefaults

/**
 * Buttons follow the web's `BaseButton`: the primary one is filled with the accent, the others are quiet glass.
 * Both use muted text on their dark disabled backgrounds.
 * On a TV the focus must read from the couch: a focused button fills with a light colour and draws a
 * [FocusRingWidth] ring, the same ring as the cards and chips. It does not grow, so it neither shifts nor covers
 * the controls around it.
 */
@Composable
fun PlysButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
    transparent: Boolean = false,
    shape: Shape = Plys.Small,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    focusedScale: Float = 1f,
    pressedScale: Float = 0.98f,
    content: @Composable RowScope.() -> Unit,
) {
    val disabledContentColor = Plys.Subtle.copy(alpha = 0.75f)
    androidx.tv.material3.Button(
        onClick = onClick, modifier = modifier.rememberedFocus(), enabled = enabled,
        shape = ButtonDefaults.shape(shape = shape),
        scale = ButtonDefaults.scale(focusedScale = focusedScale, pressedScale = pressedScale),
        contentPadding = contentPadding,
        border = ButtonDefaults.border(
            border = Border(BorderStroke(1.dp, if (primary || transparent) Color.Transparent else Plys.Hairline), shape = shape),
            focusedBorder = Border(BorderStroke(FocusRingWidth, if (primary) Color.White else Plys.Accent300), shape = shape),
        ),
        colors = if (primary) ButtonDefaults.colors(
            containerColor = Plys.Accent500, contentColor = Plys.Surface950,
            focusedContainerColor = Plys.Accent300, focusedContentColor = Plys.Surface950,
            pressedContainerColor = Plys.Accent400, pressedContentColor = Plys.Surface950,
            disabledContainerColor = Plys.Accent600.copy(alpha = 0.4f), disabledContentColor = disabledContentColor,
        ) else ButtonDefaults.colors(
            containerColor = if (transparent) Color.Transparent else Color.White.copy(alpha = 0.07f), contentColor = Plys.Text,
            focusedContainerColor = Plys.Text, focusedContentColor = Plys.Surface950,
            pressedContainerColor = Plys.Muted, pressedContentColor = Plys.Surface950,
            disabledContainerColor = if (transparent) Color.Transparent else Color.White.copy(alpha = 0.03f), disabledContentColor = disabledContentColor,
        ),
        content = content,
    )
}
