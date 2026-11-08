package io.github.offlineglass.hook.adapters

import org.junit.Assert.*
import org.junit.Test

class VirtualNavigationLabelsTest {
    private val allowed = setOf("Device", "Assist", "Mine", "Cloud")
    private fun node(id: Int, parent: Int?, label: String? = null, click: Boolean = false) =
        VirtualNavigationNode(id, parent, listOfNotNull(label),
            VirtualNavigationBounds(0, 730, 100, 790), click, id == 10)

    @Test fun composeImageAndTextLeavesKeepTheirNativeParentActionAndBounds() {
        val action = node(10, -1, click = true)
        val nodes = listOf(node(-1, null), action, node(11, 10),
            node(12, 11, "Device"), node(13, 11, "Device"))
        val tab = VirtualNavigationLabels.resolve(nodes, allowed).single()
        assertEquals(10, tab.id)
        assertEquals(action.bounds, tab.bounds)
        assertTrue(tab.selected)
        assertEquals(listOf("Device"), tab.labels)
    }

    @Test fun siblingsProduceThreeOrFourActionsWithoutChangingNativeIdentity() {
        for (labels in listOf(listOf("Device", "Assist", "Mine"), listOf("Device", "Cloud", "Assist", "Mine"))) {
            val nodes = labels.flatMapIndexed { index, label ->
                listOf(node(10 + index, -1, click = true), node(20 + index, 10 + index, label))
            }
            val tabs = VirtualNavigationLabels.resolve(nodes, allowed)
            assertEquals(labels, tabs.map { it.labels.single() })
            assertEquals(labels.indices.map { 10 + it }, tabs.map { it.id })
        }
    }

    @Test fun neverUsesOneOuterPageActionForSeveralTabLabels() {
        assertTrue(VirtualNavigationLabels.resolve(listOf(node(1, null, click = true),
            node(2, 1, "Device"), node(3, 1, "Mine")), allowed).isEmpty())
    }

    @Test fun nestedActionsStopLabelPropagationAtTheNearestClickableNode() {
        val tabs = VirtualNavigationLabels.resolve(listOf(node(1, null, click = true),
            node(2, 1, click = true), node(3, 2, "Assist")), allowed)
        assertEquals(2, tabs.single().id)
    }

    @Test fun missingOrCyclicParentsAndUnrelatedLabelsDoNotInventActions() {
        assertTrue(VirtualNavigationLabels.resolve(listOf(node(1, 2, "Device"),
            node(2, 1), node(3, 99, "Mine"), node(4, null, "Disconnect", true)), allowed).isEmpty())
    }

    @Test fun ownLabelsStillWorkAndConflictingDescriptionsAreRejected() {
        val own = node(1, null, "Device", true)
        assertEquals(listOf("Device"), VirtualNavigationLabels.resolve(listOf(own), allowed).single().labels)
        assertTrue(VirtualNavigationLabels.resolve(listOf(own.copy(labels = listOf("Device", "Mine"))), allowed).isEmpty())
    }
}
