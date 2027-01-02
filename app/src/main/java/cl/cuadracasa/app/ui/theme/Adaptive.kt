package cl.cuadracasa.app.ui.theme

import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass

@Composable
fun rememberIsExpandedWidth(): Boolean = currentWindowAdaptiveInfoV2()
    .windowSizeClass
    .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND)

@Composable
fun rememberUseNavigationRail(): Boolean = currentWindowAdaptiveInfoV2()
    .windowSizeClass
    .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)

@Composable
fun rememberIsCompactHeight(): Boolean = !currentWindowAdaptiveInfoV2()
    .windowSizeClass
    .isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)

/**
 * Devuelve `true` cuando el tamaño de letra del sistema o el ancho efectivo de ventana
 * (p. ej. zoom de pantalla alto / teléfonos compactos de 320 dp) requiere apilar filas
 * o botones lado a lado para evitar recortes o texto en columnas angostas.
 */
@Composable
fun rememberShouldStackCompact(
    fontScaleThreshold: Float = 1.35f,
    minWidthDp: Dp = 360.dp
): Boolean {
    val fontScale = LocalDensity.current.fontScale
    val widthDp = LocalWindowInfo.current.containerDpSize.width
    return fontScale >= fontScaleThreshold || widthDp < minWidthDp
}

/**
 * Escala el estilo de montos héroe CLP para evitar truncamiento con puntos suspensivos
 * cuando el usuario activa tamaño de letra muy grande o zoom de pantalla alto.
 */
@Composable
fun rememberHeroAmountTextStyle(): TextStyle {
    val fontScale = LocalDensity.current.fontScale
    val widthDp = LocalWindowInfo.current.containerDpSize.width
    return when {
        fontScale >= 1.75f || (fontScale >= 1.35f && widthDp < 360.dp) ->
            MaterialTheme.typography.headlineSmall

        fontScale >= 1.35f || widthDp < 360.dp ->
            MaterialTheme.typography.headlineMedium

        else -> MaterialTheme.typography.displaySmall
    }
}

/**
 * Selector segmentado que pasa automáticamente a una fila envolvente (`FlowRow`) de
 * `FilterChip` cuando el tamaño de letra o el zoom de pantalla harían ilegible o truncado
 * un `SingleChoiceSegmentedButtonRow`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> AdaptiveSegmentedSelector(
    options: List<T>,
    selectedOption: T,
    onSelect: (T) -> Unit,
    labelFor: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    forceCompact: Boolean = false,
    fontScaleThreshold: Float = 1.35f,
    minWidthDp: Dp = 360.dp,
    iconFor: (@Composable (T) -> Unit)? = null
) {
    val useChips = forceCompact || rememberShouldStackCompact(
        fontScaleThreshold = fontScaleThreshold,
        minWidthDp = minWidthDp
    )
    if (useChips) {
        FlowRow(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEach { option ->
                val selected = option == selectedOption
                FilterChip(
                    selected = selected,
                    onClick = { onSelect(option) },
                    leadingIcon = if (iconFor != null) {
                        { iconFor(option) }
                    } else {
                        null
                    },
                    label = { Text(text = labelFor(option)) }
                )
            }
        }
    } else {
        SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
            options.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = option == selectedOption,
                    onClick = { onSelect(option) },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = options.size
                    ),
                    icon = if (iconFor != null) {
                        { iconFor(option) }
                    } else {
                        { SegmentedButtonDefaults.Icon(active = option == selectedOption) }
                    }
                ) {
                    Text(
                        text = labelFor(option),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

val LocalReducedMotionEnabled = staticCompositionLocalOf { false }

/**
 * Inset inferior del sistema (barra gestual / barra de navegación) expuesto cuando la
 * navegación principal usa [androidx.compose.material3.NavigationRail] y `NavDisplay`
 * omite el padding inferior para permitir desplazamiento edge-to-edge detrás de la barra.
 */
val LocalBottomNavigationInsetPadding = compositionLocalOf { 0.dp }

@Composable
fun rememberReducedMotionEnabled(): Boolean = LocalReducedMotionEnabled.current

/**
 * Devuelve `true` cuando un lector de pantalla con exploración táctil (p. ej. TalkBack)
 * está activo, para evitar comportamientos de barra colapsable que dificulten el foco.
 */
@Composable
fun rememberTouchExplorationEnabled(): Boolean {
    val context = LocalContext.current
    val accessibilityManager = remember(context) {
        runCatching {
            context.getSystemService(AccessibilityManager::class.java)
        }.getOrNull()
    }
    var enabled by remember(accessibilityManager) {
        mutableStateOf(
            runCatching { accessibilityManager?.isTouchExplorationEnabled == true }
                .getOrDefault(false)
        )
    }
    DisposableEffect(accessibilityManager) {
        val manager = accessibilityManager ?: return@DisposableEffect onDispose {}
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { isEnabled ->
            enabled = isEnabled
        }
        runCatching { manager.addTouchExplorationStateChangeListener(listener) }
        onDispose {
            runCatching { manager.removeTouchExplorationStateChangeListener(listener) }
        }
    }
    return enabled
}

@Composable
fun AdaptiveContentContainer(
    modifier: Modifier = Modifier,
    maxWidth: Dp = 840.dp,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = maxWidth)
                .fillMaxSize(),
            content = content
        )
    }
}
