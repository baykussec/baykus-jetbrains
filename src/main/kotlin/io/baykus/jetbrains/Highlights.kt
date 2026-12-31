package io.baykus.jetbrains

import com.intellij.icons.AllIcons
import com.intellij.ide.BrowserUtil
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.colors.CodeInsightColors
import com.intellij.openapi.editor.event.EditorFactoryEvent
import com.intellij.openapi.editor.event.EditorFactoryListener
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.openapi.editor.markup.HighlighterLayer
import com.intellij.openapi.editor.markup.HighlighterTargetArea
import com.intellij.openapi.editor.markup.RangeHighlighter
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.StringUtil

/** The part of a mark that a file of `lineCount` lines still has. */
fun clamp(lines: IntRange, lineCount: Int): IntRange? =
    if (lineCount <= 0) null else minOf(lines.first, lineCount - 1)..minOf(lines.last, lineCount - 1)

/** Opens a page of the server; an address the server sent is only followed when it is a safe one. */
fun browse(link: String?) {
    if (link != null && safeAddress(link)) BrowserUtil.browse(link)
}

@Service(Service.Level.PROJECT)
class Highlights(private val project: Project) : Disposable {
    private val drawn = mutableMapOf<Editor, List<RangeHighlighter>>()

    init {
        project.messageBus.connect(this).subscribe(ReportListener.TOPIC, ReportListener { redraw() })
        EditorFactory.getInstance().addEditorFactoryListener(object : EditorFactoryListener {
            override fun editorCreated(event: EditorFactoryEvent) {
                // The editor is not yet tied to its file while it is being created.
                ApplicationManager.getApplication().invokeLater({ draw(event.editor) }, project.disposed)
            }

            override fun editorReleased(event: EditorFactoryEvent) {
                drawn.remove(event.editor)
            }
        }, this)
    }

    private fun clear() {
        drawn.forEach { (editor, list) ->
            if (!editor.isDisposed) list.forEach { editor.markupModel.removeHighlighter(it) }
        }
        drawn.clear()
    }

    fun redraw() {
        clear()
        EditorFactory.getInstance().allEditors.forEach(::draw)
    }

    private fun draw(editor: Editor) {
        if (editor.isDisposed || editor.project != project || editor in drawn) return
        val file = FileDocumentManager.getInstance().getFile(editor.document) ?: return
        val here = ReportService.get(project).reports.flatMap { report ->
            marks(report.node).filter { report.root.findFileByRelativePath(it.parts.joinToString("/")) == file }
        }
        drawn[editor] = here.mapNotNull { mark -> highlight(editor, mark) }
    }

    private fun highlight(editor: Editor, mark: Mark): RangeHighlighter? {
        val lines = clamp(mark.lines, editor.document.lineCount) ?: return null
        val (colour, icon) = when (mark.level) {
            Level.ERROR -> CodeInsightColors.ERRORS_ATTRIBUTES to AllIcons.General.Error
            Level.WARNING -> CodeInsightColors.WARNINGS_ATTRIBUTES to AllIcons.General.Warning
            Level.INFO -> CodeInsightColors.WEAK_WARNING_ATTRIBUTES to AllIcons.General.Information
        }
        val tooltip = "Baykus: " + StringUtil.escapeXmlEntities(mark.message)
        return editor.markupModel.addRangeHighlighter(
            colour, editor.document.getLineStartOffset(lines.first), editor.document.getLineEndOffset(lines.last),
            HighlighterLayer.WARNING, HighlighterTargetArea.LINES_IN_RANGE,
        ).also {
            it.errorStripeTooltip = tooltip
            it.gutterIconRenderer = object : GutterIconRenderer() {
                override fun getIcon() = icon
                override fun getTooltipText() = tooltip
                override fun getClickAction() = object : AnAction() {
                    override fun actionPerformed(e: AnActionEvent) = browse(mark.link)
                }

                override fun equals(other: Any?) = other === this
                override fun hashCode() = System.identityHashCode(this)
            }
        }
    }

    // Also runs when the plugin is unloaded: nothing of it may stay in an open editor.
    override fun dispose() = ApplicationManager.getApplication().invokeLater { clear() }
}
