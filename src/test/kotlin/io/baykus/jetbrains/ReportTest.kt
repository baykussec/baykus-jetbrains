package io.baykus.jetbrains

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ReportTest {
    private val servers = mutableListOf<FakeServer>()

    @After
    fun stop() = servers.forEach { it.close() }

    private fun api(project: String, findings: String = "{}", status: Int = 200): Api {
        val s = FakeServer { status to if ("/findings" in it.requestURI.path) findings else project }.also { servers += it }
        return Api(s.base, "t")
    }

    private class Files(val files: Map<String, String>, val changed: Boolean = false, override val remoteUrl: String? = "git@h:a/b.git") : RepoFiles {
        override val name = "shop"
        override fun read(parts: List<String>) = files[parts.joinToString("/")]
        override fun changedSince(commit: String, parts: List<String>) = changed
    }

    private val scanned = """{"repositoryId":"r1","name":"Shop","panelUrl":"https://b.test/p","scans":[{"type":"CODE","high":1}]}"""

    @Test
    fun noRemoteAndNotScanned() {
        assertEquals("This folder has no git remote", load(api(scanned), Files(emptyMap(), remoteUrl = null)).children.single().text)
        val empty = load(api("""{"name":"Shop","scans":[]}"""), Files(emptyMap()))
        assertEquals("Not scanned yet", empty.children.single().text)
    }

    @Test
    fun aFailureIsSaid() {
        val node = load(api("{}", status = 404), Files(emptyMap()))
        assertEquals("shop", node.text)
        assertEquals("This project is not in Baykus", node.children.single().text)
    }

    @Test
    fun findingsAndDependenciesAreListedAndPlaced() {
        val findings = """{"truncated":true,"findings":[
            {"title":"Bad","severity":"HIGH","path":"src/a.js","startLine":3,"commitSha":"abc"},
            {"title":"Gone","severity":"LOW","path":"../x","startLine":1}],
          "dependencies":[
            {"packageName":"lodash","ecosystem":"npm","direct":true,"severity":"MEDIUM","projectPath":"web"},
            {"packageName":"unnamed","ecosystem":"npm","direct":true,"severity":"LOW","projectPath":""},
            {"packageName":"deep","version":"1","ecosystem":"npm","direct":false,"severity":"HIGH","advisory":"CVE-1"}]}"""
        val files = Files(mapOf("src/a.js" to "x", "web/package.json" to "{\n\"lodash\": \"1\"\n}", "package.json" to "{}"))
        val node = load(api(scanned, findings), files)

        assertEquals(
            listOf("Code: 0 critical, 1 high, 0 medium, 0 low", "src/a.js", "web/package.json", "package.json",
                "Indirect dependencies (1)", "1 findings are in files you do not have", "Only the most severe findings are listed"),
            node.children.map { it.text },
        )
        assertEquals(listOf(2..2, 1..1, 0..0), marks(node).map { it.lines })
        assertEquals("Bad", marks(node).first().message)
        assertEquals("high · CVE-1", node.children[4].children.single().detail)
    }

    @Test
    fun aChangedFileOrUnknownCommitSaysTheLineMayHaveMoved() {
        val findings = """{"findings":[{"title":"Bad","severity":"HIGH","path":"a","commitSha":"abc"},{"title":"Old","severity":"HIGH","path":"a"}]}"""
        val messages = marks(load(api(scanned, findings), Files(mapOf("a" to "x"), changed = true))).map { it.message }
        assertEquals(listOf("Bad (the file changed since the scan; the line may have moved)",
            "Old (the file changed since the scan; the line may have moved)"), messages)
    }

    @Test
    fun anAnswerWithEmptiedFieldsFailsThatRepositoryOnly() {
        val node = load(api("""{"name":"Shop","scans":null}"""), Files(emptyMap()))
        assertEquals("Could not read this project's findings", node.children.single().text)
    }

    @Test
    fun nothingIsSentForAnUntrustedProjectOrWithoutSignIn() {
        assertNull(connection("https://b.test", "t", trusted = false))
        assertNull(connection("https://b.test", null, trusted = true))
        assertNull(connection("http://b.test", "t", trusted = true))
        assertNotNull(connection("https://b.test", "t", trusted = true))
    }
}
