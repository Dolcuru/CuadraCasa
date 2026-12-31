package cl.cuadracasa.app.ui.theme

import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.data.local.AppThemeOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Tokens semánticos financieros desacoplados del color de acento de marca.
 *
 * Mantiene la semántica universal (verde = ingreso, rojo/coral = gasto, ámbar = alerta/pendiente)
 * adaptando sutilmente el matiz a cada paleta con contraste WCAG AA en modo claro y oscuro.
 */
@Immutable
data class FinancialColors(
    val income: Color,
    val incomeContainer: Color,
    val onIncomeContainer: Color,
    val expense: Color,
    val expenseContainer: Color,
    val onExpenseContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color
) {
    val positive: Color get() = income
    val positiveContainer: Color get() = incomeContainer
    val onPositiveContainer: Color get() = onIncomeContainer
    val negative: Color get() = expense
    val negativeContainer: Color get() = expenseContainer
    val onNegativeContainer: Color get() = onExpenseContainer
}

@Immutable
data class ThemePreviewSwatch(
    val background: Color,
    val card: Color,
    val primary: Color,
    val secondary: Color
)

@Immutable
internal data class AppThemePalette(
    val lightColorScheme: ColorScheme,
    val darkColorScheme: ColorScheme,
    val lightFinancialColors: FinancialColors,
    val darkFinancialColors: FinancialColors,
    val lightPreview: ThemePreviewSwatch,
    val darkPreview: ThemePreviewSwatch
)

private class Role(val main: Long, val onMain: Long, val container: Long, val onContainer: Long)

private class Surfaces(
    val bg: Long,
    val surface: Long,
    val low: Long,
    val mid: Long,
    val high: Long,
    val highest: Long,
    val onSurface: Long,
    val onVariant: Long,
    val outline: Long,
    val outlineVariant: Long,
    val lowest: Long = surface,
    val variant: Long = mid
)

private fun fin(
    inc: Long,
    incC: Long,
    onInc: Long,
    exp: Long,
    expC: Long,
    onExp: Long,
    warn: Long,
    warnC: Long,
    onWarn: Long
): FinancialColors = FinancialColors(
    income = Color(inc),
    incomeContainer = Color(incC),
    onIncomeContainer = Color(onInc),
    expense = Color(exp),
    expenseContainer = Color(expC),
    onExpenseContainer = Color(onExp),
    warning = Color(warn),
    warningContainer = Color(warnC),
    onWarningContainer = Color(onWarn)
)

private fun buildColorScheme(
    isDark: Boolean,
    primary: Role,
    secondary: Role,
    tertiary: Role,
    surfaces: Surfaces,
    financial: FinancialColors,
    onError: Color = if (isDark) DarkOnError else LightOnError
): ColorScheme = if (isDark) {
    darkColorScheme(
        primary = Color(primary.main),
        onPrimary = Color(primary.onMain),
        primaryContainer = Color(primary.container),
        onPrimaryContainer = Color(primary.onContainer),
        secondary = Color(secondary.main),
        onSecondary = Color(secondary.onMain),
        secondaryContainer = Color(secondary.container),
        onSecondaryContainer = Color(secondary.onContainer),
        tertiary = Color(tertiary.main),
        onTertiary = Color(tertiary.onMain),
        tertiaryContainer = Color(tertiary.container),
        onTertiaryContainer = Color(tertiary.onContainer),
        background = Color(surfaces.bg),
        surface = Color(surfaces.surface),
        surfaceVariant = Color(surfaces.variant),
        surfaceContainerLowest = Color(surfaces.lowest),
        surfaceContainerLow = Color(surfaces.low),
        surfaceContainer = Color(surfaces.mid),
        surfaceContainerHigh = Color(surfaces.high),
        surfaceContainerHighest = Color(surfaces.highest),
        onBackground = Color(surfaces.onSurface),
        onSurface = Color(surfaces.onSurface),
        onSurfaceVariant = Color(surfaces.onVariant),
        outline = Color(surfaces.outline),
        outlineVariant = Color(surfaces.outlineVariant),
        error = financial.expense,
        onError = onError,
        errorContainer = financial.expenseContainer,
        onErrorContainer = financial.onExpenseContainer
    )
} else {
    lightColorScheme(
        primary = Color(primary.main),
        onPrimary = Color(primary.onMain),
        primaryContainer = Color(primary.container),
        onPrimaryContainer = Color(primary.onContainer),
        secondary = Color(secondary.main),
        onSecondary = Color(secondary.onMain),
        secondaryContainer = Color(secondary.container),
        onSecondaryContainer = Color(secondary.onContainer),
        tertiary = Color(tertiary.main),
        onTertiary = Color(tertiary.onMain),
        tertiaryContainer = Color(tertiary.container),
        onTertiaryContainer = Color(tertiary.onContainer),
        background = Color(surfaces.bg),
        surface = Color(surfaces.surface),
        surfaceVariant = Color(surfaces.variant),
        surfaceContainerLowest = Color(surfaces.lowest),
        surfaceContainerLow = Color(surfaces.low),
        surfaceContainer = Color(surfaces.mid),
        surfaceContainerHigh = Color(surfaces.high),
        surfaceContainerHighest = Color(surfaces.highest),
        onBackground = Color(surfaces.onSurface),
        onSurface = Color(surfaces.onSurface),
        onSurfaceVariant = Color(surfaces.onVariant),
        outline = Color(surfaces.outline),
        outlineVariant = Color(surfaces.outlineVariant),
        error = financial.expense,
        onError = onError,
        errorContainer = financial.expenseContainer,
        onErrorContainer = financial.onExpenseContainer
    )
}

