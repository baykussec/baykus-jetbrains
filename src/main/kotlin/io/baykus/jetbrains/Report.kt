// What the tool window and the editors show, worked out without the IDE.
package io.baykus.jetbrains

import java.util.concurrent.CancellationException

/** The files and git state of one repository. */
interface RepoFiles {
    val name: String
    val remoteUrl: String?
    fun read(parts: List<String>): String?
    fun changedSince(commit: String, parts: List<String>): Boolean
}

data class Mark(val parts: List<String>, val lines: IntRange, val level: Level, val message: String, val link: String)

data class Node(
    val text: String, val detail: String? = null, val link: String? = null,
    val mark: Mark? = null, val children: List<Node> = emptyList(),
)

/** The connection to use, or null when nothing may be sent: not trusted, not signed in, or an unsafe address. */
fun connection(serverUrl: String, token: String?, trusted: Boolean): Api? {
    val base = apiBase(serverUrl) ?: return null
    return if (trusted && !token.isNullOrEmpty()) Api(base, token) else null
}

fun marks(node: Node): List<Mark> = listOfNotNull(node.mark) + node.children.flatMap(::marks)

/** The overview of one repository. A failure is said, never shown as "no findings". */
fun load(api: Api, repo: RepoFiles): Node {
    val url = cleanRemote(repo.remoteUrl ?: "")
    if (url.isEmpty()) return Node(repo.name, children = listOf(Node("This folder has no git remote")))
    return try {
        val project = api.project(url)
        if (project.scans.isEmpty()) {
            Node(project.name, children = listOf(Node("Not scanned yet", link = project.panelUrl)))
        } else {
            report(project, api.findings(project.repositoryId), repo)
        }
    } catch (e: ApiError) {
        Node(repo.name, children = listOf(Node(e.message ?: "")))
    } catch (e: InterruptedException) {
        throw e
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // For example a field the server left empty. One repository must not stop the others.
        Node(repo.name, children = listOf(Node("Could not read this project's findings")))
    }
}

private fun report(project: Project, found: Findings, repo: RepoFiles): Node {
    val marked = mutableListOf<Node>()
    val moved = mutableMapOf<Pair<String?, List<String>>, Boolean>()
    val texts = mutableMapOf<List<String>, String?>()
    fun read(parts: List<String>) = if (parts in texts) texts[parts] else repo.read(parts).also { texts[parts] = it }
    var missing = 0

    for (finding in found.findings) {
        val parts = safePath(finding.path)
        if (parts == null || read(parts) == null) {
            missing++
            continue
        }
        val changed = moved.getOrPut(finding.commitSha to parts) {
            finding.commitSha?.let { repo.changedSince(it, parts) } ?: true
        }
        val note = if (changed) " (the file changed since the scan; the line may have moved)" else ""
        val mark = Mark(parts, lines(finding.startLine, finding.endLine), level(finding.severity), finding.title + note, finding.panelUrl)
        marked += Node(mark.message, finding.severity.lowercase(), finding.panelUrl, mark)
    }

    val indirect = mutableListOf<Node>()
    for (dependency in found.dependencies ?: emptyList()) {
        if (!dependency.direct) {
            indirect += Node(
                "${dependency.packageName} ${dependency.version ?: ""}",
                listOfNotNull(dependency.severity.lowercase(), dependency.advisory, dependency.projectPath)
                    .filter { it.isNotEmpty() }.joinToString(" · "),
                dependency.panelUrl,
            )
            continue
        }
        val placed = place(dependency, ::read)
        if (placed == null) {
            missing++
            continue
        }
        val (parts, line) = placed
        val mark = Mark(parts, line..line, level(dependency.severity), dependencyMessage(dependency), dependency.panelUrl)
        marked += Node(mark.message, dependency.severity.lowercase(), dependency.panelUrl, mark)
    }

    val nodes = project.scans.map { Node(scanLabel(it), scanDetail(it), project.panelUrl) }.toMutableList()
    marked.groupBy { it.mark!!.parts.joinToString("/") }.forEach { (file, list) ->
        nodes += Node(file, children = list.sortedBy { it.mark!!.lines.first })
    }
    if (indirect.isNotEmpty()) nodes += Node("Indirect dependencies (${indirect.size})", children = indirect)
    if (missing > 0) nodes += Node("$missing findings are in files you do not have", link = project.panelUrl)
    if (found.truncated || found.dependenciesTruncated) nodes += Node("Only the most severe findings are listed", link = project.panelUrl)
    return Node(project.name, children = nodes)
}

/** The manifest line of a direct dependency; the top of the first manifest when its name is not written in any. */
private fun place(dependency: Dependency, read: (List<String>) -> String?): Pair<List<String>, Int>? {
    val folder = dependency.projectPath.orEmpty().let { if (it == "" || it == ".") emptyList() else safePath(it) ?: return null }
    var first: List<String>? = null
    for (name in manifestNames(dependency.ecosystem)) {
        val parts = folder + name
        val text = read(parts) ?: continue
        if (first == null) first = parts
        val line = dependencyLine(text, dependency.packageName, dependency.ecosystem)
        if (line != null) return parts to line
    }
    return first?.let { it to 0 }
}
