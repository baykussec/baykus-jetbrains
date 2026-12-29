package io.baykus.jetbrains

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.openapi.ui.SimpleToolWindowPanel
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.ColoredTreeCellRenderer
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.content.ContentFactory
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.ui.tree.TreeUtil
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.JTree
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel

/** Starts listening and reads the project once it is open. */
class Startup : ProjectActivity {
    override suspend fun execute(project: Project) {
        project.service<Highlights>()
        ReportService.get(project).refresh()
    }
}

private class Entry(val report: RepoReport, val node: Node)

class BaykusToolWindow : ToolWindowFactory, DumbAware {
    override fun createToolWindowContent(project: Project, toolWindow: com.intellij.openapi.wm.ToolWindow) {
        val root = DefaultMutableTreeNode()
        val model = DefaultTreeModel(root)
        val tree = Tree(model)
        tree.isRootVisible = false
        tree.showsRootHandles = true
        tree.emptyText.text = "Sign in under Settings → Tools → Baykus"
        tree.cellRenderer = object : ColoredTreeCellRenderer() {
            override fun customizeCellRenderer(
                tree: JTree, value: Any?, selected: Boolean, expanded: Boolean, leaf: Boolean, row: Int, hasFocus: Boolean,
            ) {
                val entry = (value as? DefaultMutableTreeNode)?.userObject as? Entry ?: return
                append(entry.node.text)
                entry.node.detail?.let { append("  $it", SimpleTextAttributes.GRAYED_ATTRIBUTES) }
            }
        }
        tree.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.clickCount != 2) return
                val path = tree.getPathForLocation(e.x, e.y) ?: return
                open(project, (path.lastPathComponent as DefaultMutableTreeNode).userObject as? Entry ?: return)
            }
        })

        fun item(report: RepoReport, node: Node): DefaultMutableTreeNode =
            DefaultMutableTreeNode(Entry(report, node)).also { parent ->
                node.children.forEach { parent.add(item(report, it)) }
            }

        fun show() {
            root.removeAllChildren()
            ReportService.get(project).reports.forEach { root.add(item(it, it.node)) }
            model.reload()
            TreeUtil.expand(tree, 2)
        }

        val refresh = object : DumbAwareAction("Refresh", "Read the latest findings", AllIcons.Actions.Refresh) {
            override fun actionPerformed(e: AnActionEvent) = ReportService.get(project).refresh()
        }
        val bar = ActionManager.getInstance().createActionToolbar("Baykus", DefaultActionGroup(refresh), true)
        bar.targetComponent = tree
        val panel = SimpleToolWindowPanel(true, true)
        panel.toolbar = bar.component
        panel.setContent(ScrollPaneFactory.createScrollPane(tree))

        val content = ContentFactory.getInstance().createContent(panel, "", false)
        project.messageBus.connect(content).subscribe(ReportListener.TOPIC, ReportListener { show() })
        toolWindow.contentManager.addContent(content)
        show()
    }

    private fun open(project: Project, entry: Entry) {
        val mark = entry.node.mark
        if (mark == null) {
            if (entry.node.children.isEmpty()) browse(entry.node.link)
            return
        }
        val file = entry.report.root.findFileByRelativePath(mark.parts.joinToString("/")) ?: return
        OpenFileDescriptor(project, file, mark.lines.first, 0).navigate(true)
    }
}
