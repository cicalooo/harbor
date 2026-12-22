package com.harbor.tv.ui.components

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import com.harbor.tv.ui.theme.HarborColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

private const val TAG = "HarborVoice"
private const val GIVE_UP_MS = 15_000L
private const val NOT_ALLOWED = "Harbor isn't allowed to use the microphone. You can change that in the TV's settings, under Apps."
private const val NOTHING_HEARD = "Didn't catch that. Press OK on the microphone to try again."

/**
 * Puts speech into [text] word by word, using the TV's speech service without any screen of its own.
 * Google TV's own voice screen can hear a title and then never hand it back, so Harbor doesn't use it.
 */
class VoiceInput(private val context: Context, private val text: MutableStateFlow<String>) {
    var listening by mutableStateOf(false)
        private set

    /** How loud the speech is, 0 to 1. */
    var level by mutableFloatStateOf(0f)
        private set
    var problem by mutableStateOf<String?>(null)
        private set

    private var recognizer: SpeechRecognizer? = null
    private var before = ""

    fun start() {
        stop()
        before = text.value
        text.value = ""
        listening = true
        runCatching {
            val session = SpeechRecognizer.createSpeechRecognizer(context)
            recognizer = session
            session.setRecognitionListener(Listener(session))
            session.startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    // A title with stars in it finds nothing
                    .putExtra(RecognizerIntent.EXTRA_MASK_OFFENSIVE_WORDS, false),
            )
        }.onFailure {
            Log.w(TAG, "Could not start", it)
            stop("The TV's speech service didn't start.")
        }
    }

    /** Ends listening. The text from before comes back if nothing was heard. */
    fun stop(problem: String? = null) {
        this.problem = problem
        if (!listening) return
        listening = false
        level = 0f
        recognizer?.destroy()
        recognizer = null
        if (text.value.isBlank()) text.value = before
    }

    fun giveUp() = stop(NOTHING_HEARD.takeIf { text.value.isBlank() })

    fun refused() = stop(NOT_ALLOWED)

    private inner class Listener(private val session: SpeechRecognizer) : RecognitionListener {
        private fun hear(results: Bundle?) {
            val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull { it.isNotBlank() } ?: return
            text.value = heard.trim().trimEnd('.')
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (session === recognizer) hear(partialResults)
        }

        override fun onResults(results: Bundle?) {
            if (session !== recognizer) return
            hear(results)
            giveUp()
        }

        override fun onError(error: Int) {
            if (session !== recognizer) return
            Log.w(TAG, "Speech service error $error")
            when {
                // It can report a timeout after the words already came through
                text.value.isNotBlank() -> stop()
                error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> giveUp()
                error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> refused()
                error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    stop("The TV's speech service needs the internet and couldn't reach it.")
                error == SpeechRecognizer.ERROR_AUDIO -> stop("The microphone didn't start.")
                else -> stop("The TV's speech service stopped (error $error).")
            }
        }

        override fun onRmsChanged(rmsdB: Float) {
            if (session === recognizer) level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
        }

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}

/** Null on a TV without a speech service. The microphone goes off when the page or the app is left. */
@Composable
fun rememberVoiceInput(text: MutableStateFlow<String>): VoiceInput? {
    val context = LocalContext.current
    val voice = remember { if (SpeechRecognizer.isRecognitionAvailable(context)) VoiceInput(context, text) else null } ?: return null
    LaunchedEffect(voice.listening) {
        if (voice.listening) {
            delay(GIVE_UP_MS)
            voice.giveUp()
        }
    }
    BackHandler(enabled = voice.listening) { voice.stop() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { voice.stop() }
    DisposableEffect(voice) { onDispose { voice.stop() } }
    return voice
}

/** OK starts listening, and OK again stops. Android asks for the microphone the first time. */
@Composable
fun VoiceButton(voice: VoiceInput, size: Dp, shape: Shape) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // The microphone is only available once Harbor is back in front
        if (granted) scope.launch { lifecycle.withResumed { voice.start() } } else voice.refused()
    }
    Surface(
        onClick = {
            when {
                voice.listening -> voice.stop()
                context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> voice.start()
                else -> askPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
        },
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (voice.listening) HarborColors.Cyan else HarborColors.Bg.copy(alpha = 0.85f),
            focusedContainerColor = if (voice.listening) HarborColors.Cyan else HarborColors.SurfaceHighlight,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, HarborColors.Border), shape = shape),
            focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = shape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        shape = ClickableSurfaceDefaults.shape(shape),
        modifier = Modifier.size(size),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Icon(
                Icons.Default.Mic,
                contentDescription = if (voice.listening) "Stop listening" else "Search by voice",
                tint = if (voice.listening) HarborColors.Bg else HarborColors.TextPrimary,
                modifier = Modifier
                    .size(24.dp)
                    // Grows with your voice, so you can see it hears you
                    .graphicsLayer {
                        val grow = 1f + 0.5f * voice.level
                        scaleX = grow
                        scaleY = grow
                    },
            )
        }
    }
}
