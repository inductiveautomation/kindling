package io.github.inductiveautomation.kindling.log

import com.formdev.flatlaf.extras.FlatSVGIcon
import com.jidesoft.comparator.AlphanumComparator
import io.github.inductiveautomation.kindling.core.ClipboardTool
import io.github.inductiveautomation.kindling.core.MultiTool
import io.github.inductiveautomation.kindling.core.ToolPanel
import io.github.inductiveautomation.kindling.utils.FileFilter
import io.github.inductiveautomation.kindling.utils.FileFilterSidebar
import io.github.inductiveautomation.kindling.utils.TabStrip
import io.github.inductiveautomation.kindling.utils.transferTo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import javax.swing.SwingUtilities
import kotlin.io.path.absolutePathString
import kotlin.io.path.name
import kotlin.io.path.outputStream

class WrapperLogPanel(
    paths: List<Path>,
    fileData: List<LogFile<WrapperLogEvent>>,
) : LogPanel<WrapperLogEvent>(fileData.flatMap { it.items }, WrapperLogColumns) {

    override val sidebar = FileFilterSidebar(
        listOf(
            LoggerNamePanel(rawData),
            LevelPanel(rawData),
            TimePanel(rawData),
        ),
        fileData = paths.zip(fileData).toMap(),
    )

    init {
        name = "Wrapper Logs [${fileData.size}]"
        toolTipText = paths.joinToString("\n") { it.absolutePathString() }

        filters.add { event ->
            val text = header.search.text
            if (text.isNullOrEmpty()) {
                true
            } else {
                text in event.message ||
                    event.logger.contains(text, ignoreCase = true) ||
                    event.stacktrace.any { stacktrace -> stacktrace.contains(text, ignoreCase = true) }
            }
        }

        addSidebar(sidebar)

        sidebar.forEach { filterPanel ->
            filterPanel.addFilterChangeListener {
                if (!sidebar.filterModelsAreAdjusting) updateData()
            }
        }

        if (paths.size > 1) {
            sidebar.addFileFilterChangeListener {
                selectedData = sidebar.selectedFiles.flatMap { it.items }

                val mainTabbedPane = SwingUtilities.getAncestorNamed("MainTabStrip", this) as? TabStrip

                if (mainTabbedPane != null) {
                    val index = mainTabbedPane.indexOfComponent(this)

                    mainTabbedPane.setTitleAt(index, "System Logs [${sidebar.allData.size}]")
                    mainTabbedPane.setToolTipTextAt(index, sidebar.allData.keys.joinToString("\n"))
                }
            }

            sidebar.registerHighlighters(table)
        }

        sidebar.configureFileDrop { files ->
            val newFileData = runBlocking {
                files.map { path ->
                    async(Dispatchers.IO) {
                        path to LogFormat.parse(path)
                    }
                }.awaitAll()
            }

            rawData.addAll(
                newFileData.flatMap { it.second.items },
            )

            newFileData.toMap()
        }
    }
}

data object LogViewer : MultiTool, ClipboardTool {
    override val serialKey = "logview"
    override val title = "Wrapper Log"
    override val description = "Wrapper Log(s) (wrapper.log, wrapper.log.1, wrapper.log...)"
    override val icon = FlatSVGIcon("icons/bx-file.svg")
    override val respectsEncoding = true
    override val extensions: Array<String> = arrayOf("log")

    override val filter = FileFilter(description) { file ->
        file.name.endsWith("log") || file.name.substringAfterLast('.').toIntOrNull() != null
    }

    override fun open(paths: List<Path>): ToolPanel {
        require(paths.isNotEmpty()) { "Must provide at least one path" }
        // flip the paths, so the .5, .4, .3, .2, .1 - this hopefully helps with the per-event sort below
        val reverseOrder = paths.sortedWith(compareBy(AlphanumComparator(), Path::name).reversed())
        val fileData = reverseOrder.map(LogFormat::parse)
        return WrapperLogPanel(
            reverseOrder,
            fileData,
        )
    }

    override fun open(data: String): ToolPanel {
        val tempFile = Files.createTempFile("paste", "kindl")
        data.byteInputStream() transferTo tempFile.outputStream()

        return WrapperLogPanel(listOf(tempFile), listOf(LogFormat.parse(tempFile)))
    }
}
