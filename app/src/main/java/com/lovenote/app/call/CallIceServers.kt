package com.lovenote.app.call

import android.content.Context
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.lovenote.app.R
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.PeerConnection

internal suspend fun callIceServers(context: Context): List<PeerConnection.IceServer> {
    val direct = PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
    val endpoint = context.getString(R.string.call_turn_endpoint).takeIf { it.isNotBlank() }
        ?: return listOf(direct)
    val relay = try {
        val token = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
            ?: return listOf(direct)
        withContext(Dispatchers.IO) { fetchRelayServers(endpoint, token) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Log.w("CallIceServers", "Relay credentials unavailable")
        emptyList()
    }
    return listOf(direct) + relay
}

private fun fetchRelayServers(endpoint: String, token: String): List<PeerConnection.IceServer> {
    val uri = URI(endpoint)
    require(uri.scheme == "https" && uri.host != null && uri.userInfo == null)
    val connection = uri.toURL().openConnection() as HttpsURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 4_000
        connection.readTimeout = 4_000
        connection.setRequestProperty("Authorization", "Bearer $token")
        require(connection.responseCode == 200)
        val response = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        val servers = response.getJSONArray("iceServers")
        return (0 until servers.length()).mapNotNull { index ->
            val server = servers.getJSONObject(index)
            val urls = when (val value = server.get("urls")) {
                is String -> listOf(value)
                is JSONArray -> (0 until value.length()).map(value::getString)
                else -> emptyList()
            }.filter { it.startsWith("turn:") || it.startsWith("turns:") }
            val username = server.optString("username")
            val password = server.optString("credential")
            if (urls.isEmpty() || username.isBlank() || password.isBlank()) {
                null
            } else {
                PeerConnection.IceServer.builder(urls).setUsername(username).setPassword(password).createIceServer()
            }
        }
    } finally {
        connection.disconnect()
    }
}
