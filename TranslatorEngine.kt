package com.vira.livetranslator

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.nl.translate.Translation

class TranslatorEngine(private val context: Context) {
    private var translator: Translator? = null
    private var currentPair: Pair<String, String>? = null

    fun translate(source: String, target: String, text: String, allowDownload: Boolean, done: (String?, Exception?) -> Unit) {
        val pair = source to target
        if (source == target) { done(text, null); return }
        if (currentPair != pair) {
            translator?.close()
            val options = TranslatorOptions.Builder()
                .setSourceLanguage(code(source)).setTargetLanguage(code(target)).build()
            translator = Translation.getClient(options)
            currentPair = pair
        }
        if (!allowDownload) { translator!!.translate(text).addOnSuccessListener { done(it, null) }.addOnFailureListener { done(null, it) }; return }
        translator!!.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener { translator!!.translate(text).addOnSuccessListener { done(it, null) }.addOnFailureListener { done(null, it) } }
            .addOnFailureListener { done(null, it) }
    }

    fun close() { translator?.close() }

    private fun code(language: String): String = when (language) {
        "Hindi" -> TranslateLanguage.HINDI; "English" -> TranslateLanguage.ENGLISH
        "Bengali" -> TranslateLanguage.BENGALI; "Tamil" -> TranslateLanguage.TAMIL
        "Telugu" -> TranslateLanguage.TELUGU; "Marathi" -> TranslateLanguage.MARATHI
        "Spanish" -> TranslateLanguage.SPANISH; "French" -> TranslateLanguage.FRENCH
        "Arabic" -> TranslateLanguage.ARABIC; "Japanese" -> TranslateLanguage.JAPANESE
        else -> TranslateLanguage.ENGLISH
    }
}
