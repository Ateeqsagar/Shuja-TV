package com.nova.tv

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat

/** A small microphone drawn with lines, so it looks the same on every TV (no icon fonts needed). */
@Composable
fun MicIcon(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val st = w * 0.09f
        drawRoundRect(
            color = tint, topLeft = Offset(w * 0.36f, h * 0.06f), size = Size(w * 0.28f, h * 0.5f),
            cornerRadius = CornerRadius(w * 0.14f, w * 0.14f)
        )
        drawArc(
            color = tint, startAngle = 0f, sweepAngle = 180f, useCenter = false,
            topLeft = Offset(w * 0.22f, h * 0.2f), size = Size(w * 0.56f, h * 0.5f),
            style = Stroke(width = st, cap = StrokeCap.Round)
        )
        drawLine(color = tint, start = Offset(w * 0.5f, h * 0.7f), end = Offset(w * 0.5f, h * 0.9f), strokeWidth = st, cap = StrokeCap.Round)
        drawLine(color = tint, start = Offset(w * 0.34f, h * 0.92f), end = Offset(w * 0.66f, h * 0.92f), strokeWidth = st, cap = StrokeCap.Round)
    }
}

/**
 * Round microphone button next to the search box. OK / tap starts listening; what was said is handed to onText
 * (the caller puts it into the search box, so the results appear at once).
 * Uses the TV's / phone's own speech recognition (Google voice service). The first time, Android asks for
 * the microphone permission.
 */
@Composable
fun VoiceButton(onText: (String) -> Unit) {
    val ctx = LocalContext.current
    val onTextS by rememberUpdatedState(onText)
    var open by remember { mutableStateOf(false) }   // the "Listening" window
    var busy by remember { mutableStateOf(false) }   // microphone is listening right now
    var note by remember { mutableStateOf("") }
    var heard by remember { mutableStateOf("") }
    var rec by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var f by remember { mutableStateOf(false) }

    // Fallback for devices that have their own voice-search screen but no recognition service for apps.
    val intentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            val t = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim().orEmpty()
            if (t.isNotEmpty()) onTextS(t)
        }
    }

    fun stop() {
        val r = rec
        rec = null
        busy = false
        if (r != null) {
            try {
                r.cancel()
                r.destroy()
            } catch (e: Exception) {
            }
        }
    }

    fun close() {
        stop()
        open = false
    }

    fun viaIntent() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a movie, series or channel")
        try {
            intentLauncher.launch(i)
        } catch (e: Exception) {
            Toast.makeText(ctx, "Voice search is not available on this device.", Toast.LENGTH_LONG).show()
        }
    }

    fun begin() {
        stop()
        heard = ""
        note = "Starting microphone…"
        open = true
        try {
            val r = SpeechRecognizer.createSpeechRecognizer(ctx)
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    note = "Listening… say a movie, series or channel"
                }

                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onEndOfSpeech() {
                    note = "Searching…"
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!p.isNullOrBlank()) heard = p
                }

                override fun onResults(results: Bundle?) {
                    val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                    if (t.isNotEmpty()) {
                        close()
                        onTextS(t)
                    } else {
                        busy = false
                        note = "Didn't catch that. Press Try again."
                    }
                }

                override fun onError(error: Int) {
                    busy = false
                    note = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Didn't catch that. Press Try again and speak clearly."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Voice search needs an internet connection."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Allow the microphone for Shuja TV to use voice search."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Voice search is busy. Press Try again."
                        else -> "Voice search could not listen (error $error)."
                    }
                }
            })
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
            r.startListening(i)
            rec = r
            busy = true
        } catch (e: Throwable) {
            busy = false
            note = "Voice search is not available on this device."
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) begin() else Toast.makeText(ctx, "Microphone permission is needed for voice search.", Toast.LENGTH_LONG).show()
    }

    fun click() {
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            viaIntent()
        } else if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            begin()
        } else {
            permLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    DisposableEffect(Unit) { onDispose { stop() } }

    Box(
        Modifier.size(46.dp).clip(CircleShape).background(KeyBg)
            .border(2.dp, if (f) Color.White else Color.Transparent, CircleShape)
            .onFocusChanged { f = it.hasFocus }
            .clickable { click() },
        contentAlignment = Alignment.Center
    ) {
        MicIcon(Modifier.size(24.dp))
    }

    if (open) {
        val fr = remember { FocusRequester() }
        Dialog(
            onDismissRequest = { close() },
            properties = DialogProperties(dismissOnClickOutside = false)
        ) {
            Column(
                Modifier.glass(18.dp).padding(horizontal = 36.dp, vertical = 28.dp).widthIn(min = 320.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                PulsingMic(busy)
                Text(
                    if (heard.isNotEmpty()) "“$heard”" else note,
                    color = Color.White, fontSize = if (heard.isNotEmpty()) 24.sp else 18.sp,
                    fontWeight = if (heard.isNotEmpty()) FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!busy) Btn("Try again", Modifier.focusRequester(fr), fontSize = 18.sp) { begin() }
                    Btn("Cancel", if (busy) Modifier.focusRequester(fr) else Modifier, fill = KeyBg, fontSize = 18.sp) { close() }
                }
            }
        }
        LaunchedEffect(busy) { fr.grab() }
    }
}

@Composable
private fun PulsingMic(active: Boolean, size: Dp = 64.dp) {
    val tr = rememberInfiniteTransition(label = "mic")
    val s by tr.animateFloat(1f, 1.2f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "micScale")
    Box(Modifier.size(size + 24.dp), contentAlignment = Alignment.Center) {
        MicIcon(Modifier.size(size).scale(if (active) s else 1f), tint = if (active) Red else Dim)
    }
}
