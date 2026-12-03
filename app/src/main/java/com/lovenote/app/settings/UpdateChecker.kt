package com.lovenote.app.settings

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** Checks the hosted version.json for a newer build of the app. */
object UpdateChecker {
    private const val VERSION_URL = "https://ourverse-98c44.web.app/version.json"
    private const val TIMEOUT_MILLIS = 10_000

    // Updates are only ever offered from the project's GitHub releases, so a
    // tampered version.json cannot send users to an arbitrary download site.
    // Android then checks that the downloaded APK is signed with the same key
    // as the installed app before it installs it.
    private const val DOWNLOAD_PREFIX = "https://github.com/"

    data class UpdateInfo(
        val versionCode: Long,
        val versionName: String,
        val url: String,
    )

    suspend fun fetchLatest(): UpdateInfo? = withContext(Dispatchers.IO) {
        val connection = URL(VERSION_URL).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MILLIS
        connection.readTimeout = TIMEOUT_MILLIS
        connection.useCaches = false
        connection.instanceFollowRedirects = false
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val code = when (val value = json.get("versionCode")) {
                is Int -> value.toLong()
                is Long -> value
                else -> return@withContext null
            }
            parseRelease(code, json.getString("versionName"), json.getString("url"))
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        } finally {
            connection.disconnect()
        }
    }

    internal fun parseRelease(code: Long, name: String, url: String): UpdateInfo? {
        if (code <= 0 || !name.matches(Regex("[0-9][A-Za-z0-9._-]{0,63}"))) return null
        val uri = try {
            URI(url)
        } catch (_: URISyntaxException) {
            return null
        }
        if (uri.scheme != "https" || !uri.host.equals("github.com", ignoreCase = true) ||
            uri.port != -1 || uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null
        ) return null

        val path = uri.rawPath
        val versioned = "/Arun125arun/ourverse/releases/download/v$name/OurVerse-v$name.apk"
        if (path != versioned) return null
        return UpdateInfo(code, name, url)
    }
}
