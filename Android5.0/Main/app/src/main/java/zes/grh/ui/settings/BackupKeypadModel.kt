package zes.grh.ui.settings

import zes.grh.ui.launcher.BackupGroup
import zes.grh.ui.launcher.BackupLeaf
import zes.grh.ui.launcher.BackupParts

/**
 * Pure-JVM selection tree behind the keypad-first backup export / restore picker.
 *
 * The old touch dialog built an expandable selection tree from [BackupParts] choices. This model
 * reproduces exactly the same hierarchy without any Android dependency so the D-pad navigation,
 * tri-state selection and expand / collapse behaviour can be unit-tested on the JVM:
 *
 *  - every catalogue group that owns at least one available choice is a top-level [Node];
 *  - composite choices (clock blocks, clock padding, tile opacity) become collapsible section
 *    nodes with the same titles/suffixes the old dialog rendered;
 *  - split multi-key leaves (lockscreen parts, weather keys, ...) keep the old group and field
 *    labels, so no selectable choice is lost.
 *
 * [BackupSelectionState] owns the focus row, expanded nodes and selected choice set. Its
 * mutations mirror the old checkbox semantics: a group is "all" when every descendant choice
 * is selected, "partial" for some, and toggling a partial group selects the entire group.
 */
internal object BackupChoiceTree {

    enum class Kind { GROUP, SECTION, LEAF }

    enum class TriState { NONE, PARTIAL, ALL }

    /**
     * One focusable row. [leafIds] contains every selectable choice covered by this node
     * (for a leaf that is exactly [choiceId]); [titleRes] / [rawTitle] / [fieldKey] tell the UI
     * how to render the legacy label without moving resource lookup into this pure model.
     */
    data class Node(
        val key: String,
        val parentKey: String?,
        val depth: Int,
        val kind: Kind,
        val leafIds: List<String>,
        val choiceId: String? = null,
        val titleRes: Int = 0,
        val rawTitle: String? = null,
        val fieldKey: String? = null,
        val sectionSuffix: String? = null,
        val sensitive: Boolean = false
    ) {
        val expandable: Boolean get() = kind != Kind.LEAF
    }

    data class Tree(val nodes: List<Node>) {
        private val byKey: Map<String, Node> = nodes.associateBy { it.key }

        fun node(key: String): Node? = byKey[key]

        /** Pre-order nodes whose complete ancestor chain is currently expanded. */
        fun visible(expanded: Set<String>): List<Node> {
            if (nodes.isEmpty()) return emptyList()
            val out = ArrayList<Node>(nodes.size)
            for (node in nodes) {
                var parentKey = node.parentKey
                var shown = true
                while (parentKey != null) {
                    if (parentKey !in expanded) {
                        shown = false
                        break
                    }
                    parentKey = byKey[parentKey]?.parentKey
                }
                if (shown) out += node
            }
            return out
        }
    }

    /** Builds the same hierarchy the legacy touch backup tree showed for [available]. */
    fun build(available: Set<String>, groups: List<BackupGroup>): Tree {
        val nodes = ArrayList<Node>()
        if (available.isNotEmpty()) {
            val choices = available.groupBy(BackupParts::parent)
            for (group in groups) {
                val leaves = group.leaves.flatMap { leaf ->
                    choices[leaf.id].orEmpty().map { id ->
                        if (id == leaf.id) leaf
                        else leaf.copy(
                            id = id,
                            section = leaf.id + "#" + id.substringAfter('#').substringBefore('.')
                        )
                    }
                }
                if (leaves.isEmpty()) continue
                addGroup(nodes, group, leaves)
            }
        }
        return Tree(nodes)
    }

    private fun addGroup(out: MutableList<Node>, group: BackupGroup, leaves: List<BackupLeaf>) {
        val groupKey = "G:" + group.id
        out += Node(
            key = groupKey,
            parentKey = null,
            depth = 0,
            kind = Kind.GROUP,
            leafIds = leaves.map { it.id },
            titleRes = group.title
        )
        val sections = leaves.groupBy { it.section }
        val rendered = HashSet<String>()
        for (leaf in leaves) {
            val family = leaf.section
            if (family != null) {
                if (rendered.add(family)) {
                    val members = sections.getValue(family).map { it.copy(section = null) }
                    addSection(out, groupKey, leaf.title, family, members)
                }
                continue
            }
            out += leafNode(leaf, groupKey, 1)
        }
    }

    private fun addSection(
        out: MutableList<Node>,
        parentKey: String,
        titleRes: Int,
        family: String,
        leaves: List<BackupLeaf>
    ) {
        val sectionKey = "S:" + family
        out += Node(
            key = sectionKey,
            parentKey = parentKey,
            depth = 1,
            kind = Kind.SECTION,
            leafIds = leaves.map { it.id },
            titleRes = titleRes,
            sectionSuffix = sectionSuffix(family, leaves.firstOrNull())
        )
        for (leaf in leaves) out += leafNode(leaf, sectionKey, 2)
    }

    private fun leafNode(leaf: BackupLeaf, parentKey: String, depth: Int): Node {
        val raw = if ("#item." in leaf.id) leaf.id.substringAfter("#item.") else null
        val field = when {
            raw != null -> null
            '#' in leaf.id -> leaf.id.substringAfterLast('.')
            '/' in leaf.id && leaf.keys.size == 1 -> leaf.keys.single()
            else -> null
        }
        val useTitle = raw == null && field == null
        return Node(
            key = "L:" + leaf.id,
            parentKey = parentKey,
            depth = depth,
            kind = Kind.LEAF,
            leafIds = listOf(leaf.id),
            choiceId = leaf.id,
            titleRes = if (useTitle) leaf.title else 0,
            rawTitle = raw,
            fieldKey = field,
            sensitive = leaf.sensitive
        )
    }

