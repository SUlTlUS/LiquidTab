package io.github.offlineglass.hook.adapters

internal data class VirtualNavigationBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val centerY get() = (top + bottom) / 2
}

internal data class VirtualNavigationNode(
    val id: Int,
    val parentId: Int?,
    val labels: List<String>,
    val bounds: VirtualNavigationBounds,
    val clickable: Boolean,
    val selected: Boolean,
)

/** Keep actions/bounds on the native clickable ancestor, not its text/image leaf. */
internal object VirtualNavigationLabels {
    fun resolve(nodes: List<VirtualNavigationNode>, allowed: Set<String>): List<VirtualNavigationNode> {
        val byId = nodes.associateBy { it.id }
        val labelsByAction = LinkedHashMap<Int, MutableSet<String>>()
        for (node in nodes) {
            val labels = node.labels.flatMap { label ->
                allowed.filter { label == it || label.startsWith("$it,") }
            }
            if (labels.isEmpty()) continue
            var action: VirtualNavigationNode? = node
            val visited = HashSet<Int>()
            while (action != null && visited.add(action.id)) {
                if (action.clickable) {
                    labelsByAction.getOrPut(action.id) { linkedSetOf() }.addAll(labels)
                    break
                }
                action = action.parentId?.let(byId::get)
            }
        }
        return labelsByAction.mapNotNull { (id, labels) ->
            val label = labels.singleOrNull() ?: return@mapNotNull null
            byId.getValue(id).copy(labels = listOf(label))
        }
    }
}

/** Require a full, unambiguous selected bottom row before touching native pixels. */
internal object VirtualNavigationRowPolicy {
    fun valid(bounds: List<VirtualNavigationBounds>, selectedCount: Int, root: VirtualNavigationBounds,
        density: Float, min: Int, max: Int): Boolean {
        if (bounds.size !in min..max || selectedCount != 1 || root.width <= 0 || root.height <= 0) return false
        if (bounds.any { it.width < 24 * density || it.height !in (24 * density).toInt()..(132 * density).toInt() }) return false
        if (bounds.any { it.left < root.left - 2 * density || it.right > root.right + 2 * density }) return false
        val top = bounds.minOf { it.top }; val bottom = bounds.maxOf { it.bottom }
        if (top < root.top + root.height * .60f || bottom > root.bottom + 2 * density) return false
        if (bounds.maxOf { it.centerY } - bounds.minOf { it.centerY } > 18 * density) return false
        if (bounds.last().right - bounds.first().left < root.width * .55f) return false
        return bounds.zipWithNext().all { (a, b) -> a.right <= b.left + 4 * density }
    }
    fun sameAction(beforeId: Int, beforeLabel: String, nowId: Int, nowLabel: String) =
        beforeId == nowId && beforeLabel == nowLabel
}

internal object VirtualNavigationPixels {
    /** Infer appearance only from a validated opaque native panel, before removing it. */
    fun isDarkPanel(color: Int): Boolean? {
        if (color ushr 24 < 248) return null
        val luminance = .2126f * (color ushr 16 and 255) + .7152f * (color ushr 8 and 255) + .0722f * (color and 255)
        return luminance < 128f
    }

    fun removeFlatPanel(width: Int, height: Int, pixels: IntArray, unmatte: Boolean = false): Boolean {
        if (width <= 0 || height <= 0 || pixels.size != width * height) return false
        val corners = intArrayOf(pixels[0], pixels[width - 1], pixels[(height - 1) * width], pixels.last())
        fun similar(a: Int, b: Int): Boolean = (0..3).all { shift ->
            kotlin.math.abs((a ushr (shift * 8) and 255) - (b ushr (shift * 8) and 255)) <= 3
        }
        val background = corners[0]
        if (background ushr 24 <= 8) {
            if (corners.any { it ushr 24 > 8 }) return false
        } else if (corners.any { !similar(it, background) }) return false
        var foreground = 0
        var backgroundCount = 0
        pixels.indices.forEach { i ->
            if (similar(pixels[i], background) || background ushr 24 <= 8 && pixels[i] ushr 24 <= 8) {
                pixels[i] = 0
                backgroundCount++
            }
            else if (pixels[i] ushr 24 > 8) {
                foreground++
                if (unmatte && background ushr 24 == 255) pixels[i] = removeMatte(pixels[i], background)
            }
        }
        return foreground >= 8 && backgroundCount >= pixels.size / 2
    }

    /** Recover edge coverage so native antialias pixels do not carry a white/dark fringe. */
    private fun removeMatte(pixel: Int, background: Int): Int {
        var coverage = 0f
        for (shift in 16 downTo 0 step 8) {
            val c = pixel ushr shift and 255
            val b = background ushr shift and 255
            val delta = if (c > b) (c - b).toFloat() / (255 - b) else if (c < b) (b - c).toFloat() / b else 0f
            coverage = maxOf(coverage, delta)
        }
        if (coverage <= 0f) return 0
        var result = ((pixel ushr 24) * coverage + .5f).toInt().coerceIn(0, 255) shl 24
        for (shift in 16 downTo 0 step 8) {
            val c = pixel ushr shift and 255
            val b = background ushr shift and 255
            val foreground = ((c - b * (1f - coverage)) / coverage + .5f).toInt().coerceIn(0, 255)
            result = result or (foreground shl shift)
        }
        return result
    }
}
