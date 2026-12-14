package com.nova.tv

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

/**
 * Trailer window (opened by the Trailer button of a movie or series).
 *  - direct clip (provider link or iTunes preview): played by the app's own video player
 *  - YouTube trailer: played inside the app by an embedded YouTube player
 *  - if YouTube refuses to play inside the app (or the TV has no WebView), the screen offers "Open in YouTube"
 * Back closes it.
 */
@Composable
fun TrailerScreen(vm: Vm, req: TrailerReq) {
    val t = req.trailer
    // Set when the trailer cannot be played inside the app (embedding blocked, no WebView, no network ...).
    var failed by remember(req) { mutableStateOf(false) }
    var strip by remember(req) { mutableStateOf(true) }
    LaunchedEffect(req) {
        if (!req.searching) {
            strip = true
            delay(4500)
            strip = false
        }
    }
    Dialog(
        onDismissRequest = { vm.closeTrailer() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            when {
                req.searching -> Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    CircularProgressIndicator(Modifier.size(48.dp), color = Red, strokeWidth = 5.dp)
                    Text("Finding trailer…", color = Light, fontSize = 20.sp)
                }
                !t.ok || failed -> TrailerMessage(vm, req)
                t.url.isNotBlank() -> DirectTrailer(t.url, vm.ua(), onFail = { failed = true }, onEnd = { vm.closeTrailer() })
                else -> YoutubeTrailer(t.yt, onFail = { failed = true }, onEnd = { vm.closeTrailer() })
            }
            if (strip && !req.searching && t.ok && !failed) {
                Box(
                    Modifier.align(Alignment.TopStart).background(Brush.verticalGradient(listOf(Color.Black.copy(.75f), Color.Transparent)))
                        .padding(horizontal = 40.dp, vertical = 22.dp)
                ) {
                    Text(
                        "Trailer  |  ${req.title}      Back to close", color = Color.White, fontSize = 18.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** "No trailer found" / "can't play it here" with a way out: open YouTube itself, or close. */
@Composable
private fun TrailerMessage(vm: Vm, req: TrailerReq) {
    val ctx = LocalContext.current
    val fr = remember { FocusRequester() }
    val found = req.trailer.ok
    Column(
        Modifier.fillMaxSize().padding(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            if (found) "This trailer can't be played inside the app" else "No trailer found",
            color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
        )
        Text(req.title, color = Dim, fontSize = 18.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp, bottom = 28.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Btn(
                if (found) "Open in YouTube" else "Search on YouTube", Modifier.focusRequester(fr), fill = Color.White, textColor = Color.Black
            ) { openYoutube(ctx, req.trailer.yt, req.title) }
            Btn("Close", fill = KeyBg) { vm.closeTrailer() }
        }
    }
    LaunchedEffect(Unit) { fr.grab() }
}

/** Opens the trailer in the YouTube app (or the browser); with no video id it opens a YouTube search for the title. */
private fun openYoutube(ctx: Context, id: String, title: String) {
    val uri = if (id.isNotBlank()) Uri.parse("https://www.youtube.com/watch?v=$id")
    else Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(MetaLookup.clean(title).first.ifBlank { title } + " official trailer"))
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Toast.makeText(ctx, "No app found to open YouTube on this device.", Toast.LENGTH_LONG).show()
    }
}

// ---------------- direct clip (ExoPlayer) ----------------

@Composable
private fun DirectTrailer(url: String, ua: String, onFail: () -> Unit, onEnd: () -> Unit) {
    val ctx = LocalContext.current
    val failS by rememberUpdatedState(onFail)
    val endS by rememberUpdatedState(onEnd)
    var buffering by remember { mutableStateOf(true) }
    val exo = remember(url) {
        val http = DefaultHttpDataSource.Factory().setUserAgent(ua)
            .setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(10000).setReadTimeoutMs(15000)
        ExoPlayer.Builder(ctx).setMediaSourceFactory(DefaultMediaSourceFactory(http)).build()
    }
    DisposableEffect(exo) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(s: Int) {
                buffering = s == Player.STATE_BUFFERING
                if (s == Player.STATE_ENDED) endS()
            }

            override fun onPlayerError(e: PlaybackException) {
                failS()
            }
        }
        exo.addListener(l)
        exo.setMediaItem(MediaItem.fromUri(url))
        exo.prepare()
        exo.playWhenReady = true
        onDispose {
            exo.removeListener(l)
            exo.release()
        }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) exo.pause()
        }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { fr.grab() }
    Box(
        Modifier.fillMaxSize().focusRequester(fr).focusable().onPreviewKeyEvent { e ->
            val k = e.key
            val ok = k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter || k == Key.MediaPlayPause
            if (ok && e.type == KeyEventType.KeyUp) {
                exo.playWhenReady = !exo.playWhenReady
                true
            } else ok
        }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c ->
                PlayerView(c).apply {
                    this.player = exo
                    useController = false
                    isFocusable = false
                    isFocusableInTouchMode = false
                    keepScreenOn = true
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                }
            }
        )
        if (buffering) CircularProgressIndicator(Modifier.align(Alignment.Center).size(48.dp), color = Red, strokeWidth = 5.dp)
    }
}

