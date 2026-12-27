package com.vira.livetranslator

import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.k2fsa.sherpa.onnx.getFeatureConfig
import java.io.File

class StreamingAsr(private val paths: ModelPaths, private val onText: (String, Boolean) -> Unit) {
    private val recognizer: OnlineRecognizer
    private val stream: com.k2fsa.sherpa.onnx.OnlineStream
    private val vad: Vad
    private val vadConfig = VadModelConfig(
        sileroVadModelConfig = SileroVadModelConfig(model = paths.vad.absolutePath, threshold = 0.5f, minSilenceDuration = 0.25f, minSpeechDuration = 0.25f, windowSize = 512, maxSpeechDuration = 12f),
        sampleRate = SAMPLE_RATE, numThreads = 1, provider = "cpu"
    )

    init {
        val model = OnlineModelConfig(transducer = OnlineTransducerModelConfig(paths.encoder.absolutePath, paths.decoder.absolutePath, paths.joiner.absolutePath), tokens = paths.tokens.absolutePath, numThreads = 2, provider = "cpu")
        val config = OnlineRecognizerConfig(featConfig = getFeatureConfig(SAMPLE_RATE, 80), modelConfig = model, endpointConfig = EndpointConfig(EndpointRule(false, 1.0f, 0.0f), EndpointRule(true, 0.7f, 0.0f), EndpointRule(false, 0.0f, 20.0f)), enableEndpoint = true)
        // The Sherpa-ONNX AAR exposes the second constructor parameter as p0, so use
        // positional arguments instead of a named `config` argument.
        recognizer = OnlineRecognizer(null, config)
        stream = recognizer.createStream()
        vad = Vad(null, vadConfig)
    }

    @Synchronized fun acceptPcm(pcm: ShortArray, count: Int) {
        if (count <= 0) return
        val samples = FloatArray(count) { pcm[it] / 32768.0f }
        vad.acceptWaveform(samples)
        while (!vad.empty()) {
            val segment = vad.front(); vad.pop()
            if (segment.samples.isEmpty()) continue
            stream.acceptWaveform(segment.samples, SAMPLE_RATE)
            while (recognizer.isReady(stream)) recognizer.decode(stream)
            val result = recognizer.getResult(stream).text.trim()
            if (result.isNotEmpty()) onText(result, recognizer.isEndpoint(stream))
            if (recognizer.isEndpoint(stream)) recognizer.reset(stream)
        }
    }

    fun close() { stream.release(); recognizer.release(); vad.release() }
    companion object { const val SAMPLE_RATE = 16000 }
}
