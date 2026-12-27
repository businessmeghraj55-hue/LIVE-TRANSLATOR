package com.vira.livetranslator

import android.app.*
import android.content.Intent
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.media.*
import android.os.IBinder
import android.os.Process

class CaptureService : Service() {
    private var projection: MediaProjection? = null
    private var recorder: AudioRecord? = null
    private var worker: Thread? = null
    private var asr: StreamingAsr? = null
    private var tts: NeuralTts? = null
    private var translator: ContextTranslator? = null
    private var ttsDir: java.io.File? = null
    @Volatile private var running = false
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val channel = "capture"; getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(channel, "Media translation", NotificationManager.IMPORTANCE_LOW))
        startForeground(7, Notification.Builder(this, channel).setContentTitle("Live Translator active").setContentText("Capturing permitted media audio").setSmallIcon(android.R.drawable.ic_btn_speak_now).build())
        val resultCode = intent?.getIntExtra("resultCode", 0) ?: 0
        val data = intent?.getParcelableExtra<Intent>("data")
        if (data != null) startCapture(resultCode, data, intent?.getStringExtra("source") ?: "English", intent?.getStringExtra("target") ?: "Hindi", intent?.getBooleanExtra("allowDownload", true) ?: true)
        return START_NOT_STICKY
    }
    private fun startCapture(resultCode: Int, data: Intent, source: String, target: String, allowDownload: Boolean) {
        projection = getSystemService(MediaProjectionManager::class.java).getMediaProjection(resultCode, data)
        val config = AudioPlaybackCaptureConfiguration.Builder(projection!!).addMatchingUsage(AudioAttributes.USAGE_MEDIA).build()
        val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(16000).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
        val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        recorder = AudioRecord.Builder().setAudioFormat(format).setBufferSizeInBytes((min * 2).coerceAtLeast(4096)).setAudioPlaybackCaptureConfig(config).build()
        val manager = ModelManager(this); manager.ensureSpeechModels({ label, progress -> sendBroadcast(Intent(ACTION_PROGRESS).setPackage(packageName).putExtra("label", label).putExtra("progress", progress)) }, { paths ->
            asr = StreamingAsr(paths) { text, _ ->
                sendBroadcast(Intent(ACTION_TRANSCRIPT).setPackage(packageName).putExtra("text", text))
                translator?.translate(text, source, target, allowDownload) { translated, _ ->
                    sendBroadcast(Intent(ACTION_TRANSLATION).setPackage(packageName).putExtra("text", translated))
                    tts?.speak(translated, ttsDir) { }
                }
            }
            tts = NeuralTts(this); manager.ensureTts(target, { _, _ -> }, { dir -> ttsDir = dir }, { ttsDir = null })
            running = true; recorder!!.startRecording(); worker = Thread { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO); val buffer = ShortArray(1600); while (running) { val count = recorder!!.read(buffer, 0, buffer.size); if (count > 0) asr?.acceptPcm(buffer, count) } }.also { it.start() }
        }, { sendBroadcast(Intent(ACTION_ERROR).setPackage(packageName).putExtra("text", it.message ?: "Model download failed")) })
        translator = ContextTranslator(this, TranslatorEngine(this))
    }
    override fun onDestroy() { running = false; worker?.join(500); asr?.close(); translator?.close(); tts?.close(); recorder?.stop(); recorder?.release(); projection?.stop(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
    companion object { const val ACTION_TRANSCRIPT = "com.vira.livetranslator.TRANSCRIPT"; const val ACTION_TRANSLATION = "com.vira.livetranslator.TRANSLATION"; const val ACTION_ERROR = "com.vira.livetranslator.ERROR"; const val ACTION_PROGRESS = "com.vira.livetranslator.PROGRESS" }
}
