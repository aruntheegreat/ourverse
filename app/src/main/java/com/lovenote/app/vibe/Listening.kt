package com.lovenote.app.vibe

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.firebase.firestore.DocumentSnapshot
import java.net.URI

private val videoId = Regex("[A-Za-z0-9_-]{11}")
private const val playerOrigin = "https://ourverse-98c44.web.app"

internal fun youtubeId(link: String): String? {
    val uri = runCatching { URI(link.trim()) }.getOrNull() ?: return null
    if (uri.scheme != "https" || uri.rawUserInfo != null || uri.port != -1) return null
    val id = when (uri.host?.lowercase()) {
        "youtu.be" -> uri.path.removePrefix("/")
        "music.youtube.com", "youtube.com", "www.youtube.com", "m.youtube.com" ->
            if (uri.path == "/watch") uri.rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("v=") }?.removePrefix("v=") else null
        else -> null
    }
    return id?.takeIf(videoId::matches)
}

internal fun sharedYoutubeTrack(text: String): String? =
    text.take(8192).split(Regex("""\s+""")).firstNotNullOfOrNull { token ->
        youtubeId(token)?.let { "https://music.youtube.com/watch?v=$it" }
    }

data class ListeningInvite(val id: String, val video: String, val title: String, val sender: String,
    val status: String, val created: Long, val answered: Long, val position: Double, val running: Boolean, val changed: Long) {
    val pending get() = status == "pending" && System.currentTimeMillis() - created in 0..300_000L
}

internal fun DocumentSnapshot.toListeningInvite(): ListeningInvite? {
    return ListeningInvite(getString("id") ?: return null,
        getString("video")?.takeIf(videoId::matches) ?: return null,
        getString("title") ?: return null, getString("sender") ?: return null,
        getString("status") ?: return null, getTimestamp("created")?.toDate()?.time ?: return null,
        getTimestamp("answered")?.toDate()?.time ?: 0L,
        getDouble("position") ?: 0.0, getBoolean("running") ?: true,
        getTimestamp("changed")?.toDate()?.time ?: 0L)
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun MusicPlayer(video: String, title: String, session: ListeningInvite?, host: Boolean, status: String,
    publish: suspend (Double, Boolean) -> Unit, close: () -> Unit) {
    require(videoId.matches(video))
    val started = session?.takeIf { it.status == "accepted" }?.answered ?: 0L
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (!lifecycle.isAtLeast(Lifecycle.State.RESUMED)) return
    var web by remember { mutableStateOf<WebView?>(null) }
    LaunchedEffect(web, started, session?.changed, host) {
        val view = web ?: return@LaunchedEffect
        if (started == 0L || session == null) return@LaunchedEffect
        while (true) {
            delay(1200)
            val sample = suspendCancellableCoroutine<String?> { continuation ->
                view.evaluateJavascript("window.p && p.getPlayerState ? [p.getPlayerState(),p.getCurrentTime()] : null") {
                    if (continuation.isActive) continuation.resume(it)
                }
            }
            val values = sample?.removeSurrounding("[", "]")?.split(",") ?: continue
            val state = values.firstOrNull()?.trim()?.toIntOrNull() ?: continue
            if (state !in listOf(1, 2, 0)) continue
            val time = values.getOrNull(1)?.trim()?.toDoubleOrNull() ?: continue
            val elapsed = (System.currentTimeMillis() - (session.changed.takeIf { it > 0 } ?: started)).coerceAtLeast(0) / 1000.0
            val expected = session.position + if (session.running) elapsed else 0.0
            val drift = abs(time - expected)
            if (host) {
                if (session.running != (state == 1) || drift > 2.5) publish(time, state == 1)
            } else {
                if (drift > 2.5) view.evaluateJavascript("p.seekTo($expected,true)", null)
                if (session.running && state == 2) view.evaluateJavascript("p.playVideo()", null)
                if (!session.running && state == 1) view.evaluateJavascript("p.pauseVideo()", null)
            }
        }
    }
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
        Column {
            key(video) {
                AndroidView(modifier = Modifier.fillMaxWidth().height(220.dp), factory = { context ->
                    WebView(context).apply {
                        settings.domStorageEnabled = true
                        settings.javaScriptEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        val html = """
                            <meta name="viewport" content="width=device-width,initial-scale=1">
                            <style>html,body,#player{margin:0;width:100%;height:100%}</style>
                            <div id="player"></div><script src="https://www.youtube.com/iframe_api"></script>
                            <script>function onYouTubeIframeAPIReady(){
                              window.p=new YT.Player('player',{videoId:'$video',playerVars:{playsinline:1,origin:'$playerOrigin',enablejsapi:1,controls:1},
                                events:{onReady:function(e){
                                  if ($started > 0) {
                                    var position = ${session?.position ?: 0.0};
                                    if (${session?.running != false}) position += Math.max(0,(Date.now()-${session?.changed?.takeIf { it > 0 } ?: started})/1000);
                                    e.target.seekTo(position,true);
                                  }
                                  if (${started == 0L || session?.running != false}) e.target.playVideo();
                                  else e.target.pauseVideo();
                                },onError:function(){document.body.textContent='YouTube could not play this track here.'}}
                              });
                            }</script>
                        """.trimIndent()
                        web = this
                        loadDataWithBaseURL(playerOrigin, html, "text/html", "UTF-8", null)
                    }
                }, onRelease = { if (web === it) web = null; it.loadUrl("about:blank"); it.destroy() })
            }
            Text(status)
            val context = androidx.compose.ui.platform.LocalContext.current
            TextButton(onClick = { web?.evaluateJavascript("window.p && p.playVideo()", null) }) {
                Text("Play now")
            }
            TextButton(onClick = {
                val link = android.net.Uri.parse("https://music.youtube.com/watch?v=$video")
                try {
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, link))
                    close()
                } catch (_: android.content.ActivityNotFoundException) {
                    android.widget.Toast.makeText(context, "No app can open YouTube Music.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }) { Text("Open in YouTube Music") }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("Close player") } })
}