    /**
     * Legacy section label suffix: clock block number, padding edge, lockscreen part family,
     * or nothing for tile-opacity items.
     */
    private fun sectionSuffix(family: String, first: BackupLeaf?): String? = when {
        family.endsWith("#edge") -> first?.keys?.singleOrNull()?.substringAfterLast('.')
        family.endsWith("#item") -> null
        '#' in family -> family.substringAfter('#').toIntOrNull()?.plus(1)?.toString()
        '/' in family -> family.substringAfter('/').substringAfter('.')
        else -> null
    }
}

/**
 * Mutable focus / expansion / selection state for the backup picker. All navigation helpers
 * wrap around the visible row count, so 0..lastIndex is reachable from any position.
 */
internal class BackupSelectionState(
    available: Set<String>,
    val tree: BackupChoiceTree.Tree,
    initial: Set<String> = available,
    expanded: Set<String> = emptySet(),
    startIndex: Int = 0
) {
    val available: Set<String> = available.toSet()
    private val expandedKeys: MutableSet<String> = LinkedHashSet(expanded)
    private var visibleRows: List<BackupChoiceTree.Node> = tree.visible(expandedKeys)
    private var chosen: Set<String> = initial.filterTo(LinkedHashSet()) { it in this.available }

    var index: Int = if (visibleRows.isEmpty()) 0 else startIndex.coerceIn(0, visibleRows.lastIndex)
        private set

    val visible: List<BackupChoiceTree.Node> get() = visibleRows
    val current: BackupChoiceTree.Node? get() = visibleRows.getOrNull(index)
    val selectedCount: Int get() = chosen.size
    val canExpand: Boolean get() = current?.expandable == true
    val canCollapse: Boolean get() {
        val node = current ?: return false
        return node.expandable || node.parentKey != null
    }

    fun chosen(): Set<String> = chosen
    fun expanded(): Set<String> = LinkedHashSet(expandedKeys)
    fun isExpanded(node: BackupChoiceTree.Node): Boolean = node.key in expandedKeys
    fun isExpanded(key: String): Boolean = key in expandedKeys

    /** Moves the focus row, wrapping around so both directions reach every visible row. */
    fun move(delta: Int): Boolean {
        if (visibleRows.isEmpty()) return false
        val next = wrap(index, delta, visibleRows.size)
        val changed = next != index
        index = next
        return changed
    }

    /** Moves focus directly to [row] when it is visible. */
    fun focus(row: Int): Boolean {
        if (row !in visibleRows.indices) return false
        val changed = row != index
        index = row
        return changed
    }

    /** Toggles the focused node: a leaf flips itself, a group/section flips all descendants. */
    fun toggle(): Boolean {
        val node = current ?: return false
        chosen = toggled(node)
        return true
    }

    fun toggleAt(row: Int): Boolean {
        if (row !in visibleRows.indices) return false
        chosen = toggled(visibleRows[row])
        return true
    }

    /** Right: expand a collapsed node, or step into its first child when already expanded. */
    fun expandRight(): Boolean {
        val node = current ?: return false
        if (!node.expandable) return false
        if (node.key !in expandedKeys) {
            expandedKeys += node.key
            visibleRows = tree.visible(expandedKeys)
            return true
        }
        val next = visibleRows.getOrNull(index + 1)
        if (next != null && next.parentKey == node.key) {
            index += 1
            return true
        }
        return false
    }

    /** Left: collapse an expanded node, otherwise move focus up to its parent branch. */
    fun collapseLeft(): Boolean {
        val node = current ?: return false
        if (node.expandable && node.key in expandedKeys) {
            expandedKeys -= node.key
            visibleRows = tree.visible(expandedKeys)
            index = visibleRows.indexOfFirst { it.key == node.key }.coerceAtLeast(0)
            return true
        }
        val parentKey = node.parentKey ?: return false
        val parentIndex = visibleRows.indexOfFirst { it.key == parentKey }
        if (parentIndex < 0) return false
        index = parentIndex
        return true
    }

    fun selectAll() {
        chosen = LinkedHashSet(available)
    }

    fun invert() {
        chosen = available.filterTo(LinkedHashSet()) { it !in chosen }
    }

    fun clear() {
        chosen = emptySet()
    }

    fun count(node: BackupChoiceTree.Node): Int = node.leafIds.count { it in chosen }

    fun state(node: BackupChoiceTree.Node): BackupChoiceTree.TriState {
        val count = count(node)
        return when {
            count <= 0 -> BackupChoiceTree.TriState.NONE
            count >= node.leafIds.size -> BackupChoiceTree.TriState.ALL
            else -> BackupChoiceTree.TriState.PARTIAL
        }
    }

    private fun toggled(node: BackupChoiceTree.Node): Set<String> {
        val next = LinkedHashSet(chosen)
        val all = node.leafIds.isNotEmpty() && node.leafIds.all { it in chosen }
        if (all) next.removeAll(node.leafIds.toSet()) else next.addAll(node.leafIds)
        return next
    }

    private fun wrap(index: Int, delta: Int, size: Int): Int {
        if (size <= 0) return 0
        val next = (index + delta) % size
        return if (next < 0) next + size else next
    }
}