private fun definePalette(
    swatchPrimary: Long,
    swatchSecondary: Long,
    lightFinancial: FinancialColors,
    darkFinancial: FinancialColors,
    lightScheme: ColorScheme,
    darkScheme: ColorScheme
): AppThemePalette = AppThemePalette(
    lightColorScheme = lightScheme,
    darkColorScheme = darkScheme,
    lightFinancialColors = lightFinancial,
    darkFinancialColors = darkFinancial,
    lightPreview = ThemePreviewSwatch(
        background = lightScheme.background,
        card = lightScheme.surfaceContainerLow,
        primary = Color(swatchPrimary),
        secondary = Color(swatchSecondary)
    ),
    darkPreview = ThemePreviewSwatch(
        background = darkScheme.background,
        card = darkScheme.surfaceContainerLow,
        primary = Color(swatchPrimary),
        secondary = Color(swatchSecondary)
    )
)

// 1/2. Fintech Neo-Bank (Fallback / Clásica)
private val FintechLightFinancialColors = FinancialColors(
    income = PositiveGreen,
    incomeContainer = PositiveContainer,
    onIncomeContainer = OnPositiveContainer,
    expense = NegativeRed,
    expenseContainer = LightErrorContainer,
    onExpenseContainer = LightOnErrorContainer,
    warning = WarningAmber,
    warningContainer = WarningContainer,
    onWarningContainer = OnWarningContainer
)

private val FintechDarkFinancialColors = FinancialColors(
    income = DarkPositiveGreen,
    incomeContainer = DarkPositiveContainer,
    onIncomeContainer = DarkOnPositiveContainer,
    expense = DarkNegativeRed,
    expenseContainer = DarkErrorContainer,
    onExpenseContainer = DarkOnErrorContainer,
    warning = DarkWarningAmber,
    warningContainer = DarkWarningContainer,
    onWarningContainer = DarkOnWarningContainer
)

private val FintechNeoBankPalette = definePalette(
    swatchPrimary = 0xFF10B981,
    swatchSecondary = 0xFF6366F1,
    lightFinancial = FintechLightFinancialColors,
    darkFinancial = FintechDarkFinancialColors,
    lightScheme = buildColorScheme(
        isDark = false,
        primary = Role(0xFF047857, 0xFFFFFFFF, 0xFFD1FAE5, 0xFF064E3B),
        secondary = Role(0xFF4F46E5, 0xFFFFFFFF, 0xFFE0E7FF, 0xFF1E1B4B),
        tertiary = Role(0xFFB45309, 0xFFFFFFFF, 0xFFFEF3C7, 0xFF451A03),
        surfaces = Surfaces(
            bg = 0xFFF8FAFC,
            surface = 0xFFFFFFFF,
            low = 0xFFFFFFFF,
            mid = 0xFFF1F5F9,
            high = 0xFFE2E8F0,
            highest = 0xFFCBD5E1,
            onSurface = 0xFF0F172A,
            onVariant = 0xFF475569,
            outline = 0xFF64748B,
            outlineVariant = 0xFFE2E8F0
        ),
        financial = FintechLightFinancialColors
    ),
    darkScheme = buildColorScheme(
        isDark = true,
        primary = Role(0xFF34D399, 0xFF022C22, 0xFF065F46, 0xFFD1FAE5),
        secondary = Role(0xFF818CF8, 0xFF1E1B4B, 0xFF312E81, 0xFFE0E7FF),
        tertiary = Role(0xFFFBBF24, 0xFF451A03, 0xFF78350F, 0xFFFEF3C7),
        surfaces = Surfaces(
            bg = 0xFF0F172A,
            surface = 0xFF162032,
            lowest = 0xFF0B1120,
            low = 0xFF1E293B,
            mid = 0xFF253348,
            high = 0xFF304057,
            highest = 0xFF3D506B,
            onSurface = 0xFFF8FAFC,
            onVariant = 0xFFCBD5E1,
            outline = 0xFF64748B,
            outlineVariant = 0xFF334155
        ),
        financial = FintechDarkFinancialColors
    )
)

