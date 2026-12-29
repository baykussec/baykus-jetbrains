// Everything that does not need the IDE: addresses, the server's shapes and how they read.
package io.baykus.jetbrains

import java.net.URI

data class Session(val email: String = "")

data class Scan(
    val type: String = "", val branch: String? = null, val commitSha: String? = null, val completedAt: String? = null,
    val critical: Int = 0, val high: Int = 0, val medium: Int = 0, val low: Int = 0,
)

data class Project(val repositoryId: String = "", val name: String = "", val panelUrl: String = "", val scans: List<Scan> = emptyList())

data class Finding(
    val id: String = "", val type: String = "", val severity: String = "", val ruleId: String? = null,
    val title: String = "", val path: String = "", val startLine: Int? = null, val endLine: Int? = null,
    val commitSha: String? = null, val panelUrl: String = "",
)

data class Dependency(
    val id: String = "", val severity: String = "", val advisory: String? = null, val summary: String? = null,
    val ecosystem: String = "", val packageName: String = "", val version: String? = null,
    val fixedVersions: List<String> = emptyList(), val direct: Boolean = false, val projectPath: String? = null,
    val panelUrl: String = "",
)

/** `dependencies` is absent on servers before dependency support. */
data class Findings(
    val findings: List<Finding> = emptyList(), val truncated: Boolean = false,
    val dependencies: List<Dependency>? = null, val dependenciesTruncated: Boolean = false,
)

enum class Level { ERROR, WARNING, INFO }

private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "[::1]")

private fun uri(text: String): URI? = runCatching { URI(text) }.getOrNull()

/** True for an address a token or a click may go to: https, or http on this machine. */
fun safeAddress(address: String): Boolean {
    val url = uri(address) ?: return false
    val host = url.host ?: return false
    val secure = url.scheme.equals("https", true) || (url.scheme.equals("http", true) && host in LOCAL_HOSTS)
    return secure && url.rawUserInfo == null
}

/** The API base of what the user typed, or null when the token must not be sent there. */
fun apiBase(input: String): String? {
    val text = input.trim()
    if (!safeAddress(text)) return null
    val url = URI(text)
    val path = (url.rawPath ?: "").trimEnd('/').removeSuffix("/api/v1")
    return "${url.scheme.lowercase()}://${url.rawAuthority}$path/api/v1"
}

/** A git remote without the user name, password or query it may carry. */
fun cleanRemote(remote: String): String {
    if (!Regex("^[a-z][a-z0-9+.-]*://", RegexOption.IGNORE_CASE).containsMatchIn(remote)) return remote // git@host:org/repo
    val url = uri(remote) ?: return ""
    val authority = url.rawAuthority?.substringAfterLast('@') ?: return ""
    return "${url.scheme}://$authority${url.rawPath ?: ""}"
}

/** The path inside the repository, or null when it would leave it. */
fun safePath(path: String): List<String>? {
    val parts = path.split('/').filter { it != "" && it != "." }
    val outside = parts.isEmpty() || ".." in parts || parts.any { '\\' in it } ||
        Regex("^([a-z]:|[\\\\/])", RegexOption.IGNORE_CASE).containsMatchIn(path)
    return if (outside) null else parts
}

/** Zero-based first to last line of a finding. */
fun lines(start: Int?, end: Int?): IntRange {
    val first = maxOf((start ?: 1) - 1, 0)
    return first..maxOf((end ?: 0) - 1, first)
}

fun level(severity: String): Level = when (severity) {
    "CRITICAL", "HIGH" -> Level.ERROR
    "MEDIUM" -> Level.WARNING
    else -> Level.INFO
}

private val TYPES = mapOf("CODE" to "Code", "IAC" to "Infrastructure", "SECRET" to "Secrets", "DEPENDENCY" to "Dependencies")

fun scanLabel(scan: Scan): String =
    "${TYPES[scan.type] ?: scan.type}: ${scan.critical} critical, ${scan.high} high, ${scan.medium} medium, ${scan.low} low"

fun scanDetail(scan: Scan): String =
    listOfNotNull(scan.branch, scan.commitSha?.take(8), scan.completedAt?.replace('T', ' ')?.take(16))
        .filter { it.isNotEmpty() }.joinToString(" · ")

private val MANIFESTS = mapOf(
    "npm" to listOf("package.json"),
    "maven" to listOf("pom.xml", "build.gradle", "build.gradle.kts"),
    "pypi" to listOf("requirements.txt", "Pipfile", "pyproject.toml"),
    "rust" to listOf("Cargo.toml"),
    "go" to listOf("go.mod"),
    "packagist" to listOf("composer.json"),
)

fun manifestNames(ecosystem: String): List<String> = MANIFESTS[ecosystem] ?: emptyList()

/** The zero-based line of a manifest that declares the package, or null when its name is not written there. */
fun dependencyLine(text: String, packageName: String, ecosystem: String): Int? {
    val name = Regex.escape(packageName)
    val pattern = when (ecosystem) {
        "npm", "packagist" -> Regex("\"$name\"\\s*:")
        "maven" -> {
            val artifact = Regex.escape(packageName.substringAfter(':'))
            Regex("<artifactId>\\s*$artifact\\s*</artifactId>|[\"']$name(?=[:\"'])")
        }
        "pypi" -> {
            val loose = packageName.split(Regex("[-_.]+")).joinToString("[-_.]+") { Regex.escape(it) }
            Regex("(^\\s*|[\"'])$loose(?![A-Za-z0-9_.-])", RegexOption.IGNORE_CASE)
        }
        "rust" -> Regex("^\\s*$name\\s*[=.]|dependencies\\.$name]")
        else -> Regex("(^|\\s)$name\\s+v")
    }
    val comment = Regex("^\\s*(#|//)")
    val found = text.split('\n').indexOfFirst { !comment.containsMatchIn(it) && pattern.containsMatchIn(it) }
    return found.takeIf { it >= 0 }
}

fun dependencyMessage(d: Dependency): String {
    val fix = if (d.fixedVersions.isEmpty()) "no fix available" else "fixed in ${d.fixedVersions.joinToString(", ")}"
    val name = listOfNotNull(d.packageName, d.version).filter { it.isNotEmpty() }.joinToString(" ")
    val what = listOfNotNull(d.advisory, fix).filter { it.isNotEmpty() }.joinToString(", ")
    return "$name: $what. ${d.summary ?: ""}"
}
