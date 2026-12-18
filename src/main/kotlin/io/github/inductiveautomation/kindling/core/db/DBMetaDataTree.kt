package io.github.inductiveautomation.kindling.core.db

import com.formdev.flatlaf.extras.components.FlatTree
import io.github.inductiveautomation.kindling.utils.FlatActionIcon
import io.github.inductiveautomation.kindling.utils.installSearchable
import io.github.inductiveautomation.kindling.utils.toFileSizeLabel
import io.github.inductiveautomation.kindling.utils.treeCellRenderer
import javax.swing.tree.TreeModel
import javax.swing.tree.TreeSelectionModel

class DBMetaDataTree(treeModel: TreeModel) : FlatTree() {
    init {
        model = treeModel
        isRootVisible = false
        setShowsRootHandles(true)
        selectionModel.selectionMode = TreeSelectionModel.SINGLE_TREE_SELECTION
        setCellRenderer(
            treeCellRenderer { _, value, _, _, _, _, _ ->
                when (value) {
                    is Table -> {
                        text = buildString {
                            append(value.name)
                            append(" ")
                            append("(${value.size.toFileSizeLabel()})")
                            append(" ")
                            append("[${value.rowCount} rows]")
                        }
                        icon = FlatActionIcon("icons/bx-table.svg")
                    }

                    is Column -> {
                        text = buildString {
                            append(value.name)
                            append(" ")
                            append(value.type.takeIf { it.isNotEmpty() } ?: "UNKNOWN")
                        }
                        icon = FlatActionIcon("icons/bx-column.svg")
                    }
                }
                this
            },
        )

        installSearchable(
            convertToString = { path ->
                when (val node = path.lastPathComponent) {
                    is Table -> node.name
                    is Column -> node.name
                    else -> null
                }
            },
        )
    }
}
