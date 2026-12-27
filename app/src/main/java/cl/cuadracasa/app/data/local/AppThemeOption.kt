package cl.cuadracasa.app.data.local

/**
 * Catálogo de paletas de color disponibles en CuadraCasa.
 *
 * [MATERIAL_YOU] es la opción predeterminada (usa colores dinámicos en Android 12+
 * y cae a [FINTECH_NEOBANK] en versiones anteriores).
 */
enum class AppThemeOption(val storageValue: String, val displayName: String) {
    MATERIAL_YOU("material_you", "Material You"),
    FINTECH_NEOBANK("fintech_neobank", "Fintech Neo-Bank"),
    CYBER_CLEAN("cyber_clean", "Cyber-Clean Dark"),
    WARM_MINIMALISM("warm_minimalism", "Minimalismo Cálido"),
    DOPAMINE_PASTEL("dopamine_pastel", "Dopamina Pastel"),
    TECH_MINIMALIST("tech_minimalist", "Tech Minimalista"),
    PACIFIC_OCEAN("pacific_ocean", "Océano Pacífico"),
    BOTANICAL_SAGE("botanical_sage", "Salvia Botánico"),
    CORAL_SUNSET("coral_sunset", "Atardecer Coral"),
    GRAPHITE_GOLD("graphite_gold", "Grafito & Oro");

    companion object {
        val Default: AppThemeOption = MATERIAL_YOU
        val Fallback: AppThemeOption = FINTECH_NEOBANK

        fun fromStorageValue(value: String?): AppThemeOption =
            entries.firstOrNull { it.storageValue.equals(value, ignoreCase = true) }
                ?: Default
    }
}
