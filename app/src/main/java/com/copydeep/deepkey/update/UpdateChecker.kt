package com.copydeep.deepkey.update

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Minimal GitHub Releases client used by the About section update check.
 * Reads the newest published release from the fork repository and exposes the
 * parsed build version plus its release notes.
 */
object UpdateChecker {

    private const val REPOSITORY = "wisely-leo/deepkey"
    private const val RELEASES_API = "https://api.github.com/repos/$REPOSITORY/releases?per_page=1"
    private const val RELEASES_PAGE = "https://github.com/$REPOSITORY/releases"
    private const val TIMEOUT_MS = 8_000

    data class Release(
        val versionLabel: String,
        val versionParts: List<Int>,
        val notes: String,
        val htmlUrl: String,
    )

    /**
     * Fetches the newest release. Returns null on network, HTTP, or parsing
     * failures; callers stay on the main thread and invoke this off-thread.
     */
    fun fetchLatestRelease(): Release? {
        val connection = try {
            (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "DeepKey-UpdateCheck")
            }
        } catch (_: Exception) {
            return null
        }
        return try {
            if (connection.responseCode !in 200..299) return null
            val payload = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val releases = JSONArray(payload)
            if (releases.length() == 0) return null
            parseRelease(releases.getJSONObject(0))
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun parseRelease(json: JSONObject): Release? {
        val tag = optText(json, "tag_name").ifBlank { optText(json, "name") }
        val parts = parseVersion(tag) ?: return null
        val notes = releaseNotes(json)
        val htmlUrl = optText(json, "html_url").ifBlank { RELEASES_PAGE }
        return Release(
            versionLabel = parts.joinToString("."),
            versionParts = parts,
            notes = notes,
            htmlUrl = htmlUrl,
        )
    }

    private fun releaseNotes(json: JSONObject): String {
        val body = optText(json, "body")
        if (body.isNotBlank()) return body
        return optText(json, "name")
    }

    /** Reads a JSON string field, treating absent or null values as empty. */
    private fun optText(json: JSONObject, key: String): String =
        if (json.isNull(key)) "" else json.optString(key).trim()

    /** Extracts the first dotted numeric version (e.g. `v1.4.1-fork` -> [1,4,1]). */
    fun parseVersion(text: String): List<Int>? {
        val match = VERSION_PATTERN.find(text) ?: return null
        val parts = match.value.split('.').mapNotNull { it.toIntOrNull() }
        return parts.takeIf { it.isNotEmpty() }
    }

    /** Numeric component comparison with missing components treated as zero. */
    fun isNewer(latest: List<Int>, current: List<Int>): Boolean {
        val size = maxOf(latest.size, current.size)
        for (index in 0 until size) {
            val newPart = latest.getOrElse(index) { 0 }
            val currentPart = current.getOrElse(index) { 0 }
            if (newPart != currentPart) return newPart > currentPart
        }
        return false
    }

    private val VERSION_PATTERN = Regex("\\d+(?:\\.\\d+)*")
}
