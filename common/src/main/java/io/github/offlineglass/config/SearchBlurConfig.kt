package io.github.offlineglass.config

enum class SearchBlurMode(val value: Int) {
    COLOR_OS(0), SKETCH(1),
}

data class SearchBlurConfig(
    val mode: SearchBlurMode = SearchBlurMode.COLOR_OS,
    val strengthPercent: Int = 100,
) {
    val strength: Float get() = strengthPercent.coerceIn(0, 100) / 100f

    fun write(int: (String, Int) -> Unit) {
        int(KEY_MODE, mode.value)
        int(KEY_STRENGTH, strengthPercent.coerceIn(0, 100))
    }

    companion object {
        private const val KEY_MODE = "search_blur_mode"
        private const val KEY_STRENGTH = "search_blur_strength"

        fun read(int: (String, Int) -> Int, defaults: SearchBlurConfig = SearchBlurConfig()): SearchBlurConfig {
            val mode = int(KEY_MODE, defaults.mode.value)
            return SearchBlurConfig(
                SearchBlurMode.entries.firstOrNull { it.value == mode } ?: defaults.mode,
                int(KEY_STRENGTH, defaults.strengthPercent).coerceIn(0, 100),
            )
        }
    }
}
