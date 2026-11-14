package io.github.offlineglass.rendering

/** A retained wrapper references live child RenderNodes; child pixels are never cached here. */
internal data class RetainedBackdropKey(
    val source: Any,
    val width: Int,
    val height: Int,
    val translationX: Float,
    val translationY: Float,
    val baseColor: Int? = null,
    val originX: Int = 0,
    val originY: Int = 0,
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0,
    val sourceScrollX: Int = 0,
    val sourceScrollY: Int = 0,
    val sourceLayoutHash: Int = 0,
    val sourceSampleOffsetY: Int = 0,
)
