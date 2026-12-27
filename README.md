# Live Translator Android app

Android-first app for online/offline live translation. Microphone mode uses Android SpeechRecognizer with offensive-word masking disabled plus ML Kit fallback; media playback mode uses Sherpa-ONNX streaming ASR with Silero VAD over 16 kHz PCM, an on-device quantized Qwen2.5-1.5B verbatim translator, and Sherpa-ONNX Piper/VITS TTS with native Android TTS fallback. Transcripts and translations preserve slang, tone, punctuation and explicit words as returned by the models. It requests Android MediaProjection permission and captures permitted media playback PCM in a foreground service.

## Build

Open this folder in Android Studio and let Gradle sync. The project needs Android SDK 35 and an Android 10+ device. Push the folder to GitHub and the included workflow builds `app-debug.apk` and publishes it as a workflow artifact.

## Important platform limits

Android only exposes playback audio when the source app permits playback capture. Protected/DRM media may return silence. Cellular call audio is not available to an ordinary third-party app. Online mode allows first-run model downloads; offline mode uses cached Sherpa/ML Kit models. The multilingual ASR archive covers a finite set of locales; “all languages” requires adding another model pack.
