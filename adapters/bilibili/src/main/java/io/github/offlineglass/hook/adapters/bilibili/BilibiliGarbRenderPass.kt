package io.github.offlineglass.hook.adapters.bilibili

import java.util.IdentityHashMap

/** Reuses renderer copies during one native callback and keeps their official source. */
internal class BilibiliGarbRenderPass(private val masks: Int) {
    private val origins = IdentityHashMap<Any, Any>()
    private val variants = IdentityHashMap<Any, MutableMap<Int, Any>>()

    fun render(value: Any, requested: Int, create: (Any, Int) -> Any): Any {
        val source = origins[value] ?: value
        val mask = requested and masks
        if (mask == 0) return source
        return variants.getOrPut(source) { mutableMapOf() }.getOrPut(mask) {
            create(source, mask).also { if (it !== source) origins[it] = source }
        }
    }
}

/** A pending worker result can publish only while its request still owns the generation. */
internal class BilibiliGarbRequests {
    private var generation = 0L

    @Synchronized fun next(): Long = ++generation

    @Synchronized fun current(request: Long): Boolean = generation == request

    @Synchronized fun publish(request: Long, apply: () -> Unit) {
        if (generation == request) apply()
    }
}
