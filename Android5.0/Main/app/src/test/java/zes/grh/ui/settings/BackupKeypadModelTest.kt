package zes.grh.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.ui.launcher.BackupCatalog
import zes.grh.ui.launcher.BackupGroup
import zes.grh.ui.launcher.BackupLeaf
import zes.grh.ui.launcher.BackupParts

/**
 * Pure-JVM coverage for the keypad-first backup picker model.
 *
 * [BackupChoiceTree] must reproduce the legacy touch tree (groups -> composite sections ->
 * leaves, including composite clock/padding/opacity fields and split multi-key leaves), and
 * [BackupSelectionState] must provide D-pad wrap, expand/collapse, tri-state group selection,
 * select-all/invert/clear and the "partial group + OK selects all" checkbox semantics.
 */
class BackupKeypadModelTest {

    // ------------------------------------------------------------------ synthetic tree

    private val plain = BackupLeaf("g.plain", 101, listOf("plain"))
    private val comp = BackupLeaf("g.comp", 102, listOf("comp"))
    private val multiA = BackupLeaf("g.multi/k1", 103, listOf("k1"), section = "g.multi/part")
    private val multiB = BackupLeaf("g.multi/k2", 103, listOf("k2"), section = "g.multi/part")
    private val pad = BackupLeaf("g.pad", 105, listOf("widgets.clock.padding.2x2"))
    private val item = BackupLeaf("g.item", 104, listOf("item"), sensitive = true)

    private val group = BackupGroup("g", 100, listOf(plain, comp, multiA, multiB, pad, item))

    private val available: Set<String> = linkedSetOf(
        "g.plain",
        "g.comp#0.x", "g.comp#0.y", "g.comp#2.x",
        "g.multi/k1", "g.multi/k2",
        "g.pad#edge.left", "g.pad#edge.right",
        "g.item#item.com.foo"
    )

    private fun tree() = BackupChoiceTree.build(available, listOf(group))

    private fun state(
        initial: Set<String> = available,
        expanded: Set<String> = emptySet(),
        index: Int = 0
    ) = BackupSelectionState(available, tree(), initial, expanded, index)

    @Test
    fun treeReproducesLegacyGroupSectionLeafPreorder() {
        val nodes = tree().nodes
        val expectedKeys = listOf(
            "G:g",
            "L:g.plain",
            "S:g.comp#0", "L:g.comp#0.x", "L:g.comp#0.y",
            "S:g.comp#2", "L:g.comp#2.x",
            "S:g.multi/part", "L:g.multi/k1", "L:g.multi/k2",
            "S:g.pad#edge", "L:g.pad#edge.left", "L:g.pad#edge.right",
            "S:g.item#item", "L:g.item#item.com.foo"
        )
        assertEquals(expectedKeys, nodes.map { it.key })
        assertEquals(expectedKeys.size, nodes.size)

        val root = nodes.first()
        assertEquals(BackupChoiceTree.Kind.GROUP, root.kind)
        assertEquals(0, root.depth)
        assertNull(root.parentKey)
        assertEquals(100, root.titleRes)
        assertFalse(root.sensitive)
        assertEquals(available, root.leafIds.toSet())
        assertEquals(available.size, root.leafIds.size)

        // Direct leaves keep their catalogue title.
        val plainNode = nodes.first { it.key == "L:g.plain" }
        assertEquals(BackupChoiceTree.Kind.LEAF, plainNode.kind)
        assertEquals(1, plainNode.depth)
        assertEquals("G:g", plainNode.parentKey)
        assertEquals(101, plainNode.titleRes)
        assertNull(plainNode.rawTitle)
        assertNull(plainNode.fieldKey)
        assertEquals(listOf("g.plain"), plainNode.leafIds)
        assertEquals("g.plain", plainNode.choiceId)

        // Composite clock block sections get the 1-based block suffix and field labels.
        val clock0 = nodes.first { it.key == "S:g.comp#0" }
        assertEquals(BackupChoiceTree.Kind.SECTION, clock0.kind)
        assertEquals(1, clock0.depth)
        assertEquals(102, clock0.titleRes)
        assertEquals("1", clock0.sectionSuffix)
        assertEquals(listOf("g.comp#0.x", "g.comp#0.y"), clock0.leafIds)
        assertEquals("x", nodes.first { it.key == "L:g.comp#0.x" }.fieldKey)
        assertEquals("G:g", clock0.parentKey)

        val clock2 = nodes.first { it.key == "S:g.comp#2" }
        assertEquals("3", clock2.sectionSuffix)
        assertEquals(listOf("g.comp#2.x"), clock2.leafIds)

        // Split multi-key leaves share the "/" family suffix and keep field names.
        val multiSection = nodes.first { it.key == "S:g.multi/part" }
        assertEquals("part", multiSection.sectionSuffix)
        assertEquals(103, multiSection.titleRes)
        assertEquals(listOf("g.multi/k1", "g.multi/k2"), multiSection.leafIds)
        assertEquals("k1", nodes.first { it.key == "L:g.multi/k1" }.fieldKey)
        assertEquals("k2", nodes.first { it.key == "L:g.multi/k2" }.fieldKey)

        // Padding section keeps the legacy first-key suffix; its leaves are edge fields.
        val padSection = nodes.first { it.key == "S:g.pad#edge" }
        assertEquals("2x2", padSection.sectionSuffix)
        assertEquals(listOf("g.pad#edge.left", "g.pad#edge.right"), padSection.leafIds)
        assertEquals("left", nodes.first { it.key == "L:g.pad#edge.left" }.fieldKey)
        assertEquals("right", nodes.first { it.key == "L:g.pad#edge.right" }.fieldKey)

        // Per-application opacity items use the raw item text and null suffix.
        val itemSection = nodes.first { it.key == "S:g.item#item" }
        assertNull(itemSection.sectionSuffix)
        val itemLeaf = nodes.first { it.key == "L:g.item#item.com.foo" }
        assertEquals("com.foo", itemLeaf.rawTitle)
        assertTrue(itemLeaf.sensitive)
        assertTrue(itemSection.leafIds.single() == "g.item#item.com.foo")
    }

