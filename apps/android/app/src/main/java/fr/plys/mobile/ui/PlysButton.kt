package fr.plys.mobile.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/** Default padding of [PlysButton], close to the web's `BaseButton`. */
val PlysButtonPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)

/**
 * Buttons follow the web's `BaseButton`: the primary one is filled with the accent, the others are quiet glass.
 * Both use muted text on their dark disabled backgrounds. Touch shows a ripple; a keyboard or D-pad focus draws the
 * [FocusRingWidth] accent ring of the cards, so it stays visible without growing the button.
 */
@Composable
fun PlysButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
    transparent: Boolean = false,
    shape: Shape = Plys.Small,
    contentPadding: PaddingValues = PlysButtonPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val disabledContentColor = Plys.Subtle.copy(alpha = 0.75f)
    androidx.compose.material3.Button(
        onClick = onClick, modifier = modifier.defaultMinSize(minWidth = 40.dp, minHeight = 40.dp), enabled = enabled,
        shape = shape, contentPadding = contentPadding, interactionSource = interactions,
        border = when {
            focused -> BorderStroke(FocusRingWidth, if (primary) Color.White else Plys.Accent300)
            primary || transparent -> null
            else -> BorderStroke(1.dp, Plys.Hairline)
        },
        colors = if (primary) ButtonDefaults.buttonColors(
            containerColor = Plys.Accent500, contentColor = Plys.Surface950,
            disabledContainerColor = Plys.Accent600.copy(alpha = 0.4f), disabledContentColor = disabledContentColor,
        ) else ButtonDefaults.buttonColors(
            containerColor = if (transparent) Color.Transparent else Color.White.copy(alpha = 0.07f), contentColor = Plys.Text,
            disabledContainerColor = if (transparent) Color.Transparent else Color.White.copy(alpha = 0.03f), disabledContentColor = disabledContentColor,
        ),
        content = content,
    )
}
