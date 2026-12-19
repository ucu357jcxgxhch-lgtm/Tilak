package inc.`fun`.joyride

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.speech.tts.TextToSpeech
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject

/**
 * Stand-alone Hindi voice assistant. Speech recognition and speech output use Android's
 * installed Hindi speech services; Groq is used only for text reasoning.
 */
class VoiceAssistantActivity : Activity(), TextToSpeech.OnInitListener {
    private val worker = Executors.newSingleThreadExecutor()
    private val history = mutableListOf<Pair<String, String>>()
    private lateinit var transcript: TextView
    private lateinit var status: TextView
    private lateinit var listenButton: Button
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var listening = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(8, 13, 28)
        window.navigationBarColor = Color.rgb(8, 13, 28)
        buildScreen()
        tts = TextToSpeech(this, this)
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.text = "इस फोन में Speech Recognition सेवा उपलब्ध नहीं है। Google Speech Services इंस्टॉल/अपडेट करें।"
            listenButton.isEnabled = false
        }
        if (readApiKey().isNullOrBlank()) showApiKeyDialog()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            setBackgroundColor(Color.rgb(8, 13, 28))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val heading = TextView(this).apply {
            text = "JOY • हिंदी AI"
            textSize = 23f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
        }
        val settings = Button(this).apply {
            text = "API KEY"
            setOnClickListener { showApiKeyDialog() }
        }
        top.addView(heading, LinearLayout.LayoutParams(0, dp(52), 1f))
        top.addView(settings)
        root.addView(top)

        val orb = TextView(this).apply {
            text = "◉"
            textSize = 76f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(92, 205, 255))
            setPadding(0, dp(12), 0, dp(4))
        }
        root.addView(orb, LinearLayout.LayoutParams(-1, dp(118)))
        val tagline = TextView(this).apply {
            text = "आप बोलिए — Joy हिंदी में जवाब देगा"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(220, 230, 245))
        }
        root.addView(tagline, LinearLayout.LayoutParams(-1, dp(42)))

        status = TextView(this).apply {
            text = "तैयार"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(110, 220, 170))
            setPadding(0, dp(4), 0, dp(8))
        }
        root.addView(status)

        val scroll = ScrollView(this)
        transcript = TextView(this).apply {
            text = "नमस्ते! मुझसे हिंदी में बात कीजिए।\n"
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setLineSpacing(dp(4).toFloat(), 1f)
        }
        scroll.addView(transcript)
        scroll.setBackgroundColor(Color.rgb(19, 28, 48))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        listenButton = Button(this).apply {
            text = "🎙 बोलने के लिए दबाएँ"
            textSize = 18f
            isAllCaps = false
            setOnClickListener { startListening() }
        }
        val listenParams = LinearLayout.LayoutParams(-1, dp(58))
        listenParams.topMargin = dp(14)
        root.addView(listenButton, listenParams)

        val clear = Button(this).apply {
            text = "बातचीत साफ़ करें"
            isAllCaps = false
            setOnClickListener {
                history.clear()
                transcript.text = "बातचीत साफ़ कर दी गई। अब बोलिए।\n"
            }
        }
        root.addView(clear)
        setContentView(root)
    }

    private fun startListening() {
        if (readApiKey().isNullOrBlank()) {
            showApiKeyDialog()
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.text = "Speech Services उपलब्ध नहीं हैं।"
            return
        }
        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { sr ->
                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { status.text = "सुन रहा हूँ…"; listening = true }
                    override fun onBeginningOfSpeech() { status.text = "बोलिए…" }
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() { status.text = "समझ रहा हूँ…"; listening = false }
                    override fun onError(error: Int) {
                        listening = false
                        listenButton.isEnabled = true
                        listenButton.text = "🎙 फिर बोलें"
                        status.text = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH -> "आवाज़ समझ नहीं आई। फिर से बोलिए।"
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech service का इंटरनेट जाँचें।"
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "माइक्रोफोन अनुमति दें।"
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech service व्यस्त है। दोबारा कोशिश करें।"
                            else -> "आवाज़ नहीं मिली। फिर से कोशिश करें।"
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        listening = false
                        val words = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        listenButton.isEnabled = true
                        listenButton.text = "🎙 फिर बोलें"
                        if (words.isNullOrBlank()) {
                            status.text = "कुछ सुनाई नहीं दिया। फिर बोलिए।"
                        } else {
                            append("आप", words)
                            askGroq(words)
                        }
                    }
                    override fun onPartialResults(partialResults: Bundle?) = Unit
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, true)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "हिंदी में बोलिए")
            }
            listenButton.isEnabled = false
            listenButton.text = "सुन रहा हूँ…"
            recognizer?.startListening(intent)
        } catch (e: Exception) {
            listenButton.isEnabled = true
            status.text = "माइक्रोफोन शुरू नहीं हुआ: ${e.localizedMessage ?: "त्रुटि"}"
        }
    }

    private fun askGroq(question: String) {
        val key = readApiKey()
        if (key.isNullOrBlank()) {
            showApiKeyDialog()
            return
        }
        status.text = "Joy सोच रहा है…"
        listenButton.isEnabled = false
        worker.execute {
            try {
                val messages = JSONArray()
                messages.put(JSONObject().put("role", "system").put(
                    "content",
                    "तुम Joy हो, एक मददगार हिंदी वॉइस असिस्टेंट। हमेशा सरल, स्वाभाविक हिंदी में छोटे और साफ जवाब दो। उपयोगकर्ता अंग्रेज़ी मांगे तभी अंग्रेज़ी में बोलो। आवाज़ में पढ़ने योग्य जवाब दो; markdown, तालिका और लंबे लिंक मत दो। कोई काम वास्तव में न कर सको तो साफ बताओ, झूठा दावा मत करो।"
                ))
                synchronized(history) {
                    history.takeLast(12).forEach { (role, content) ->
                        messages.put(JSONObject().put("role", role).put("content", content))
                    }
                }
                messages.put(JSONObject().put("role", "user").put("content", question))
                val body = JSONObject()
                    .put("model", "openai/gpt-oss-20b")
                    .put("messages", messages)
                    .put("temperature", 0.6)
                    .put("max_completion_tokens", 600)
                val connection = (URL("https://api.groq.com/openai/v1/chat/completions").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 20000
                    readTimeout = 45000
                    doOutput = true
                    setRequestProperty("Authorization", "Bearer $key")
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val responseText = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                connection.disconnect()
                if (code !in 200..299) {
                    val message = when (code) {
                        401, 403 -> "Groq API key गलत है। API KEY दबाकर सही key डालें।"
                        429 -> "Groq की free limit अभी पूरी है। थोड़ी देर बाद फिर कोशिश करें।"
                        else -> "Groq सर्वर की समस्या (HTTP $code)। बाद में कोशिश करें।"
                    }
                    throw IllegalStateException(message)
                }
                val answer = JSONObject(responseText).getJSONArray("choices")
                    .getJSONObject(0).getJSONObject("message").optString("content").trim()
                if (answer.isBlank()) throw IllegalStateException("खाली जवाब मिला। फिर कोशिश करें।")
                synchronized(history) {
                    history.add("user" to question)
                    history.add("assistant" to answer)
                    while (history.size > 20) history.removeAt(0)
                }
                runOnUiThread {
                    append("Joy", answer)
                    status.text = "जवाब तैयार"
                    listenButton.isEnabled = true
                    listenButton.text = "🎙 फिर बोलें"
                    speak(answer)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = e.message ?: "इंटरनेट या Groq API में समस्या।"
                    listenButton.isEnabled = true
                    listenButton.text = "🎙 फिर बोलें"
                }
            }
        }
    }

    private fun append(who: String, text: String) {
        transcript.append("\n$who: $text\n")
    }

    private fun speak(text: String) {
        val engine = tts
        if (engine == null || !ttsReady) {
            status.text = "जवाब दिख गया। हिंदी आवाज़ के लिए फोन में Hindi voice install करें।"
            return
        }
        val result = engine.setLanguage(Locale("hi", "IN"))
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            status.text = "Hindi TTS voice फोन में उपलब्ध नहीं है। Google Speech Services में Hindi voice डाउनलोड करें।"
            return
        }
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "joy-hindi-answer")
    }

    override fun onInit(result: Int) {
        ttsReady = result == TextToSpeech.SUCCESS
        if (ttsReady) {
            val language = tts?.setLanguage(Locale("hi", "IN"))
            if (language == TextToSpeech.LANG_MISSING_DATA || language == TextToSpeech.LANG_NOT_SUPPORTED) {
                status.text = "फोन में Hindi voice pack डाउनलोड करें।"
            }
        }
    }

    private fun showApiKeyDialog() {
        val field = EditText(this).apply {
            hint = "gsk_…"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), 0)
            addView(field, LinearLayout.LayoutParams(-1, dp(54)))
            addView(TextView(this@VoiceAssistantActivity).apply {
                text = "Groq key केवल इस फोन में Android Keystore से सुरक्षित रखी जाएगी। Key पाने के लिए console.groq.com खोलें।"
                setTextColor(Color.DKGRAY)
                textSize = 13f
            })
        }
        AlertDialog.Builder(this)
            .setTitle("Groq API Key")
            .setView(wrap)
            .setPositiveButton("सहेजें") { _, _ ->
                val value = field.text.toString().trim()
                if (value.startsWith("gsk_") && value.length > 20) {
                    saveApiKey(value)
                    Toast.makeText(this, "API key सुरक्षित रखी गई। अब बोलिए।", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, "सही Groq API key डालें।", Toast.LENGTH_LONG).show()
                    showApiKeyDialog()
                }
            }
            .setNegativeButton("बाद में", null)
            .setNeutralButton("Key हटाएँ") { _, _ -> getSharedPreferences("voice_secure", MODE_PRIVATE).edit().clear().apply() }
            .show()
    }

    private fun saveApiKey(value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val packed = cipher.iv + encrypted
        getSharedPreferences("voice_secure", MODE_PRIVATE).edit()
            .putString("groq_key", Base64.encodeToString(packed, Base64.NO_WRAP)).apply()
    }

    private fun readApiKey(): String? {
        return try {
        val encoded = getSharedPreferences("voice_secure", MODE_PRIVATE).getString("groq_key", null)
            ?: return null
        val packed = Base64.decode(encoded, Base64.NO_WRAP)
        if (packed.size <= 12) return null
        val iv = packed.copyOfRange(0, 12)
        val data = packed.copyOfRange(12, packed.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(data), Charsets.UTF_8)
        } catch (_: Exception) { null }
    }

    private fun secretKey(): SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "joyride_groq_key_v1"
        val existing = store.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_MIC) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startListening()
            else status.text = "हिंदी voice chat के लिए माइक्रोफोन अनुमति जरूरी है।"
        }
    }

    override fun onDestroy() {
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) { }
        tts?.stop()
        tts?.shutdown()
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object { private const val REQUEST_MIC = 701 }
}
