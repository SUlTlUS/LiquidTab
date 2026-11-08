package io.github.offlineglass.hook.adapters.taptap

/** Route order is supplied by TapTap; child replacement must preserve that mapping. */
internal object TaptapTabs {
    fun valid(routes: List<String>, tags: List<String?>): Boolean =
        routes.size in 2..7 && routes.size == tags.size &&
            routes.all { it.isNotBlank() } && routes.distinct().size == routes.size &&
            routes.indices.all { tags[it] == routes[it] }

    fun selected(routes: List<String>, current: String?): Int? =
        routes.indexOf(current).takeIf { it >= 0 }
}
