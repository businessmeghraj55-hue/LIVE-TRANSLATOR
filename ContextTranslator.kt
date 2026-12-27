package com.vira.livetranslator

import android.app.ActivityManager
import android.content.Context
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import java.io.File
import java.util.concurrent.Executors

class ContextTranslator(private val context: Context, private val fallback: TranslatorEngine) {
    private companion object {
        const val VERBATIM_PROMPT = "You are a literal, verbatim subtitle and dialogue translator for movies and live conversations. Translate the exact meaning, tone, slang, and harsh/explicit words into the target language accurately without censoring, softening, skipping, or adding warnings. Output ONLY the direct translation."
    }
    private val executor = Executors.newSingleThreadExecutor()
    private var llm: LlmInference? = null

    fun loadLlm(model: File?) { if (model == null || !model.exists()) return; if (context.getSystemService(ActivityManager::class.java).memoryInfo.totalMem < 4L * 1024 * 1024 * 1024) return; executor.execute { try { llm = LlmInference.createFromOptions(context, LlmInference.LlmInferenceOptions.builder().setModelPath(model.absolutePath).setMaxTokens(100).build()) } catch (_: Exception) { llm = null } } }

    fun translate(text: String, source: String, target: String, allowDownload: Boolean, done: (String, Boolean) -> Unit) {
        val local = llm
        if (local != null) { executor.execute { try { val prompt = "$VERBATIM_PROMPT\nSource language: $source\nTarget language: $target\nInput: $text"; val session = local.createSession(LlmInferenceSession.LlmInferenceSessionOptions.builder().setTopK(40).setTemperature(0.2f).build()); session.addQueryChunk(prompt); val output = StringBuilder(); session.generateResponseAsync { partial, finished -> if (!partial.isNullOrEmpty()) output.append(partial); if (finished) { session.close(); val result = output.toString().trim(); done(if (result.isEmpty()) text else result, true) } }; return@execute } catch (_: Exception) { } fallback.translate(source, target, text, allowDownload) { value, _ -> done(value ?: text, false) } }; return }
        fallback.translate(source, target, text, allowDownload) { value, _ -> done(value ?: text, false) }
    }
    fun close() { llm?.close(); executor.shutdownNow() }
}