    @Test
    fun unknownChoicesAndEmptyGroupsAreIgnoredButAllKnownChoicesSurvive() {
        val withUnknown = BackupChoiceTree.build(available + "nowhere.missing", listOf(
            BackupGroup("empty", 77, listOf(BackupLeaf("x", 1, listOf("x")))),
            group
        ))
        assertEquals(available, withUnknown.nodes.flatMap { it.leafIds }.toSet())
        assertFalse(withUnknown.nodes.any { it.key.contains("empty") })
        assertFalse(withUnknown.nodes.any { it.choiceId == "nowhere.missing" })

        val empty = BackupChoiceTree.build(emptySet(), listOf(group))
        assertTrue(empty.nodes.isEmpty())
        assertTrue(empty.visible(setOf("G:g")).isEmpty())
    }

    @Test
    fun visibilityRequiresEveryAncestorToBeExpanded() {
        val t = tree()
        assertEquals(listOf("G:g"), t.visible(emptySet()).map { it.key })
        assertEquals(
            listOf("G:g", "L:g.plain", "S:g.comp#0", "S:g.comp#2", "S:g.multi/part", "S:g.pad#edge", "S:g.item#item"),
            t.visible(setOf("G:g")).map { it.key }
        )
        assertEquals(
            listOf("G:g", "L:g.plain", "S:g.comp#0", "L:g.comp#0.x", "L:g.comp#0.y", "S:g.comp#2",
                "S:g.multi/part", "S:g.pad#edge", "S:g.item#item"),
            t.visible(setOf("G:g", "S:g.comp#0")).map { it.key }
        )
        // A child expansion without its parent stays hidden.
        assertEquals(listOf("G:g"), t.visible(setOf("S:g.comp#0")).map { it.key })
        assertEquals(14, t.visible(setOf("G:g", "S:g.comp#0", "S:g.multi/part", "S:g.pad#edge", "S:g.item#item")).size)
        assertEquals(15, t.visible(setOf("G:g", "S:g.comp#0", "S:g.comp#2", "S:g.multi/part", "S:g.pad#edge", "S:g.item#item")).size)
    }

    // ------------------------------------------------------------------ state: navigation

    @Test
    fun moveWrapsBothDirectionsAcrossEveryVisibleRow() {
        val s = state(expanded = setOf("G:g"), index = 0)
        assertEquals(7, s.visible.size)
        assertTrue(s.move(-1))
        assertEquals(6, s.index)
        assertTrue(s.move(1))
        assertEquals(0, s.index)
        assertTrue(s.move(1))
        assertEquals(1, s.index)
        assertFalse(s.move(0))
        assertTrue(s.move(6))
        assertEquals(0, s.index)
        assertFalse(s.focus(-1))
        assertFalse(s.focus(7))
        assertTrue(s.focus(5))
        assertEquals("S:g.pad#edge", s.current?.key)
        assertEquals(5, s.index)
    }