// 3. Cyber-Clean Dark (+ variante clara armónica)
private val CyberCleanPalette = run {
    val lightFin = fin(
        inc = 0xFF047857,
        incC = 0xFFCCFBF1,
        onInc = 0xFF064E3B,
        exp = 0xFFBE123C,
        expC = 0xFFFFE4E6,
        onExp = 0xFF881337,
        warn = 0xFFB45309,
        warnC = 0xFFFEF3C7,
        onWarn = 0xFF78350F
    )
    val darkFin = fin(
        inc = 0xFF4ADE80,
        incC = 0xFF0D3B26,
        onInc = 0xFFDCFCE7,
        exp = 0xFFFB7185,
        expC = 0xFF6E122C,
        onExp = 0xFFFFE4E6,
        warn = 0xFFFCD34D,
        warnC = 0xFF5C3B09,
        onWarn = 0xFFFEF9C3
    )
    definePalette(
        swatchPrimary = 0xFF8B5CF6,
        swatchSecondary = 0xFF38BDF8,
        lightFinancial = lightFin,
        darkFinancial = darkFin,
        lightScheme = buildColorScheme(
            isDark = false,
            primary = Role(0xFF6D28D9, 0xFFFFFFFF, 0xFFEDE9FE, 0xFF3B0764),
            secondary = Role(0xFF0369A1, 0xFFFFFFFF, 0xFFE0F2FE, 0xFF082F49),
            tertiary = Role(0xFFB45309, 0xFFFFFFFF, 0xFFFEF3C7, 0xFF451A03),
            surfaces = Surfaces(
                bg = 0xFFF3F4FA,
                surface = 0xFFFFFFFF,
                low = 0xFFFFFFFF,
                mid = 0xFFECEEF8,
                high = 0xFFE0E4F4,
                highest = 0xFFD0D6EE,
                onSurface = 0xFF0F172A,
                onVariant = 0xFF475569,
                outline = 0xFF64748B,
                outlineVariant = 0xFFDCE0F0
            ),
            financial = lightFin
        ),
        darkScheme = buildColorScheme(
            isDark = true,
            primary = Role(0xFFA78BFA, 0xFF1E1038, 0xFF3B1E78, 0xFFEDE9FE),
            secondary = Role(0xFF38BDF8, 0xFF082F49, 0xFF0C4A6E, 0xFFE0F2FE),
            tertiary = Role(0xFFFCD34D, 0xFF422006, 0xFF5C3B09, 0xFFFEF9C3),
            surfaces = Surfaces(
                bg = 0xFF0B0F19,
                surface = 0xFF101624,
                lowest = 0xFF070A12,
                low = 0xFF151C2C,
                mid = 0xFF1C253A,
                high = 0xFF25304A,
                highest = 0xFF303D5C,
                onSurface = 0xFFF1F5F9,
                onVariant = 0xFFCBD5E1,
                outline = 0xFF64748B,
                outlineVariant = 0xFF283550
            ),
            financial = darkFin,
            onError = Color(0xFF4C0519)
        )
    )
}

