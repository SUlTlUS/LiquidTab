package io.github.offlineglass.hook.adapters.heybox

/** Transparent native chrome is not a black page surface. */
internal object HeyboxSurfaceColors {
    fun resolve(content: Int?, navigation: Int?, theme: Int?, dark: Boolean): Int =
        opaque(content) ?: opaque(navigation) ?: opaque(theme) ?:
            if (dark) 0xff121212.toInt() else 0xffffffff.toInt()

    private fun opaque(color: Int?): Int? = color?.takeIf { it ushr 24 == 0xff }
}
