package com.copydeep.deepkey.update

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Minimal GitHub Releases client used by the About section update check and
 * the current-version release-notes viewer. Reads published releases from the
 * fork repository and exposes the parsed build version plus its release notes.
 */
object UpdateChecker {

    private const val REPOSITORY = "wisely-leo/deepkey"

    // 100 is GitHub's maximum page size: the latest-release check only reads the
    // first entry, while the per-version notes lookup can still find releases
    // that are no longer at the top of the list.
    private const val RELEASES_API = "https://api.github.com/repos/$REPOSITORY/releases?per_page=100"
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
    fun fetchLatestRelease(): Release? = fetchReleases()?.firstOrNull()

    /**
     * Fetches the release notes for [versionLabel] (matched numerically, so
     * `v1.5.0.1` and `1.5.0.1` are equivalent). Returns null when the request
     * fails, the version has no published release, or its notes are blank.
     */
    fun fetchReleaseNotes(versionLabel: String): String? {
        val releases = fetchReleases() ?: return null
        return findReleaseForVersion(releases, versionLabel)
            ?.notes
            ?.takeIf { it.isNotBlank() }
    }

    /**
     * Fetches every published release (newest first). Returns null on network,
     * HTTP, or parsing failures; callers stay on the main thread and invoke
     * this off-thread.
     */
    fun fetchReleases(): List<Release>? {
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
            parseReleases(JSONArray(payload))
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Parses published, non-draft, non-prerelease entries (the API returns them
     * newest first). Drafts and prereleases are skipped so a staged release
     * never surfaces as an available update.
     */
    private fun parseReleases(releases: JSONArray): List<Release> {
        val parsed = ArrayList<Release>(releases.length())
        for (index in 0 until releases.length()) {
            val json = releases.optJSONObject(index) ?: continue
            val tag = optText(json, "tag_name").ifBlank { optText(json, "name") }
            if (!isPublishableRelease(
                    draft = json.optBoolean("draft", false),
                    prerelease = json.optBoolean("prerelease", false),
                    tag = tag,
                )
            ) {
                continue
            }
            parseRelease(json)?.let(parsed::add)
        }
        return parsed
    }

    /** Finds the release whose version matches [versionLabel]. */
    fun findReleaseForVersion(releases: List<Release>, versionLabel: String): Release? {
        val target = parseVersion(versionLabel) ?: return null
        return releases.firstOrNull { sameVersion(it.versionParts, target) }
    }

    /** Numeric equality with missing components treated as zero. */
    private fun sameVersion(a: List<Int>, b: List<Int>): Boolean {
        val size = maxOf(a.size, b.size)
        for (index in 0 until size) {
            if (a.getOrElse(index) { 0 } != b.getOrElse(index) { 0 }) return false
        }
        return true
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

    /** True when a release entry is a published version an update may point at. */
    fun isPublishableRelease(draft: Boolean, prerelease: Boolean, tag: String): Boolean =
        !draft && !prerelease && parseVersion(tag) != null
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
