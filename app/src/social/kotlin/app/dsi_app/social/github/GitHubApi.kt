package app.dsi_app.social.github

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.Base64

/** A GitHub REST error: [code] is the HTTP status, the message is GitHub's own. */
class GitHubException(val code: Int, message: String) : Exception(message)

/**
 * A readable message when [code] and the response headers say GitHub is rate limiting us (429, or 403 with a Retry-After or an
 * exhausted X-RateLimit-Remaining), including the local time to retry at; null for every other error.
 */
internal fun rateLimitMessage(code: Int, header: (String) -> String?, nowMillis: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String? {
    val retryAfter = header("Retry-After")?.trim()?.toLongOrNull()
    val limited = code == 429 || (code == 403 && (retryAfter != null || header("X-RateLimit-Remaining")?.trim() == "0"))
    if (!limited) return null
    val at = retryAfter?.let { nowMillis + it * 1000 } ?: header("X-RateLimit-Reset")?.trim()?.toLongOrNull()?.let { it * 1000 }
    val time = at?.let { java.time.format.DateTimeFormatter.ofPattern("HH:mm").format(java.time.Instant.ofEpochMilli(it).atZone(zone)) }
    return if (time == null) "GitHub rate limit reached; try again later" else "GitHub rate limit reached; try again after $time"
}

data class RemoteFile(val sha: String, val bytes: ByteArray)

data class WorkflowRun(val running: Boolean, val success: Boolean, val finishedAt: Long?)

/**
 * The few GitHub REST calls the Pages provider needs (PLAN.md, "Provider operations mapped to API calls").
 * The token is sent only to [baseUrl]; nothing here logs request bodies.
 */
class GitHubApi(private val client: OkHttpClient, private val token: String, private val baseUrl: String = "https://api.github.com") {
    private val json = "application/json; charset=utf-8".toMediaType()

    private suspend fun call(method: String, path: String, body: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(baseUrl + path)
            .header("Authorization", "Bearer $token").header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .method(method, if (method == "GET") null else (body?.toString() ?: "").toRequestBody(json))
            .build()
        client.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                val msg = rateLimitMessage(r.code, { r.header(it) }, System.currentTimeMillis())
                    ?: runCatching { JSONObject(text).optString("message") }.getOrNull().orEmpty().ifEmpty { "HTTP ${r.code}" }
                throw GitHubException(r.code, msg)
            }
            if (text.isBlank()) JSONObject() else runCatching { JSONObject(text) }.getOrElse { JSONObject().put("_array", JSONArray(text)) }
        }
    }

    suspend fun user(): String = call("GET", "/user").getString("login")

    suspend fun repoExists(owner: String, repo: String): Boolean =
        try { call("GET", "/repos/$owner/$repo"); true } catch (e: GitHubException) { if (e.code == 404) false else throw e }

    /** Creates `owner/name` from a template repository (needs the template to be marked as one). Returns `owner/name`. */
    suspend fun generateFromTemplate(templateOwner: String, templateRepo: String, owner: String, name: String): String =
        call("POST", "/repos/$templateOwner/$templateRepo/generate", JSONObject().put("owner", owner).put("name", name).put("private", false))
            .getString("full_name")

    suspend fun createRepo(name: String): String =
        call("POST", "/user/repos", JSONObject().put("name", name).put("private", false).put("auto_init", true)).getString("full_name")

    /** Path segments percent-encoded, so names with spaces or special characters reach GitHub intact. */
    private fun enc(path: String) = path.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    suspend fun getFile(owner: String, repo: String, path: String, ref: String): RemoteFile? = try {
        val o = call("GET", "/repos/$owner/$repo/contents/${enc(path)}?ref=$ref")
        val sha = o.getString("sha")
        val inline = o.optString("content", "")
        // The contents API leaves `content` empty above 1 MB: fetch those through the blob API (up to 100 MB).
        val data = if (inline.isEmpty() && o.optLong("size", 0) > 0) {
            Base64.getMimeDecoder().decode(call("GET", "/repos/$owner/$repo/git/blobs/$sha").optString("content", ""))
        } else Base64.getMimeDecoder().decode(inline)
        RemoteFile(sha, data)
    } catch (e: GitHubException) { if (e.code == 404) null else throw e }

    /** Creates or updates a file (pass the current [sha] to update). Returns the new blob sha. */
    suspend fun putFile(owner: String, repo: String, path: String, bytes: ByteArray, message: String, branch: String, sha: String?): String {
        val body = JSONObject().put("message", message).put("content", Base64.getEncoder().encodeToString(bytes)).put("branch", branch)
        if (sha != null) body.put("sha", sha)
        return call("PUT", "/repos/$owner/$repo/contents/${enc(path)}", body).getJSONObject("content").getString("sha")
    }

    suspend fun deleteFile(owner: String, repo: String, path: String, message: String, branch: String, sha: String) {
        call("DELETE", "/repos/$owner/$repo/contents/${enc(path)}", JSONObject().put("message", message).put("sha", sha).put("branch", branch))
    }

    /** `path` -> blob sha of every file on [branch]. */
    suspend fun tree(owner: String, repo: String, branch: String): Map<String, String> {
        val o = call("GET", "/repos/$owner/$repo/git/trees/$branch?recursive=1")
        // A truncated listing would make existing files look missing (re-created without a sha: 422) or skip deletes.
        if (o.optBoolean("truncated")) throw IllegalStateException("The $branch branch of $owner/$repo is too large to list completely")
        val arr = o.getJSONArray("tree")
        return (0 until arr.length()).map { arr.getJSONObject(it) }.filter { it.getString("type") == "blob" }
            .associate { it.getString("path") to it.getString("sha") }
    }

    /** Copies every file of a template into a new repository (used when GitHub's "generate" is not available). */
    suspend fun copyRepoFiles(fromOwner: String, fromRepo: String, toOwner: String, toRepo: String, branch: String = "main") {
        for ((path, _) in tree(fromOwner, fromRepo, branch)) {
            val f = getFile(fromOwner, fromRepo, path, branch) ?: continue
            val existing = getFile(toOwner, toRepo, path, branch)
            putFile(toOwner, toRepo, path, f.bytes, "Add $path from template", branch, existing?.sha)
        }
    }

    suspend fun setSecret(owner: String, repo: String, name: String, value: String) {
        val pk = call("GET", "/repos/$owner/$repo/actions/secrets/public-key")
        val sealed = SealedBox.seal(value.toByteArray(), Base64.getDecoder().decode(pk.getString("key")))
        call(
            "PUT", "/repos/$owner/$repo/actions/secrets/$name",
            JSONObject().put("encrypted_value", Base64.getEncoder().encodeToString(sealed)).put("key_id", pk.getString("key_id")),
        )
    }

    suspend fun setVariable(owner: String, repo: String, name: String, value: String) {
        try {
            call("POST", "/repos/$owner/$repo/actions/variables", JSONObject().put("name", name).put("value", value))
        } catch (e: GitHubException) {
            // Already there: update it instead.
            if (e.code == 409 || e.code == 422) call("PATCH", "/repos/$owner/$repo/actions/variables/$name", JSONObject().put("name", name).put("value", value)) else throw e
        }
    }

    /** Publishes the `gh-pages` branch. A 409 means Pages is already on. */
    suspend fun enablePages(owner: String, repo: String) {
        try {
            call("POST", "/repos/$owner/$repo/pages", JSONObject().put("source", JSONObject().put("branch", "gh-pages").put("path", "/")))
        } catch (e: GitHubException) { if (e.code != 409) throw e }
    }

    suspend fun latestRun(owner: String, repo: String, workflow: String): WorkflowRun? {
        val runs = call("GET", "/repos/$owner/$repo/actions/workflows/$workflow/runs?per_page=1").getJSONArray("workflow_runs")
        if (runs.length() == 0) return null
        val r = runs.getJSONObject(0)
        val completed = r.optString("status") == "completed"
        return WorkflowRun(
            running = !completed, success = completed && r.optString("conclusion") == "success",
            finishedAt = if (completed) runCatching { Instant.parse(r.getString("updated_at")).toEpochMilli() }.getOrNull() else null,
        )
    }

    suspend fun dispatch(owner: String, repo: String, workflow: String, ref: String) {
        call("POST", "/repos/$owner/$repo/actions/workflows/$workflow/dispatches", JSONObject().put("ref", ref))
    }
}
