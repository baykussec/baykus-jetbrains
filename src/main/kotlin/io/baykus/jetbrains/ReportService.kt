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
import com.intellij.util.concurrency.AppExecutorUtil
import java.nio.file.Files
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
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
    /** What the tool window says when there is nothing to list. */
    var emptyText: String = "Loading"
        private set
    private val latest = AtomicInteger() // only the newest refresh may publish

    init {
        ApplicationManager.getApplication().messageBus.connect(this)
            .subscribe(SettingsListener.TOPIC, SettingsListener { refresh() })
        project.messageBus.connect(this)
            .subscribe(GitRepository.GIT_REPO_CHANGE, GitRepositoryChangeListener { refresh() })
    }

    /**
     * Git reports many changes in a row, and reports a new repository just before listing it:
     * wait a moment and read once.
     */
    fun refresh() {
        val run = latest.incrementAndGet()
        AppExecutorUtil.getAppScheduledExecutorService().schedule({ read(run) }, 1, TimeUnit.SECONDS)
    }

    private fun current(run: Int) = run == latest.get() && !project.isDisposed

    private fun read(run: Int) {
        if (!current(run)) return
        val settings = Settings.get()
        val url = settings.serverUrl // read once: the token must be the one of this address
        val trusted = project.isTrusted()
        val api = connection(url, settings.token(url), trusted)
        val result = mutableListOf<RepoReport>()
        var empty = "No git repository in this project"
        if (api == null) {
            empty = if (trusted) "Sign in under Settings → Tools → Baykus" else "Trust this project, then refresh"
        } else {
            for (repository in GitRepositoryManager.getInstance(project).repositories) {
                if (!current(run)) return
                result += RepoReport(repository.root, load(api, GitFiles(project, repository) { current(run) }))
            }
        }
        ApplicationManager.getApplication().invokeLater({
            if (run == latest.get()) {
                reports = result
                emptyText = empty
                project.messageBus.syncPublisher(ReportListener.TOPIC).changed()
            }
        }, project.disposed)
    }

    override fun dispose() {
        latest.incrementAndGet()
    }

    companion object {
        fun get(project: com.intellij.openapi.project.Project): ReportService = project.service()
    }
}

private class GitFiles(
    private val project: com.intellij.openapi.project.Project,
    private val repository: GitRepository,
    private val wanted: () -> Boolean,
) : RepoFiles {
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
        if (!wanted()) throw CancellationException()
        if (!commit.matches(Regex("[0-9a-fA-F]{4,64}"))) return true
        val handler = GitLineHandler(project, repository.root, GitCommand.DIFF)
        handler.addParameters(commit)
        handler.endOptions()
        handler.addParameters(parts.joinToString("/"))
        val result = Git.getInstance().runCommand(handler)
        return !result.success() || result.output.any { it.isNotEmpty() }
    }
}