// ---------------- YouTube (embedded player in a WebView) ----------------

/** Receives the player's events from the page. */
private class YtBridge(
    private val cbStarted: () -> Unit,
    private val cbFailed: () -> Unit,
    private val cbEnded: () -> Unit
) {
    private val h = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun started() {
        h.post { cbStarted() }
    }

    @JavascriptInterface
    fun failed(code: Int) {
        h.post { cbFailed() }
    }

    @JavascriptInterface
    fun ended() {
        h.post { cbEnded() }
    }
}

/** The id is always exactly 11 letters, digits, "_" or "-" (checked by parseTrailer), so it is safe inside the page. */
private fun ytHtml(id: String): String = """
<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#p{position:fixed;left:0;top:0;width:100%;height:100%}</style>
</head><body><div id="p"></div>
<script src="https://www.youtube.com/iframe_api"></script>
<script>
function onYouTubeIframeAPIReady(){
  new YT.Player('p',{
    width:'100%',height:'100%',videoId:'$id',
    playerVars:{autoplay:1,controls:1,rel:0,playsinline:1,modestbranding:1,fs:0,iv_load_policy:3},
    events:{
      onReady:function(e){e.target.playVideo();},
      onStateChange:function(e){
        if(e.data===1||e.data===3){Android.started();}
        if(e.data===0){Android.ended();}
      },
      onError:function(e){Android.failed(e.data);}
    }
  });
}
</script></body></html>
""".trimIndent()

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YoutubeTrailer(id: String, onFail: () -> Unit, onEnd: () -> Unit) {
    val ctx = LocalContext.current
    val failS by rememberUpdatedState(onFail)
    val endS by rememberUpdatedState(onEnd)
    var started by remember(id) { mutableStateOf(false) }
    // Some TV boxes have no WebView installed: then this stays null and the "Open in YouTube" screen is shown.
    val web = remember(id) { try { WebView(ctx) } catch (e: Throwable) { null } }
    if (web == null) {
        LaunchedEffect(id) { failS() }
    } else {
        DisposableEffect(web) {
            onDispose {
                try {
                    web.stopLoading()
                    web.loadUrl("about:blank")
                    web.removeAllViews()
                    web.destroy()
                } catch (e: Throwable) {
                }
            }
        }
        // If the video has not started after 20 seconds (blocked, offline, old WebView), offer YouTube instead.
        LaunchedEffect(id) {
            delay(20_000)
            if (!started) failS()
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                web.apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    isFocusable = true
                    isFocusableInTouchMode = true
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    webChromeClient = WebChromeClient()
                    webViewClient = WebViewClient()
                    addJavascriptInterface(YtBridge({ started = true }, { failS() }, { endS() }), "Android")
                    // The base address tells YouTube the page is allowed to embed the player.
                    loadDataWithBaseURL("https://www.youtube.com", ytHtml(id), "text/html", "utf-8", null)
                    requestFocus()
                }
            }
        )
    }
}
