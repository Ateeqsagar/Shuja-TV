package com.nova.tv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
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
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

/**
 * Trailers play in the app's own video player (no web page, no YouTube app needed):
 *  - TrailerScreen: full-screen window opened by the Trailer button. Back closes, OK pauses.
 *  - TrailerPreview: small window that pops up by itself when a movie or series stays selected for a moment.
 * If no way of playing the trailer works, the full-screen window offers "Open in YouTube".
 */

/** Tries the playing options one after the other (best first) until one starts. */
private class TrailerRunner(
    private val options: List<StreamOption>,
    val exo: ExoPlayer,
    private val onBuffering: (Boolean) -> Unit,
    private val onEnded: () -> Unit,
    private val onFailed: () -> Unit
) : Player.Listener {
    private val h = Handler(Looper.getMainLooper())
    private var idx = -1
    private val giveUp = Runnable { next() }

    fun start() {
        next()
    }

    private fun next() {
        h.removeCallbacks(giveUp)
        idx++
        if (idx >= options.size) {
            onFailed()
            return
        }
        try {
            exo.stop()
            exo.setMediaSource(source(options[idx]))
            exo.prepare()
            exo.playWhenReady = true
            h.postDelayed(giveUp, 15000)
        } catch (e: Exception) {
            next()
        }
    }

    private fun source(o: StreamOption): MediaSource {
        val http = DefaultHttpDataSource.Factory().setUserAgent(o.ua)
            .setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(10000).setReadTimeoutMs(15000)
        val a = o.audio
        if (a != null) {
            val pf = ProgressiveMediaSource.Factory(http)
            return MergingMediaSource(pf.createMediaSource(MediaItem.fromUri(o.video)), pf.createMediaSource(MediaItem.fromUri(a)))
        }
        val b = MediaItem.Builder().setUri(o.video)
        if (o.label.endsWith("hls")) b.setMimeType(MimeTypes.APPLICATION_M3U8)
        return DefaultMediaSourceFactory(http).createMediaSource(b.build())
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        onBuffering(playbackState == Player.STATE_BUFFERING)
        if (playbackState == Player.STATE_READY) h.removeCallbacks(giveUp)
        if (playbackState == Player.STATE_ENDED) onEnded()
    }

    override fun onPlayerError(error: PlaybackException) {
        next()
    }

    fun release() {
        h.removeCallbacks(giveUp)
        exo.removeListener(this)
        exo.release()
    }
}

@Composable
private fun TrailerPlayer(
    options: List<StreamOption>, volume: Float, paused: Boolean, modifier: Modifier,
    onEnded: () -> Unit, onFailed: () -> Unit
) {
    val ctx = LocalContext.current
    val endS by rememberUpdatedState(onEnded)
    val failS by rememberUpdatedState(onFailed)
    var buffering by remember(options) { mutableStateOf(true) }
    val exo = remember(options) { ExoPlayer.Builder(ctx).build().also { it.volume = volume } }
    val runner = remember(options) { TrailerRunner(options, exo, { buffering = it }, { endS() }, { failS() }) }
    DisposableEffect(runner) {
        exo.addListener(runner)
        runner.start()
        onDispose { runner.release() }
    }
    LaunchedEffect(volume) { exo.volume = volume }
    LaunchedEffect(paused) { exo.playWhenReady = !paused }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) exo.pause() }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }
    Box(modifier.background(Color.Black)) {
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
        if (buffering) CircularProgressIndicator(Modifier.align(Alignment.Center).size(40.dp), color = Red, strokeWidth = 4.dp)
    }
}

// ---------------- full-screen trailer (Trailer button) ----------------

@Composable
fun TrailerScreen(vm: Vm, req: TrailerReq) {
    // Set when none of the ways of playing worked.
    var failed by remember(req) { mutableStateOf(false) }
    var paused by remember(req) { mutableStateOf(false) }
    var strip by remember(req) { mutableStateOf(true) }
    val playable = !req.searching && req.options.isNotEmpty() && !failed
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
                !playable -> TrailerMessage(vm, req)
                else -> {
                    val fr = remember { FocusRequester() }
                    LaunchedEffect(Unit) { fr.grab() }
                    Box(
                        Modifier.fillMaxSize().focusRequester(fr).focusable().onPreviewKeyEvent { e ->
                            val k = e.key
                            val ok = k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter || k == Key.MediaPlayPause
                            if (ok && e.type == KeyEventType.KeyUp) paused = !paused
                            ok
                        }
                    ) {
                        TrailerPlayer(req.options, 1f, paused, Modifier.fillMaxSize(), onEnded = { vm.closeTrailer() }, onFailed = { failed = true })
                    }
                }
            }
            if (strip && playable) {
                Box(
                    Modifier.align(Alignment.TopStart).background(Brush.verticalGradient(listOf(Color.Black.copy(.75f), Color.Transparent)))
                        .padding(horizontal = 40.dp, vertical = 22.dp)
                ) {
                    Text(
                        "Trailer  |  ${req.title}      OK pause      Back close", color = Color.White, fontSize = 18.sp,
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
    val found = req.ytId.isNotBlank() || req.options.isNotEmpty()
    Column(
        Modifier.fillMaxSize().padding(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            if (found) "This trailer can't be played inside the app" else "No trailer found",
            color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
        )
        Text(req.title, color = Dim, fontSize = 18.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        // What went wrong, for troubleshooting.
        if (req.note.isNotBlank()) {
            Text(req.note, color = Dim.copy(.7f), fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 28.dp)) {
            Btn(
                if (req.ytId.isNotBlank()) "Open in YouTube" else "Search on YouTube", Modifier.focusRequester(fr), fill = Color.White, textColor = Color.Black
            ) { openYoutube(ctx, req.ytId, req.title) }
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

// ---------------- pop-up preview (a title stays selected for a moment) ----------------

/**
 * Small window, on the side of the screen away from the selected card, that plays the trailer by itself.
 * It never takes focus, so the remote keeps working on the cards underneath. It closes when the selection
 * moves on, when the trailer ends, or when any other screen opens.
 */
@Composable
fun TrailerPreview(vm: Vm) {
    val p = vm.previewReq
    val blocked = vm.movie != null || vm.detail != null || vm.trailerReq != null || vm.playing != null ||
        vm.settingsOpen || vm.menu != null || vm.pinReq != null || vm.resumeReq != null || vm.profilePick
    LaunchedEffect(blocked) { if (blocked) vm.stopPreview() }
    if (p != null && !blocked) {
        val shape = RoundedCornerShape(12.dp)
        Box(Modifier.fillMaxSize().padding(start = 28.dp, end = 28.dp, top = 84.dp)) {
            Box(
                Modifier.align(if (p.left) Alignment.TopStart else Alignment.TopEnd).width(400.dp).aspectRatio(16f / 9f)
                    .shadow(16.dp, shape).clip(shape).background(Color.Black).border(2.dp, Color.White.copy(.45f), shape)
            ) {
                TrailerPlayer(
                    p.req.options, if (vm.cfg.autoTrailer == 1) 0f else 1f, false, Modifier.fillMaxSize(),
                    onEnded = { vm.stopPreview() }, onFailed = { vm.stopPreview() }
                )
                Text(
                    "Trailer  |  ${p.item.name}", color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.Black.copy(.6f)).padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}