// 4. Minimalismo Cálido
private val WarmMinimalismPalette = run {
    val lightFin = fin(
        inc = 0xFF166534,
        incC = 0xFFE3F5E7,
        onInc = 0xFF14532D,
        exp = 0xFFB91C1C,
        expC = 0xFFFDE2DD,
        onExp = 0xFF7F1D1D,
        warn = 0xFF9A3412,
        warnC = 0xFFFDECC8,
        onWarn = 0xFF78350F
    )
    val darkFin = fin(
        inc = 0xFF6EE787,
        incC = 0xFF174025,
        onInc = 0xFFDCFCE7,
        exp = 0xFFFCA5A5,
        expC = 0xFF6E1F1A,
        onExp = 0xFFFEE2E2,
        warn = 0xFFFBBF24,
        warnC = 0xFF66350C,
        onWarn = 0xFFFEF3C7
    )
    definePalette(
        swatchPrimary = 0xFFEA580C,
        swatchSecondary = 0xFF15803D,
        lightFinancial = lightFin,
        darkFinancial = darkFin,
        lightScheme = buildColorScheme(
            isDark = false,
            primary = Role(0xFFB83B0A, 0xFFFFFFFF, 0xFFFFEDD5, 0xFF7C2D12),
            secondary = Role(0xFF147538, 0xFFFFFFFF, 0xFFDCFCE7, 0xFF14532D),
            tertiary = Role(0xFF9A3412, 0xFFFFFFFF, 0xFFFDECC8, 0xFF5C2808),
            surfaces = Surfaces(
                bg = 0xFFFAF8F5,
                surface = 0xFFFFFDF9,
                lowest = 0xFFFFFFFF,
                low = 0xFFF0ECE4,
                mid = 0xFFE7E1D6,
                high = 0xFFDDD5C7,
                highest = 0xFFD1C7B7,
                onSurface = 0xFF1C1917,
                onVariant = 0xFF57534E,
                outline = 0xFF78716C,
                outlineVariant = 0xFFD6CFC3
            ),
            financial = lightFin
        ),
        darkScheme = buildColorScheme(
            isDark = true,
            primary = Role(0xFFFB923C, 0xFF431407, 0xFF7C2D12, 0xFFFFEDD5),
            secondary = Role(0xFF4ADE80, 0xFF052E16, 0xFF14532D, 0xFFDCFCE7),
            tertiary = Role(0xFFFBBF24, 0xFF451A03, 0xFF66350C, 0xFFFEF3C7),
            surfaces = Surfaces(
                bg = 0xFF171412,
                surface = 0xFF1D1916,
                lowest = 0xFF12100E,
                low = 0xFF231F1C,
                mid = 0xFF2B2622,
                high = 0xFF352F2A,
                highest = 0xFF423B35,
                onSurface = 0xFFF5F2EC,
                onVariant = 0xFFD6CFC7,
                outline = 0xFF8C8279,
                outlineVariant = 0xFF3D3630
            ),
            financial = darkFin
        )
    )
}

// 5. Dopamina Pastel (Gen-Z Pop)
private val DopaminePastelPalette = run {
    val lightFin = fin(
        inc = 0xFF0F764A,
        incC = 0xFFD1FAE5,
        onInc = 0xFF064E3B,
        exp = 0xFFBE123C,
        expC = 0xFFFFE4E6,
        onExp = 0xFF881337,
        warn = 0xFF9A3412,
        warnC = 0xFFFEF3C7,
        onWarn = 0xFF78350F
    )
    val darkFin = fin(
        inc = 0xFF4ADE80,
        incC = 0xFF144D2B,
        onInc = 0xFFDCFCE7,
        exp = 0xFFFDA4AF,
        expC = 0xFF7A1530,
        onExp = 0xFFFFE4E6,
        warn = 0xFFFDE047,
        warnC = 0xFF664308,
        onWarn = 0xFFFEF9C3
    )
    definePalette(
        swatchPrimary = 0xFFA855F7,
        swatchSecondary = 0xFFFACC15,
        lightFinancial = lightFin,
        darkFinancial = darkFin,
        lightScheme = buildColorScheme(
            isDark = false,
            primary = Role(0xFF7E22CE, 0xFFFFFFFF, 0xFFE9D5FF, 0xFF3B0764),
            secondary = Role(0xFF854D0E, 0xFFFFFFFF, 0xFFFEF08A, 0xFF18181B),
            tertiary = Role(0xFF9A3412, 0xFFFFFFFF, 0xFFFEF3C7, 0xFF451A03),
            surfaces = Surfaces(
                bg = 0xFFFFFFFF,
                surface = 0xFFFFFFFF,
                variant = 0xFFF3E8FF,
                low = 0xFFF3E8FF,
                mid = 0xFFE9D5FF,
                high = 0xFFDFC2FF,
                highest = 0xFFD1A8FF,
                onSurface = 0xFF18181B,
                onVariant = 0xFF4C3F5E,
                outline = 0xFF7E6B96,
                outlineVariant = 0xFFDDD0F0
            ),
            financial = lightFin
        ),
        darkScheme = buildColorScheme(
            isDark = true,
            primary = Role(0xFFC084FC, 0xFF2E0A4F, 0xFF581C87, 0xFFF3E8FF),
            secondary = Role(0xFFFACC15, 0xFF18181B, 0xFF6B440B, 0xFFFEF9C3),
            tertiary = Role(0xFFFDE047, 0xFF3B2804, 0xFF664308, 0xFFFEF9C3),
            surfaces = Surfaces(
                bg = 0xFF130F1A,
                surface = 0xFF1A1423,
                lowest = 0xFF0E0B14,
                low = 0xFF21192E,
                mid = 0xFF2B203B,
                high = 0xFF36284A,
                highest = 0xFF43335C,
                onSurface = 0xFFFAF5FF,
                onVariant = 0xFFD8CCE8,
                outline = 0xFF8C7AA6,
                outlineVariant = 0xFF3B2D52
            ),
            financial = darkFin,
            onError = Color(0xFF4C0519)
        )
    )
}