    @Test
    fun rightExpandsThenEntersFirstChildAndLeftCollapsesOrReturnsToParent() {
        val s = state()
        assertEquals("G:g", s.current?.key)
        assertTrue(s.expandRight())
        assertEquals(7, s.visible.size)
        assertEquals("G:g", s.current?.key)
        // Right again on an already-expanded group steps into its first child.
        assertTrue(s.expandRight())
        assertEquals("L:g.plain", s.current?.key)
        assertFalse(s.expandRight()) // leaf has no children
        // Left from a leaf moves to the parent branch without collapsing it.
        assertTrue(s.collapseLeft())
        assertEquals("G:g", s.current?.key)
        assertTrue(s.isExpanded("G:g"))
        // Left from an expanded branch collapses it and keeps focus on the branch.
        assertTrue(s.collapseLeft())
        assertEquals("G:g", s.current?.key)
        assertEquals(1, s.visible.size)
        assertFalse(s.collapseLeft()) // top-level collapsed branch has nowhere to go
    }

    @Test
    fun sectionExpansionAndCollapseKeepFocusOnTheBranch() {
        val s = state(expanded = setOf("G:g"))
        val sectionRow = s.visible.indexOfFirst { it.key == "S:g.comp#0" }
        assertTrue(s.focus(sectionRow))
        assertTrue(s.expandRight())
        assertEquals("S:g.comp#0", s.current?.key)
        assertEquals(9, s.visible.size)
        assertTrue(s.isExpanded("S:g.comp#0"))
        assertTrue(s.expandRight())
        assertEquals("L:g.comp#0.x", s.current?.key)
        assertTrue(s.collapseLeft())
        assertEquals("S:g.comp#0", s.current?.key)
        assertTrue(s.collapseLeft())
        assertEquals("S:g.comp#0", s.current?.key)
        assertEquals(7, s.visible.size)
        // Collapsed section: Left returns to its parent group.
        assertTrue(s.collapseLeft())
        assertEquals("G:g", s.current?.key)
    }

    // ------------------------------------------------------------------ state: selection

    @Test
    fun selectionStartsFullAndTriStateTogglesMatchLegacyCheckboxSemantics() {
        val s = state()
        val root = s.visible.single()
        assertEquals(available, s.chosen())
        assertEquals(available.size, s.selectedCount)
        assertEquals(BackupChoiceTree.TriState.ALL, s.state(root))
        assertEquals(available.size, s.count(root))

        // Leaf toggle removes exactly one choice; the parent becomes partial.
        val rootExpanded = state(expanded = setOf("G:g"))
        val plainRow = rootExpanded.visible.indexOfFirst { it.key == "L:g.plain" }
        assertTrue(rootExpanded.focus(plainRow))
        assertTrue(rootExpanded.toggle())
        assertEquals(available - "g.plain", rootExpanded.chosen())
        val groupNode = rootExpanded.visible.first()
        assertEquals(BackupChoiceTree.TriState.PARTIAL, rootExpanded.state(groupNode))
        assertEquals(available.size - 1, rootExpanded.count(groupNode))

        // OK on a partial group selects every descendant (legacy checkbox click behaviour).
        assertTrue(rootExpanded.focus(0))
        assertTrue(rootExpanded.toggle())
        assertEquals(available, rootExpanded.chosen())
        assertEquals(BackupChoiceTree.TriState.ALL, rootExpanded.state(groupNode))

        // OK on a fully selected group clears every descendant.
        assertTrue(rootExpanded.toggle())
        assertTrue(rootExpanded.chosen().isEmpty())
        assertEquals(BackupChoiceTree.TriState.NONE, rootExpanded.state(groupNode))
        assertTrue(rootExpanded.toggle())
        assertEquals(available, rootExpanded.chosen())
    }

    @Test
    fun sectionAndLeafTogglesOnlyAffectTheirOwnSubtree() {
        val s = state(expanded = setOf("G:g", "S:g.comp#0"))
        val sectionRow = s.visible.indexOfFirst { it.key == "S:g.comp#0" }
        assertTrue(s.focus(sectionRow))
        assertTrue(s.toggle())
        assertEquals(available - "g.comp#0.x" - "g.comp#0.y", s.chosen())
        assertEquals(BackupChoiceTree.TriState.NONE, s.state(s.current!!))
        assertEquals(2, s.current!!.leafIds.size)
        assertTrue("g.comp#2.x" in s.chosen())
        assertTrue("g.plain" in s.chosen())

        val section = s.current!!
        assertTrue(s.toggle())
        assertEquals(available, s.chosen())
        assertEquals(BackupChoiceTree.TriState.ALL, s.state(section))

        // A single composite leaf toggles itself only.
        val leafRow = s.visible.indexOfFirst { it.key == "L:g.comp#0.y" }
        assertTrue(s.focus(leafRow))
        assertTrue(s.toggle())
        assertEquals(available - "g.comp#0.y", s.chosen())
        assertEquals(BackupChoiceTree.TriState.PARTIAL, s.state(section))
        assertFalse(s.toggleAt(-1))
        assertFalse(s.toggleAt(999))
    }

