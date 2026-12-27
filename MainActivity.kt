package com.vira.livetranslator

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.View
import android.widget.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private lateinit var status: TextView
    private lateinit var liveText: TextView
    private lateinit var speech: SpeechRecognizer
    private lateinit var tts: TextToSpeech
    private lateinit var engine: TranslatorEngine
    private lateinit var contextTranslator: ContextTranslator
    private lateinit var neuralTts: NeuralTts
    private lateinit var modelProgress: ProgressBar
    private var neuralTtsDir: java.io.File? = null
    private var listening = false
    private var source = "Hindi"
    private var target = "English"
    private var allowDownload = true
    private val resultReceiver = object : BroadcastReceiver() { override fun onReceive(context: Context?, intent: Intent?) { if (intent?.action == CaptureService.ACTION_PROGRESS) { modelProgress.visibility = View.VISIBLE; modelProgress.progress = intent.getIntExtra("progress", 0); status.text = intent.getStringExtra("label") ?: "Downloading model"; return }; val text = intent?.getStringExtra("text") ?: return; liveText.text = text; status.text = if (intent.action == CaptureService.ACTION_TRANSLATION) "Media translated" else "Media speech detected"; if (intent.action == CaptureService.ACTION_TRANSLATION) speak(text) } }
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        status.text = if (ok) "Mic ready — बोलना शुरू करें" else "Microphone permission required"
    }
    private val projection = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            ContextCompat.startForegroundService(this, Intent(this, CaptureService::class.java).putExtra("resultCode", result.resultCode).putExtra("data", result.data).putExtra("source", source).putExtra("target", target).putExtra("allowDownload", allowDownload))
            status.text = "Media capture चल रहा है — live subtitles तैयार होंगे"
        } else status.text = "Media capture permission cancelled"
    }

    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContentView(R.layout.activity_main)
        status = findViewById(R.id.status); liveText = findViewById(R.id.liveText); modelProgress = findViewById(R.id.modelProgress)
        val langs = listOf("Hindi", "English", "Bengali", "Tamil", "Telugu", "Marathi", "Spanish", "French", "Arabic", "Japanese")
        val sourceSpinner = findViewById<Spinner>(R.id.sourceLanguage); val targetSpinner = findViewById<Spinner>(R.id.targetLanguage)
        sourceSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, langs)
        targetSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, langs)
        sourceSpinner.setSelection(0); targetSpinner.setSelection(1)
        sourceSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener { override fun onNothingSelected(p: AdapterView<*>?) {} override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { source = langs[pos] } }
        targetSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener { override fun onNothingSelected(p: AdapterView<*>?) {} override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { target = langs[pos] } }
        findViewById<RadioGroup>(R.id.modeGroup).setOnCheckedChangeListener { _, id -> allowDownload = id == R.id.onlineMode; status.text = if (allowDownload) "Online mode: language model download allowed" else "Offline mode: only downloaded models will be used" }
        engine = TranslatorEngine(this); contextTranslator = ContextTranslator(this, engine); neuralTts = NeuralTts(this); tts = TextToSpeech(this, this); speech = SpeechRecognizer.createSpeechRecognizer(this); speech.setRecognitionListener(listener)
        registerReceiver(resultReceiver, IntentFilter().apply { addAction(CaptureService.ACTION_TRANSCRIPT); addAction(CaptureService.ACTION_TRANSLATION); addAction(CaptureService.ACTION_ERROR); addAction(CaptureService.ACTION_PROGRESS) })
        val models = ModelManager(this)
        models.ensureSpeechModels({ label, p -> runOnUiThread { modelProgress.visibility = View.VISIBLE; modelProgress.progress = p; status.text = label } }, { modelProgress.visibility = View.GONE; status.text = "Offline speech models ready" }, { modelProgress.visibility = View.GONE; status.text = "Speech model download failed; ML Kit fallback active" })
        models.ensureLlm({ p -> runOnUiThread { modelProgress.visibility = View.VISIBLE; modelProgress.progress = p; status.text = "Downloading context model" } }, { contextTranslator.loadLlm(it); modelProgress.visibility = View.GONE; status.text = "Local context model ready" }, { modelProgress.visibility = View.GONE; status.text = "Using ML Kit translation fallback" })
        models.ensureTts(target, { p -> runOnUiThread { modelProgress.visibility = View.VISIBLE; modelProgress.progress = p; status.text = "Downloading neural voice" } }, { neuralTtsDir = it; modelProgress.visibility = View.GONE }, { neuralTtsDir = null; modelProgress.visibility = View.GONE })
        findViewById<Button>(R.id.micButton).setOnClickListener { requestMic() }
        findViewById<Button>(R.id.stopButton).setOnClickListener { stopListening() }
        findViewById<Button>(R.id.mediaButton).setOnClickListener { requestMediaCapture() }
    }
    private fun requestMic() { if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) micPermission.launch(Manifest.permission.RECORD_AUDIO) else startListening() }
    private fun requestMediaCapture() { val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager; projection.launch(mgr.createScreenCaptureIntent()) }
    private fun startListening() { listening = true; status.text = "सुन रहा हूँ… बोलिए"; speech.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply { putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale(source)); putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM); putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true); putExtra(RecognizerIntent.EXTRA_MASK_OFFENSIVE_WORDS, false) }) }
    private fun stopListening() { listening = false; speech.stopListening(); status.text = "Translation stopped" }
    private fun locale(language: String) = when(language) { "Hindi" -> "hi-IN"; "Bengali" -> "bn-IN"; "Tamil" -> "ta-IN"; "Telugu" -> "te-IN"; "Marathi" -> "mr-IN"; "Spanish" -> "es-ES"; "French" -> "fr-FR"; "Arabic" -> "ar-SA"; "Japanese" -> "ja-JP"; else -> "en-US" }
    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(p: Bundle?) { }
        override fun onBeginningOfSpeech() { status.text = "आवाज़ मिल गई…" }
        override fun onRmsChanged(v: Float) { }
        override fun onBufferReceived(b: ByteArray?) { }
        override fun onEndOfSpeech() { if (listening) status.text = "Translate कर रहा हूँ…" }
        override fun onError(error: Int) { if (listening) { status.text = "फिर से सुन रहा हूँ…"; startListening() } }
        override fun onResults(b: Bundle?) { val text = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return; translate(text); if (listening) startListening() }
        override fun onPartialResults(b: Bundle?) { val text = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return; liveText.text = text }
        override fun onEvent(t: Int, p: Bundle?) { }
    }
    private fun translate(text: String) { contextTranslator.translate(text, source, target, allowDownload) { result, usedLlm -> runOnUiThread { liveText.text = result; status.text = if (usedLlm) "Translated with local context model" else "Translated with ML Kit • $source → $target"; speak(result) } } }
    private fun speak(result: String) { neuralTts.speak(result, neuralTtsDir) { runOnUiThread { if (::tts.isInitialized) { tts.language = Locale.forLanguageTag(locale(target)); tts.speak(result, TextToSpeech.QUEUE_FLUSH, null, "live") } } } }
    override fun onInit(code: Int) { if (code == TextToSpeech.SUCCESS) tts.language = Locale.US }
    override fun onDestroy() { stopListening(); speech.destroy(); contextTranslator.close(); neuralTts.close(); engine.close(); tts.shutdown(); unregisterReceiver(resultReceiver); super.onDestroy() }
}