// 6. Tech Minimalista (Monocromático + Ácido)
private val TechMinimalistPalette = run {
    val lightFin = fin(
        inc = 0xFF157347,
        incC = 0xFFD8F5E3,
        onInc = 0xFF0D4A2D,
        exp = 0xFFC81E1E,
        expC = 0xFFFFE4E2,
        onExp = 0xFF7F130D,
        warn = 0xFF9A3412,
        warnC = 0xFFFEF3C7,
        onWarn = 0xFF78350F
    )
    val darkFin = fin(
        inc = 0xFF4ADE80,
        incC = 0xFF103F24,
        onInc = 0xFFDCFCE7,
        exp = 0xFFFF6B63,
        expC = 0xFF66120E,
        onExp = 0xFFFFE4E2,
        warn = 0xFFFACC15,
        warnC = 0xFF594006,
        onWarn = 0xFFFEF9C3
    )
    definePalette(
        swatchPrimary = 0xFFCCFF00,
        swatchSecondary = 0xFFFF3B30,
        lightFinancial = lightFin,
        darkFinancial = darkFin,
        lightScheme = buildColorScheme(
            isDark = false,
            primary = Role(0xFF18181B, 0xFFCCFF00, 0xFFCCFF00, 0xFF09090B),
            secondary = Role(0xFFC81E1E, 0xFFFFFFFF, 0xFFFFE4E2, 0xFF7F130D),
            tertiary = Role(0xFF9A3412, 0xFFFFFFFF, 0xFFFEF3C7, 0xFF451A03),
            surfaces = Surfaces(
                bg = 0xFFF4F4F5,
                surface = 0xFFFFFFFF,
                low = 0xFFFFFFFF,
                mid = 0xFFECECEE,
                high = 0xFFE4E4E7,
                highest = 0xFFD4D4D8,
                onSurface = 0xFF09090B,
                onVariant = 0xFF52525B,
                outline = 0xFF71717A,
                outlineVariant = 0xFFE4E4E7
            ),
            financial = lightFin
        ),
        darkScheme = buildColorScheme(
            isDark = true,
            primary = Role(0xFFCCFF00, 0xFF09090B, 0xFF2D3A00, 0xFFDCFF4D),
            secondary = Role(0xFFFF5A52, 0xFF3B0604, 0xFF61120E, 0xFFFFE4E2),
            tertiary = Role(0xFFFACC15, 0xFF3B2804, 0xFF594006, 0xFFFEF9C3),
            surfaces = Surfaces(
                bg = 0xFF09090B,
                surface = 0xFF111114,
                lowest = 0xFF050507,
                low = 0xFF18181B,
                mid = 0xFF202024,
                high = 0xFF2A2A30,
                highest = 0xFF36363E,
                onSurface = 0xFFFAFAFA,
                onVariant = 0xFFD4D4D8,
                outline = 0xFF71717A,
                outlineVariant = 0xFF2E2E34
            ),
            financial = darkFin,
            onError = Color(0xFF3B0604)
        )
    )
}

// 7. Océano Pacífico
private val PacificOceanPalette = run {
    val lightFin = fin(
        inc = 0xFF0E7454,
        incC = 0xFFD1FAE5,
        onInc = 0xFF064E3B,
        exp = 0xFFB91C1C,
        expC = 0xFFFEE2E2,
        onExp = 0xFF7F1D1D,
        warn = 0xFF9A3412,
        warnC = 0xFFFEF3C7,
        onWarn = 0xFF78350F
    )
    val darkFin = fin(
        inc = 0xFF34D399,
        incC = 0xFF064E3B,
        onInc = 0xFFD1FAE5,
        exp = 0xFFFCA5A5,
        expC = 0xFF7F1D1D,
        onExp = 0xFFFEE2E2,
        warn = 0xFFFBBF24,
        warnC = 0xFF78350F,
        onWarn = 0xFFFEF3C7
    )
    definePalette(
        swatchPrimary = 0xFF0284C7,
        swatchSecondary = 0xFF14B8A6,
        lightFinancial = lightFin,
        darkFinancial = darkFin,
        lightScheme = buildColorScheme(
            isDark = false,
            primary = Role(0xFF0369A1, 0xFFFFFFFF, 0xFFE0F2FE, 0xFF082F49),
            secondary = Role(0xFF0F766E, 0xFFFFFFFF, 0xFFCCFBF1, 0xFF042F2E),
            tertiary = Role(0xFF9A3412, 0xFFFFFFFF, 0xFFFEF3C7, 0xFF451A03),
            surfaces = Surfaces(
                bg = 0xFFF0F9FF,
                surface = 0xFFFFFFFF,
                low = 0xFFFFFFFF,
                mid = 0xFFE0F2FE,
                high = 0xFFBAE6FD,
                highest = 0xFF93D5FB,
                onSurface = 0xFF0C4A6E,
                onVariant = 0xFF1E5B7D,
                outline = 0xFF5B92B1,
                outlineVariant = 0xFFCFE8F7
            ),
            financial = lightFin
        ),
        darkScheme = buildColorScheme(
            isDark = true,
            primary = Role(0xFF38BDF8, 0xFF06283D, 0xFF075985, 0xFFE0F2FE),
            secondary = Role(0xFF2DD4BF, 0xFF042F2E, 0xFF115E59, 0xFFCCFBF1),
            tertiary = Role(0xFFFBBF24, 0xFF451A03, 0xFF78350F, 0xFFFEF3C7),
            surfaces = Surfaces(
                bg = 0xFF071926,
                surface = 0xFF0B2233,
                lowest = 0xFF05121C,
                low = 0xFF0F2B40,
                mid = 0xFF15364F,
                high = 0xFF1D4461,
                highest = 0xFF265475,
                onSurface = 0xFFE0F2FE,
                onVariant = 0xFFA5D5EE,
                outline = 0xFF4E86A8,
                outlineVariant = 0xFF1C425E
            ),
            financial = darkFin
        )
    )
}

