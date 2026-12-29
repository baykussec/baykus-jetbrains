package io.baykus.jetbrains

import com.intellij.ide.impl.isTrusted
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.util.messages.Topic
import git4idea.commands.Git
import git4idea.commands.GitCommand
import git4idea.commands.GitLineHandler
import git4idea.repo.GitRepository
import git4idea.repo.GitRepositoryChangeListener
import git4idea.repo.GitRepositoryManager
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

fun interface ReportListener {
    fun changed()

    companion object {
        @JvmField
        val TOPIC: Topic<ReportListener> = Topic.create("Baykus report", ReportListener::class.java)
    }
}

class RepoReport(val root: VirtualFile, val node: Node)

@Service(Service.Level.PROJECT)
class ReportService(private val project: com.intellij.openapi.project.Project) : Disposable {
    /** Changed on the UI thread only. */
    var reports: List<RepoReport> = emptyList()
        private set
    private val latest = AtomicInteger() // only the newest refresh may publish

    init {
        ApplicationManager.getApplication().messageBus.connect(this)
            .subscribe(SettingsListener.TOPIC, SettingsListener { refresh() })
        project.messageBus.connect(this)
            .subscribe(GitRepository.GIT_REPO_CHANGE, GitRepositoryChangeListener { refresh() })
    }

    fun refresh() {
        val run = latest.incrementAndGet()
        ApplicationManager.getApplication().executeOnPooledThread {
            if (run != latest.get()) return@executeOnPooledThread
            val settings = Settings.get()
            val api = connection(settings.serverUrl, settings.token(), project.isTrusted())
            val result = if (api == null) emptyList() else GitRepositoryManager.getInstance(project).repositories.map {
                RepoReport(it.root, load(api, GitFiles(project, it)))
            }
            ApplicationManager.getApplication().invokeLater({
                if (run == latest.get()) {
                    reports = result
                    project.messageBus.syncPublisher(ReportListener.TOPIC).changed()
                }
            }, project.disposed)
        }
    }

    override fun dispose() = Unit

    companion object {
        fun get(project: com.intellij.openapi.project.Project): ReportService = project.service()
    }
}

private class GitFiles(private val project: com.intellij.openapi.project.Project, private val repository: GitRepository) : RepoFiles {
    private val root = repository.root.toNioPath()

    override val name: String get() = repository.root.name

    override val remoteUrl: String?
        get() = (repository.remotes.firstOrNull { it.name == "origin" } ?: repository.remotes.firstOrNull())?.firstUrl

    override fun read(parts: List<String>): String? = runCatching {
        val file = parts.fold(root) { path, part -> path.resolve(part) }.toRealPath()
        // A link inside the repository must not lead out of it.
        if (file.startsWith(root.toRealPath()) && Files.isRegularFile(file)) String(Files.readAllBytes(file), Charsets.UTF_8) else null
    }.getOrNull()

    override fun changedSince(commit: String, parts: List<String>): Boolean {
        if (!commit.matches(Regex("[0-9a-fA-F]{4,64}"))) return true
        val handler = GitLineHandler(project, repository.root, GitCommand.DIFF)
        handler.addParameters(commit)
        handler.endOptions()
        handler.addParameters(parts.joinToString("/"))
        val result = Git.getInstance().runCommand(handler)
        return !result.success() || result.output.any { it.isNotEmpty() }
    }
}
