package com.vira.livetranslator

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.getOfflineTtsConfig
import java.io.File
import java.util.concurrent.Executors

class NeuralTts(private val context: Context) {
    private val executor = Executors.newSingleThreadExecutor()
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var engine: OfflineTts? = null
    private var loadedDir: File? = null

    fun speak(text: String, modelDir: File?, fallback: () -> Unit) {
        if (modelDir == null) { fallback(); return }
        executor.execute {
            try {
                if (loadedDir?.absolutePath != modelDir.absolutePath) { engine?.release(); engine = create(modelDir); loadedDir = modelDir }
                val speed = when {
                    text.contains('!') || text.contains('?') -> 1.03f
                    text.contains(',') || text.contains(';') || text.contains(':') -> 0.97f
                    else -> 1.0f
                }
                val audio = engine!!.generate(text, sid = 0, speed = speed)
                val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build()
                audioManager.requestAudioFocus(focus)
                val track = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setAudioFormat(android.media.AudioFormat.Builder().setSampleRate(audio.sampleRate).setEncoding(android.media.AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build()).setBufferSizeInBytes(audio.samples.size * 4).setTransferMode(AudioTrack.MODE_STATIC).build()
                track.write(audio.samples, 0, audio.samples.size, AudioTrack.WRITE_BLOCKING); track.play(); while (track.playState == AudioTrack.PLAYSTATE_PLAYING) Thread.sleep(30); track.stop(); track.release(); audioManager.abandonAudioFocusRequest(focus)
            } catch (_: Exception) { fallback() }
        }
    }

    private fun create(dir: File): OfflineTts { val model = dir.walkTopDown().first { it.isFile && it.extension == "onnx" && !it.name.contains("espeak") }; val tokens = dir.walkTopDown().firstOrNull { it.isFile && it.name == "tokens.txt" } ?: throw IllegalStateException("TTS tokens file missing"); val lexicon = dir.walkTopDown().firstOrNull { it.isFile && it.name.startsWith("lexicon") }; val dataDir = dir.walkTopDown().firstOrNull { it.isDirectory && it.name == "espeak-ng-data" }; val config = getOfflineTtsConfig(modelDir = dir.absolutePath, modelName = model.absolutePath, lexicon = lexicon?.absolutePath ?: "", dataDir = dataDir?.absolutePath ?: "", numThreads = 2); return OfflineTts(assetManager = null, config = config) }
    fun close() { engine?.release(); executor.shutdownNow() }
}
