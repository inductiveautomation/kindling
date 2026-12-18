package io.github.inductiveautomation.kindling.utils

import com.jidesoft.swing.CheckBoxTree
import com.jidesoft.swing.TreeSearchable
import java.util.Collections
import java.util.Enumeration
import javax.swing.JTree
import javax.swing.tree.TreeNode
import javax.swing.tree.TreePath

abstract class AbstractTreeNode : TreeNode {
    open val children: MutableList<TreeNode> = object : ArrayList<TreeNode>() {
        override fun add(element: TreeNode): Boolean {
            element as AbstractTreeNode
            element.parent = this@AbstractTreeNode
            return super.add(element)
        }
    }
    var parent: AbstractTreeNode? = null

    override fun getAllowsChildren(): Boolean = true
    override fun getChildCount(): Int = children.size
    override fun isLeaf(): Boolean = children.isEmpty()
    override fun getChildAt(childIndex: Int): TreeNode = children[childIndex]
    override fun getIndex(node: TreeNode?): Int = children.indexOf(node)
    override fun getParent(): TreeNode? = this.parent
    override fun children(): Enumeration<out TreeNode> = Collections.enumeration(children)

    fun depthFirstChildren(): Sequence<AbstractTreeNode> = sequence {
        for (child in children) {
            yield(child as AbstractTreeNode)
            yieldAll(child.depthFirstChildren())
        }
    }

    fun sortWith(comparator: Comparator<in TreeNode>, recursive: Boolean = false) {
        children.sortWith(comparator)
        if (recursive) {
            for (child in children) {
                (child as? AbstractTreeNode)?.sortWith(comparator, recursive = true)
            }
        }
    }
}

abstract class TypedTreeNode<T> : AbstractTreeNode() {
    abstract val userObject: T
}

fun JTree.expandAll() {
    var i = 0
    while (i < rowCount) {
        expandRow(i)
        i += 1
    }
}

fun JTree.collapseAll() {
    var i = rowCount - 1 // Skip the root node
    while (i > 0) {
        collapseRow(i)
        i -= 1
    }
}

fun CheckBoxTree.selectAll() {
    checkBoxTreeSelectionModel.addSelectionPath(TreePath(model.root))
}

fun CheckBoxTree.unselectAll() {
    checkBoxTreeSelectionModel.clearSelection()
}

/**
 * Installs a JIDE [TreeSearchable] on this tree, so that typing while it has focus searches its nodes.
 *
 * [convertToString] receives the [TreePath] of each candidate node; return `null` to never match that node.
 */
fun JTree.installSearchable(
    isRecursive: Boolean = true,
    wrapAround: Boolean = true,
    convertToString: (TreePath) -> String?,
): TreeSearchable = object : TreeSearchable(this) {
    init {
        this.isRecursive = isRecursive
        this.isRepeats = wrapAround
    }

    override fun convertElementToString(element: Any?): String = (element as? TreePath)?.let(convertToString).orEmpty()
}