// 8. Salvia Botánico
private val BotanicalSagePalette = run {
    val lightFin = fin(
        inc = 0xFF2E6F40,
        incC = 0xFFDFEFE3,
        onInc = 0xFF1A4326,
        exp = 0xFFA82E2E,
        expC = 0xFFFBE4E4,
        onExp = 0xFF6E1B1B,
        warn = 0xFF8F4B14,
        warnC = 0xFFFBF0D9,
        onWarn = 0xFF5C2E0A
    )
    val darkFin = fin(
        inc = 0xFF7AD696,
        incC = 0xFF1E462B,
        onInc = 0xFFDFEFE3,
        exp = 0xFFF29B9B,
        expC = 0xFF662121,
        onExp = 0xFFFBE4E4,
        warn = 0xFFEAB965,
        warnC = 0xFF5C3B10,
        onWarn = 0xFFFBF0D9
    )
    definePalette(
        swatchPrimary = 0xFF4D7C5F,
        swatchSecondary = 0xFFC29B61,
        lightFinancial = lightFin,
        darkFinancial = darkFin,
        lightScheme = buildColorScheme(
            isDark = false,
            primary = Role(0xFF4D7C5F, 0xFFFFFFFF, 0xFFDCECE1, 0xFF163322),
            secondary = Role(0xFF7E5E2A, 0xFFFFFFFF, 0xFFF5E8D0, 0xFF3E2C0E),
            tertiary = Role(0xFF8F4B14, 0xFFFFFFFF, 0xFFFBF0D9, 0xFF5C2E0A),
            surfaces = Surfaces(
                bg = 0xFFF4F7F4,
                surface = 0xFFFFFFFF,
                low = 0xFFFFFFFF,
                mid = 0xFFEBF0EB,
                high = 0xFFDDE6DE,
                highest = 0xFFCEDACE,
                onSurface = 0xFF1B2B21,
                onVariant = 0xFF44584B,
                outline = 0xFF72887A,
                outlineVariant = 0xFFD5E0D7
            ),
            financial = lightFin
        ),
        darkScheme = buildColorScheme(
            isDark = true,
            primary = Role(0xFF86B898, 0xFF0E2618, 0xFF2B4C38, 0xFFDCECE1),
            secondary = Role(0xFFD9B67C, 0xFF2C1E06, 0xFF57411D, 0xFFF5E8D0),
            tertiary = Role(0xFFEAB965, 0xFF382104, 0xFF5C3B10, 0xFFFBF0D9),
            surfaces = Surfaces(
                bg = 0xFF0F1712,
                surface = 0xFF152019,
                lowest = 0xFF0A100C,
                low = 0xFF1A261E,
                mid = 0xFF223027,
                high = 0xFF2C3D32,
                highest = 0xFF384C3F,
                onSurface = 0xFFEDF3EE,
                onVariant = 0xFFC0CFC4,
                outline = 0xFF6E8275,
                outlineVariant = 0xFF2D3E33
            ),
            financial = darkFin,
            onError = Color(0xFF471010)
        )
    )
}

