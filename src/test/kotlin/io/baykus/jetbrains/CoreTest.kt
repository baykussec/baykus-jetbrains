package io.baykus.jetbrains

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoreTest {
    @Test
    fun serverAddressBecomesApiBaseOnlyWhenTheTokenIsSafeThere() {
        assertEquals("https://baykus.example.test/api/v1", apiBase("https://baykus.example.test/"))
        assertEquals("https://baykus.example.test/api/v1", apiBase("https://baykus.example.test/api/v1"))
        assertEquals("http://localhost:8080/api/v1", apiBase("http://localhost:8080"))
        for (bad in listOf("http://baykus.example.test", "https://u:p@baykus.example.test", "baykus", "")) assertNull(apiBase(bad))
    }

    @Test
    fun credentialsInARemoteAreNeverSent() {
        assertEquals("https://github.com/acme/shop.git", cleanRemote("https://user:secret@github.com/acme/shop.git?x=1"))
        assertEquals("git@github.com:acme/shop.git", cleanRemote("git@github.com:acme/shop.git"))
        assertEquals("https://host_name/a.git", cleanRemote("https://user:secret@host_name/a.git"))
    }

    @Test
    fun aFindingPathCannotLeaveTheRepository() {
        assertEquals(listOf("src", "app.js"), safePath("./src/app.js"))
        for (bad in listOf("../secret", "a/../../b", "/etc/passwd", "C:\\x", "a\\..\\..\\b", "")) assertNull(safePath(bad))
    }

    @Test
    fun linesAndSeverities() {
        assertEquals(2..4, lines(3, 5))
        assertEquals(0..0, lines(null, null))
        assertEquals(listOf(Level.ERROR, Level.ERROR, Level.WARNING, Level.INFO), listOf("CRITICAL", "HIGH", "MEDIUM", "LOW").map(::level))
    }

    @Test
    fun aDependencyIsFoundOnItsOwnManifestLineByItsWholeName() {
        assertEquals(2, dependencyLine("{\n \"lodash-es\": \"1\",\n \"lodash\": \"4\"\n}", "lodash", "npm"))
        assertEquals(1, dependencyLine("<artifactId>log4j-core-test</artifactId>\n<artifactId>log4j-core</artifactId>", "org.apache.logging.log4j:log4j-core", "maven"))
        assertEquals(0, dependencyLine("implementation 'com.acme:lib:1.0'", "com.acme:lib", "maven"))
        assertEquals(2, dependencyLine("# django\ndjango-cors==1\nDjango==2.0", "django", "pypi"))
        assertEquals(0, dependencyLine("ruamel_yaml>=1", "ruamel.yaml", "pypi"))
        assertEquals(1, dependencyLine("dependencies = [\n  \"requests>=2\",\n]", "requests", "pypi"))
        assertEquals(1, dependencyLine("[dependencies]\nserde = \"1\"", "serde", "rust"))
        assertEquals(2, dependencyLine("require (\n\tgithub.com/a/b/v2 v2.0.0\n\tgithub.com/a/b v1.0.0\n)", "github.com/a/b", "go"))
        assertEquals(1, dependencyLine("{\"require\": {\n \"acme/pkg\": \"^1\"\n}}", "acme/pkg", "packagist"))
        assertNull(dependencyLine("{}", "missing", "npm"))
        assertEquals(listOf("pom.xml", "build.gradle", "build.gradle.kts"), manifestNames("maven"))
        assertEquals(emptyList<String>(), manifestNames("unknown"))
    }

    @Test
    fun aDependencyMessageNamesTheFixWhenThereIsOne() {
        val d = Dependency(packageName = "a", version = "1", advisory = "CVE-1", summary = "bad", fixedVersions = listOf("2"))
        assertEquals("a 1: CVE-1, fixed in 2. bad", dependencyMessage(d))
        assertEquals("a 1: no fix available. bad", dependencyMessage(d.copy(advisory = "", fixedVersions = emptyList())))
    }
}
