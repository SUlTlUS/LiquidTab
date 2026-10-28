package io.github.offlineglass.hook.adapters.netease

internal object NeteaseHomeCategories {
    private val allowed = setOf("心动", "推荐", "音乐", "播客", "听书")

    fun visibleSlots(labels: List<String?>): List<Boolean>? {
        val matches = labels.map { it?.trim() in allowed }
        // Wait for native labels to populate before changing an empty strip.
        return matches.takeIf { it.any { allowed -> allowed } }
    }
}