// 9. Atardecer Coral
private val CoralSunsetPalette = run {
    val lightFin = fin(
        inc = 0xFF157347,
        incC = 0xFFDCFCE7,
        onInc = 0xFF0E4D2F,
        exp = 0xFFB91C1C,
        expC = 0xFFFEE2E2,
        onExp = 0xFF7F1D1D,
        warn = 0xFF9A3412,
        warnC = 0xFFFEF3C7,
        onWarn = 0xFF78350F
    )
    val darkFin = fin(
        inc = 0xFF4ADE80,
        incC = 0xFF14532D,
        onInc = 0xFFDCFCE7,
        exp = 0xFFFDA4AF,
        expC = 0xFF7F1D2D,
        onExp = 0xFFFFE4E6,
        warn = 0xFFFBBF24,
        warnC = 0xFF78350F,
        onWarn = 0xFFFEF3C7
    )
    definePalette(
        swatchPrimary = 0xFFF43F5E,
        swatchSecondary = 0xFFF59E0B,
        lightFinancial = lightFin,
        darkFinancial = darkFin,
        lightScheme = buildColorScheme(
            isDark = false,
            primary = Role(0xFFC81E40, 0xFFFFFFFF, 0xFFFFE4E8, 0xFF6C0B22),
            secondary = Role(0xFF9A5804, 0xFFFFFFFF, 0xFFFEF3C7, 0xFF451A03),
            tertiary = Role(0xFF9A3412, 0xFFFFFFFF, 0xFFFFEDD5, 0xFF5C2109),
            surfaces = Surfaces(
                bg = 0xFFFFF7F5,
                surface = 0xFFFFFFFF,
                low = 0xFFFFFFFF,
                mid = 0xFFFDECE8,
                high = 0xFFFADDD6,
                highest = 0xFFF5C9BF,
                onSurface = 0xFF271C19,
                onVariant = 0xFF634D47,
                outline = 0xFF967B74,
                outlineVariant = 0xFFF0D6CF
            ),
            financial = lightFin
        ),
        darkScheme = buildColorScheme(
            isDark = true,
            primary = Role(0xFFFB7185, 0xFF4C0519, 0xFF881337, 0xFFFFE4E6),
            secondary = Role(0xFFFBBF24, 0xFF451A03, 0xFF78350F, 0xFFFEF3C7),
            tertiary = Role(0xFFFDBA74, 0xFF431407, 0xFF7C2D12, 0xFFFFEDD5),
            surfaces = Surfaces(
                bg = 0xFF1A1210,
                surface = 0xFF221816,
                lowest = 0xFF130D0B,
                low = 0xFF291D1A,
                mid = 0xFF332521,
                high = 0xFF3F2E2A,
                highest = 0xFF4D3934,
                onSurface = 0xFFFFF1EE,
                onVariant = 0xFFDEC4BE,
                outline = 0xFF9E7F78,
                outlineVariant = 0xFF45322E
            ),
            financial = darkFin,
            onError = Color(0xFF4C0519)
        )
    )
}

// 10. Grafito & Oro (Ejecutivo)
private val GraphiteGoldPalette = run {
    val lightFin = fin(
        inc = 0xFF166534,
        incC = 0xFFDCFCE7,
        onInc = 0xFF14532D,
        exp = 0xFFA61B29,
        expC = 0xFFFDE2E4,
        onExp = 0xFF6E111B,
        warn = 0xFF92400E,
        warnC = 0xFFFEF3C7,
        onWarn = 0xFF662D09
    )
    val darkFin = fin(
        inc = 0xFF4ADE80,
        incC = 0xFF14532D,
        onInc = 0xFFDCFCE7,
        exp = 0xFFF8A4AE,
        expC = 0xFF6E1722,
        onExp = 0xFFFDE2E4,
        warn = 0xFFF5C451,
        warnC = 0xFF61410A,
        onWarn = 0xFFFEF3C7
    )
    definePalette(
        swatchPrimary = 0xFFB48A3E,
        swatchSecondary = 0xFF475569,
        lightFinancial = lightFin,
        darkFinancial = darkFin,
        lightScheme = buildColorScheme(
            isDark = false,
            primary = Role(0xFF8A6522, 0xFFFFFFFF, 0xFFF4E9D2, 0xFF3C2A09),
            secondary = Role(0xFF475569, 0xFFFFFFFF, 0xFFE2E8F0, 0xFF0F172A),
            tertiary = Role(0xFF92400E, 0xFFFFFFFF, 0xFFFEF3C7, 0xFF451A03),
            surfaces = Surfaces(
                bg = 0xFFF4F4F6,
                surface = 0xFFFFFFFF,
                low = 0xFFFFFFFF,
                mid = 0xFFECECEF,
                high = 0xFFE2E2E7,
                highest = 0xFFD4D4DC,
                onSurface = 0xFF18181B,
                onVariant = 0xFF52525B,
                outline = 0xFF71717A,
                outlineVariant = 0xFFE1E1E6
            ),
            financial = lightFin
        ),
        darkScheme = buildColorScheme(
            isDark = true,
            primary = Role(0xFFD4AF62, 0xFF2B1E05, 0xFF574115, 0xFFF6EBD4),
            secondary = Role(0xFF94A3B8, 0xFF0F172A, 0xFF334155, 0xFFE2E8F0),
            tertiary = Role(0xFFF5C451, 0xFF3A2504, 0xFF61410A, 0xFFFEF3C7),
            surfaces = Surfaces(
                bg = 0xFF121214,
                surface = 0xFF18181B,
                lowest = 0xFF0D0D0F,
                low = 0xFF1C1C1F,
                mid = 0xFF242428,
                high = 0xFF2E2E33,
                highest = 0xFF3A3A40,
                onSurface = 0xFFF4F4F6,
                onVariant = 0xFFC4C4CC,
                outline = 0xFF787882,
                outlineVariant = 0xFF323238
            ),
            financial = darkFin,
            onError = Color(0xFF470810)
        )
    )
}

