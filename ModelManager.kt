package com.vira.livetranslator

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

data class ModelPaths(val root: File, val encoder: File, val decoder: File, val joiner: File, val tokens: File, val vad: File, val llm: File?, val ttsRoot: File?)

class ModelManager(private val context: Context) {
    companion object {
        private const val VAD_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx"
        private const val ASR_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemotron-3.5-asr-streaming-0.6b-560ms-int8-2026-06-11.tar.bz2"
        private const val LLM_URL = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_seq128_q8_ekv1280.task"
        private const val HINDI_TTS_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-hi_IN-rohan-medium.tar.bz2"
        private const val ENGLISH_TTS_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-libritts_r-medium.tar.bz2"
    }
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val models = File(context.filesDir, "models")

    fun ensureSpeechModels(onProgress: (String, Int) -> Unit, onReady: (ModelPaths) -> Unit, onError: (Exception) -> Unit) {
        executor.execute {
            try {
                val asrDir = File(models, "nemotron-streaming"); asrDir.mkdirs()
                val vad = File(models, "silero_vad.onnx")
                if (!vad.exists()) download(VAD_URL, vad, onProgress, "Silero VAD", null)
                val files = findAsrFiles(asrDir)
                if (files == null) { val archive = File(models, "asr.tar.bz2"); if (!archive.exists()) download(ASR_URL, archive, onProgress, "Streaming ASR", null); unpack(archive, asrDir, onProgress); }
                val resolved = findAsrFiles(asrDir) ?: throw IllegalStateException("ASR archive did not contain encoder, decoder, joiner and tokens files")
                main.post { onReady(ModelPaths(models, resolved.encoder, resolved.decoder, resolved.joiner, resolved.tokens, vad, findLlm(), File(models, "tts"))) }
            } catch (e: Exception) { main.post { onError(e) } }
        }
    }

    fun ensureLlm(onProgress: (Int) -> Unit, onReady: (File) -> Unit, onError: (Exception) -> Unit) {
        executor.execute { try { val file = File(models, "qwen2.5-1.5b-instruct-q8.task"); if (!file.exists()) download(LLM_URL, file, { _, p -> onProgress(p) }, "Qwen translation model", null); main.post { onReady(file) } } catch (e: Exception) { main.post { onError(e) } } }
    }

    fun ensureTts(language: String, onProgress: (Int) -> Unit, onReady: (File?) -> Unit, onError: (Exception) -> Unit) {
        val url = when (language) { "Hindi" -> HINDI_TTS_URL; "English" -> ENGLISH_TTS_URL; else -> null }
        if (url == null) { main.post { onReady(null) }; return }
        executor.execute { try { val dir = File(models, "tts/${language.lowercase()}"); dir.mkdirs(); if (dir.walkTopDown().none { it.isFile && it.extension == "onnx" }) { val archive = File(dir, "tts.tar.bz2"); if (!archive.exists()) download(url, archive, { _, p -> onProgress(p) }, "$language neural voice", null); unpack(archive, dir, onProgress) }; main.post { onReady(dir) } } catch (e: Exception) { main.post { onError(e) } } }
    }

    private fun findLlm(): File? = File(models, "qwen2.5-1.5b-instruct-q8.task").takeIf { it.exists() }
    private data class AsrFiles(val encoder: File, val decoder: File, val joiner: File, val tokens: File)
    private fun findAsrFiles(root: File): AsrFiles? { val all = root.walkTopDown().filter { it.isFile }.toList(); val encoder = all.firstOrNull { it.name.contains("encoder") && it.extension == "onnx" }; val decoder = all.firstOrNull { it.name.contains("decoder") && it.extension == "onnx" }; val joiner = all.firstOrNull { it.name.contains("joiner") && it.extension == "onnx" }; val tokens = all.firstOrNull { it.name == "tokens.txt" }; return if (encoder != null && decoder != null && joiner != null && tokens != null) AsrFiles(encoder, decoder, joiner, tokens) else null }
    private fun download(url: String, target: File, onProgress: (String, Int) -> Unit, label: String, sha256: String?) { val conn = URL(url).openConnection() as HttpURLConnection; conn.connectTimeout = 30000; conn.readTimeout = 120000; conn.setRequestProperty("User-Agent", "LiveTranslator/1.0"); conn.connect(); if (conn.responseCode !in 200..299) throw IllegalStateException("Download failed $label: HTTP ${conn.responseCode}"); val total = conn.contentLengthLong; var done = 0L; target.parentFile?.mkdirs(); conn.inputStream.use { input -> FileOutputStream(target).use { output -> val buffer = ByteArray(1024 * 64); while (true) { val n = input.read(buffer); if (n < 0) break; output.write(buffer, 0, n); done += n; val p = if (total > 0) (done * 100 / total).toInt() else 0; main.post { onProgress(label, p) } } } }; conn.disconnect(); if (sha256 != null && sha256.length == 64 && sha256(target) != sha256) { target.delete(); throw IllegalStateException("Checksum failed for $label") } }
    private fun unpack(archive: File, dest: File, onProgress: (String, Int) -> Unit) {
        BZip2CompressorInputStream(BufferedInputStream(archive.inputStream())).use { input ->
            val header = ByteArray(512)
            while (true) {
                readFully(input, header)
                if (header.all { it == 0.toByte() }) break
                val name = String(header, 0, 100).trim { it <= ' ' || it == '\u0000' }
                if (name.isBlank()) break
                val sizeText = String(header, 124, 12).trim { it <= ' ' || it == '\u0000' }
                val size = sizeText.toLongOrNull(8) ?: throw IllegalStateException("Invalid tar entry size")
                val out = File(dest, name)
                val root = dest.canonicalFile
                if (out.canonicalFile != root && !out.canonicalFile.path.startsWith(root.path + File.separator)) {
                    throw SecurityException("Blocked unsafe model archive path: $name")
                }
                if (name.endsWith('/')) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    FileOutputStream(out).use { output ->
                        var remaining = size
                        val buffer = ByteArray(8192)
                        while (remaining > 0) {
                            val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                            if (count < 0) throw IllegalStateException("Truncated model archive")
                            output.write(buffer, 0, count)
                            remaining -= count
                        }
                    }
                }
                var padding = (512 - (size % 512)) % 512
                while (padding > 0) {
                    val skipped = input.skip(padding)
                    if (skipped <= 0) throw IllegalStateException("Truncated model archive padding")
                    padding -= skipped
                }
                onProgress("Extracting model", 100)
            }
        }
    }
    private fun readFully(input: java.io.InputStream, buffer: ByteArray) {
        var offset = 0
        while (offset < buffer.size) {
            val count = input.read(buffer, offset, buffer.size - offset)
            if (count < 0) throw IllegalStateException("Truncated model archive header")
            offset += count
        }
    }
    private fun sha256(file: File): String { val md = MessageDigest.getInstance("SHA-256"); file.inputStream().use { input -> val b = ByteArray(8192); while (true) { val n = input.read(b); if (n <= 0) break; md.update(b, 0, n) } }; return md.digest().joinToString("") { "%02x".format(it) } }
}
