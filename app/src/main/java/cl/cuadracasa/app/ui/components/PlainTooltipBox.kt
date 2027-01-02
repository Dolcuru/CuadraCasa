package cl.cuadracasa.app.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Envuelve un control de solo ícono con un [PlainTooltip] de Material 3 para soporte
 * de puntero/hover, foco de teclado y pulsación larga sin reemplazar el `contentDescription`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlainTooltipBox(
    tooltip: String,
    modifier: Modifier = Modifier,
    placeBelow: Boolean = false,
    content: @Composable () -> Unit
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
            positioning = if (placeBelow) {
                TooltipAnchorPosition.Below
            } else {
                TooltipAnchorPosition.Above
            }
        ),
        tooltip = { PlainTooltip { Text(text = tooltip) } },
        state = rememberTooltipState(),
        modifier = modifier,
        content = content
    )
}