// =============================================================================
// CompositionLocal, Registro de Paletas y Tema Raíz
// =============================================================================

val LocalFinancialColors = staticCompositionLocalOf { FintechLightFinancialColors }

val MaterialTheme.semanticColors: FinancialColors
    @Composable
    @ReadOnlyComposable
    get() = LocalFinancialColors.current

internal val FintechLightColorScheme: ColorScheme = FintechNeoBankPalette.lightColorScheme
internal val FintechDarkColorScheme: ColorScheme = FintechNeoBankPalette.darkColorScheme

// Alias de respaldo para Glance Widget y consumidores internos
internal val LightColorScheme: ColorScheme = FintechLightColorScheme
internal val DarkColorScheme: ColorScheme = FintechDarkColorScheme

internal fun paletteFor(option: AppThemeOption): AppThemePalette = when (option) {
    AppThemeOption.MATERIAL_YOU, AppThemeOption.FINTECH_NEOBANK -> FintechNeoBankPalette
    AppThemeOption.CYBER_CLEAN -> CyberCleanPalette
    AppThemeOption.WARM_MINIMALISM -> WarmMinimalismPalette
    AppThemeOption.DOPAMINE_PASTEL -> DopaminePastelPalette
    AppThemeOption.TECH_MINIMALIST -> TechMinimalistPalette
    AppThemeOption.PACIFIC_OCEAN -> PacificOceanPalette
    AppThemeOption.BOTANICAL_SAGE -> BotanicalSagePalette
    AppThemeOption.CORAL_SUNSET -> CoralSunsetPalette
    AppThemeOption.GRAPHITE_GOLD -> GraphiteGoldPalette
}

fun resolvePreviewSwatch(
    option: AppThemeOption,
    darkTheme: Boolean,
    dynamicColorScheme: ColorScheme? = null
): ThemePreviewSwatch {
    if (option == AppThemeOption.MATERIAL_YOU && dynamicColorScheme != null) {
        return ThemePreviewSwatch(
            background = dynamicColorScheme.background,
            card = dynamicColorScheme.surfaceContainerLow,
            primary = dynamicColorScheme.primary,
            secondary = dynamicColorScheme.secondary
        )
    }
    val palette = paletteFor(option)
    return if (darkTheme) palette.darkPreview else palette.lightPreview
}

internal fun resolveEffectiveThemeOption(
    themeOption: AppThemeOption,
    dynamicColor: Boolean
): AppThemeOption = if (!dynamicColor && themeOption == AppThemeOption.MATERIAL_YOU) {
    AppThemeOption.Fallback
} else {
    themeOption
}

private val CuadraCasaShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun CuadraCasaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    themeOption: AppThemeOption = AppThemeOption.Default,
    dynamicColor: Boolean = (themeOption == AppThemeOption.MATERIAL_YOU),
    content: @Composable () -> Unit
) {
    val effectiveOption = resolveEffectiveThemeOption(
        themeOption = themeOption,
        dynamicColor = dynamicColor
    )
    val palette = paletteFor(effectiveOption)
    val colorScheme = when {
        effectiveOption == AppThemeOption.MATERIAL_YOU &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> palette.darkColorScheme

        else -> palette.lightColorScheme
    }
    val financialColors = if (darkTheme) {
        palette.darkFinancialColors
    } else {
        palette.lightFinancialColors
    }

    val appContext = LocalContext.current.applicationContext
    val reducedMotionEnabled by produceState(initialValue = false, key1 = appContext) {
        value = withContext(Dispatchers.IO) {
            val scale = runCatching {
                Settings.Global.getFloat(
                    appContext.contentResolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f
                )
            }.getOrDefault(1f)
            scale == 0f
        }
    }

    CompositionLocalProvider(
        LocalFinancialColors provides financialColors,
        LocalReducedMotionEnabled provides reducedMotionEnabled
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CuadraCasaTypography,
            shapes = CuadraCasaShapes,
            content = content
        )
    }
}
