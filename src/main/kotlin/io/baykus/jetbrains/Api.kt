package io.baykus.jetbrains

import com.google.gson.Gson
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.TimeUnit

class ApiError(message: String, val status: Int) : Exception(message)

/** The read-only plugin endpoints. `base` comes from [apiBase]. */
class Api(private val base: String, private val token: String, private val seconds: Long = 30) {
    // A redirect is never followed: the token must not travel to another address.
    private val client = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(Duration.ofSeconds(seconds))
        .build()

    fun session(): Session = get("/plugin/v1/session", Session::class.java)

    fun project(remoteUrl: String): Project =
        get("/plugin/v1/project?remoteUrl=${encode(remoteUrl)}", Project::class.java)

    fun findings(repositoryId: String): Findings =
        get("/plugin/v1/repositories/${encode(repositoryId)}/findings", Findings::class.java)

    private fun encode(text: String) = URLEncoder.encode(text, Charsets.UTF_8).replace("+", "%20")

    private fun <T> get(path: String, type: Class<T>): T {
        val response = try {
            val request = HttpRequest.newBuilder(URI(base + path))
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .build()
            // The time limit covers the whole answer, not only its first bytes.
            val answer = client.sendAsync(request, HttpResponse.BodyHandlers.ofString())
            try { answer.get(seconds, TimeUnit.SECONDS) } finally { answer.cancel(true) }
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            throw ApiError("Could not reach the Baykus server", 0)
        }
        val status = response.statusCode()
        if (status !in 200..299) {
            val message = when (status) {
                401 -> "The token is not valid any more; sign in again"
                404 -> "This project is not in Baykus"
                else -> "The Baykus server answered $status"
            }
            throw ApiError(message, status)
        }
        val body = response.body()
        val parsed = if (body.trimStart().startsWith("{")) runCatching { Gson().fromJson(body, type) }.getOrNull() else null
        return parsed ?: throw ApiError("That address did not answer like a Baykus server", status)
    }
}