    @Test
    fun selectAllInvertAndClearOperateOnlyOnAvailableChoices() {
        val s = state(initial = setOf("g.plain", "not-available"))
        assertEquals(setOf("g.plain"), s.chosen())
        assertFalse("not-available" in s.chosen())

        s.invert()
        assertEquals(available - "g.plain", s.chosen())

        s.clear()
        assertTrue(s.chosen().isEmpty())
        assertEquals(BackupChoiceTree.TriState.NONE, s.state(s.visible.first()))

        s.selectAll()
        assertEquals(available, s.chosen())

        s.invert()
        assertTrue(s.chosen().isEmpty())
        s.invert()
        assertEquals(available, s.chosen())
    }

    @Test
    fun expandedCopyIsIsolatedAndInitialExpansionIsHonoured() {
        val s = state(expanded = setOf("G:g"), index = 2)
        assertEquals("S:g.comp#0", s.current?.key)
        val copy = s.expanded()
        assertTrue("G:g" in copy)
        assertFalse(s.isExpanded("S:g.comp#0"))
        s.expandRight()
        assertTrue(s.isExpanded("S:g.comp#0"))
        assertFalse("expanded() must return a defensive copy", "S:g.comp#0" in copy)
    }

    // ------------------------------------------------------------------ real catalogue

    @Test
    fun realCatalogueTreeCoversEveryAvailableChoiceExactlyOnce() {
        val all = BackupParts.choices(BackupCatalog.allIds, emptyMap<String, Any>())
        assertTrue("expected a realistic choice set, got ${all.size}", all.size > 60)
        val t = BackupChoiceTree.build(all, BackupCatalog.groups)

        val leafNodes = t.nodes.filter { it.kind == BackupChoiceTree.Kind.LEAF }
        val leafChoices = leafNodes.mapNotNull { it.choiceId }
        assertEquals("every available choice must be rendered once", all, leafChoices.toSet())
        assertEquals("choice ids must be unique", all.size, leafChoices.size)
        assertTrue(leafNodes.all { it.leafIds == listOf(it.choiceId) })

        val groupNodes = t.nodes.filter { it.kind == BackupChoiceTree.Kind.GROUP }
        assertEquals(BackupCatalog.groups.count { g -> g.leaves.any { it.id in all } }, groupNodes.size)
        assertEquals(all, groupNodes.flatMap { it.leafIds }.toSet())

        // Parents must precede children and the depth grows by exactly one per branch level.
        val seen = HashSet<String>()
        for (node in t.nodes) {
            if (node.parentKey == null) {
                assertEquals(0, node.depth)
                assertEquals(BackupChoiceTree.Kind.GROUP, node.kind)
            } else {
                val parent = t.node(node.parentKey!!)
                assertNotNull("parent must exist and precede ${node.key}", parent)
                assertTrue("parent must precede ${node.key}", node.parentKey!! in seen)
                assertEquals(parent!!.depth + 1, node.depth)
                assertEquals(parent.key, node.parentKey)
            }
            assertTrue("duplicate node key ${node.key}", seen.add(node.key))
        }

        // Every composite section's leafIds are exactly its direct leaf children.
        for (section in t.nodes.filter { it.kind == BackupChoiceTree.Kind.SECTION }) {
            val children = t.nodes.filter { it.parentKey == section.key }
            assertTrue("section ${section.key} has no leaves", children.isNotEmpty())
            assertTrue(children.all { it.kind == BackupChoiceTree.Kind.LEAF || it.kind == BackupChoiceTree.Kind.SECTION })
            assertEquals(section.leafIds.toSet(), children.flatMap { it.leafIds }.toSet())
            assertEquals(section.leafIds.size, children.flatMap { it.leafIds }.size)
        }

        // Both real composite kinds are represented: clock blocks and per-edge clock padding.
        assertTrue(t.nodes.any { it.kind == BackupChoiceTree.Kind.SECTION && it.key.startsWith("S:widgets.clock2#0") })
        assertTrue(t.nodes.any { it.kind == BackupChoiceTree.Kind.SECTION && it.key.contains("#edge") })
        val clockSection = t.nodes.first { it.key.startsWith("S:widgets.clock2#0") }
        assertEquals("1", clockSection.sectionSuffix)
        assertTrue(clockSection.leafIds.isNotEmpty())
    }
}
