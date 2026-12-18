package com.tilak.aibuildchat

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

private const val MODEL_FILE = "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm"
private const val MODEL_URL = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm?download=true"
private const val MODEL_EXPECTED_BYTES = 343932928L // 328 MiB, as listed on the model card

private enum class AppPage { AI_CHAT, BUILD_STUDIO }
private data class ChatLine(val id: Long, val text: String, val fromUser: Boolean)
private data class UiState(
    val modelPresent: Boolean = false,
    val modelReady: Boolean = false,
    val downloading: Boolean = false,
    val progress: Int = 0,
    val status: String = "लोकल मॉडल अभी इंस्टॉल नहीं है",
    val error: String? = null,
    val busy: Boolean = false,
    val aiMessages: List<ChatLine> = listOf(ChatLine(1, "नमस्ते! मॉडल डाउनलोड करके मैं बिना API key के फोन पर जवाब दे सकता हूँ।", false)),
    val buildMessages: List<ChatLine> = listOf(ChatLine(2, "Build Studio में ऐप का डिजाइन या कोड का काम लिखें। मैं लोकल मॉडल से कोड का ड्राफ्ट बनाऊँगा।", false))
)

private class LocalAiController(private val context: Context) {
    private val executor = Executors.newSingleThreadExecutor()
    private val dispatcher = executor.asCoroutineDispatcher()
    private val engineScope = CoroutineScope(SupervisorJob() + dispatcher)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    private var engine: Engine? = null
    private var aiConversation: Conversation? = null
    private var buildConversation: Conversation? = null
    private var nextId = 10L

    fun inspectModel() {
        val file = File(context.filesDir, MODEL_FILE)
        _state.update { it.copy(modelPresent = file.exists() && file.length() in (MODEL_EXPECTED_BYTES - 1048576)..(MODEL_EXPECTED_BYTES + 1048576)) }
        if (_state.value.modelPresent) loadModel(file)
    }

    fun downloadModel() {
        if (_state.value.downloading || _state.value.modelReady) return
        ioScope.launch {
            val target = File(context.filesDir, MODEL_FILE)
            val part = File(context.filesDir, "$MODEL_FILE.part")
            _state.update { it.copy(downloading = true, progress = 0, error = null, status = "लोकल मॉडल डाउनलोड हो रहा है…") }
            try {
                val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 30000
                    readTimeout = 120000
                    instanceFollowRedirects = true
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "TilakLocalAI/1.0 (Android)")
                    setRequestProperty("Accept", "application/octet-stream")
                    setRequestProperty("Accept-Encoding", "identity")
                }
                connection.connect()
                val responseCode = connection.responseCode
                if (responseCode !in 200..299) {
                    val serverMessage = runCatching { connection.errorStream?.bufferedReader()?.use { it.readText().take(300) } }.getOrNull()
                    connection.disconnect()
                    error("मॉडल सर्वर HTTP $responseCode: ${serverMessage ?: "डाउनलोड लिंक उपलब्ध नहीं"}")
                }
                val total = connection.contentLengthLong.takeIf { it > 0 } ?: MODEL_EXPECTED_BYTES
                val contentType = connection.contentType.orEmpty()
                if (contentType.contains("text/html", ignoreCase = true)) {
                    connection.disconnect()
                    error("मॉडल की जगह वेबसाइट का पेज मिला। इंटरनेट बदलकर फिर कोशिश करें।")
                }
                var done = 0L
                connection.inputStream.use { input ->
                    part.outputStream().buffered().use { output ->
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (count == 0) continue
                            output.write(buffer, 0, count)
                            done += count
                            _state.update { it.copy(progress = ((done * 100) / total).toInt().coerceIn(0, 100)) }
                        }
                        output.flush()
                    }
                }
                connection.disconnect()
                if (done == 0L) error("Hugging Face से खाली फाइल मिली (0 bytes)। इंटरनेट कनेक्शन बदलकर फिर कोशिश करें।")
                val size = part.length()
                if (size !in (MODEL_EXPECTED_BYTES - 1048576)..(MODEL_EXPECTED_BYTES + 1048576)) {
                    part.delete()
                    error("मॉडल फाइल का आकार सही नहीं है: ${size} bytes. दोबारा डाउनलोड करें।")
                }
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) error("डाउनलोड की गई मॉडल फाइल सेव नहीं हो सकी")
                _state.update { it.copy(modelPresent = true, downloading = false, progress = 100, status = "मॉडल डाउनलोड पूरा। अब लोकल इंजन शुरू हो रहा है।") }
                loadModel(target)
            } catch (e: Exception) {
                part.delete()
                _state.update { it.copy(downloading = false, error = e.message ?: "मॉडल डाउनलोड नहीं हो सका", status = "डाउनलोड असफल") }
            }
        }
    }

    private fun loadModel(file: File) {
        engineScope.launch {
            try {
                _state.update { it.copy(status = "फोन पर लोकल AI शुरू हो रहा है…", error = null) }
                val newEngine = Engine(
                    EngineConfig(
                        modelPath = file.absolutePath,
                        backend = Backend.CPU(),
                        cacheDir = context.cacheDir.absolutePath
                    )
                )
                newEngine.initialize()
                engine = newEngine
                aiConversation = newEngine.createConversation(
                    ConversationConfig(systemInstruction = Contents.of("You are a helpful Hindi and English assistant. Answer clearly and honestly."))
                )
                buildConversation = newEngine.createConversation(
                    ConversationConfig(systemInstruction = Contents.of("You are an Android coding assistant. Help design Android apps and write complete Kotlin Jetpack Compose code. State limitations honestly. Return code in clear file sections when asked."))
                )
                _state.update { it.copy(modelPresent = true, modelReady = true, status = "लोकल AI तैयार है • फोन पर चल रहा है", error = null) }
            } catch (e: Exception) {
                _state.update { it.copy(modelReady = false, status = "मॉडल शुरू नहीं हुआ", error = e.message ?: "लोकल मॉडल लोड नहीं हुआ") }
            }
        }
    }

    fun send(prompt: String, buildMode: Boolean) {
        val clean = prompt.trim()
        if (clean.isEmpty() || _state.value.busy || !_state.value.modelReady) return
        engineScope.launch {
            val userLine = ChatLine(nextId++, clean, true)
            val replyLine = ChatLine(nextId++, "", false)
            _state.update { s ->
                if (buildMode) s.copy(buildMessages = s.buildMessages + userLine + replyLine, busy = true, error = null)
                else s.copy(aiMessages = s.aiMessages + userLine + replyLine, busy = true, error = null)
            }
            try {
                val conversation = if (buildMode) buildConversation else aiConversation
                val answer = checkNotNull(conversation).sendMessage(clean).toString()
                _state.update { s ->
                    if (buildMode) s.copy(buildMessages = s.buildMessages.map { if (it.id == replyLine.id) it.copy(text = answer) else it })
                    else s.copy(aiMessages = s.aiMessages.map { if (it.id == replyLine.id) it.copy(text = answer) else it })
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "लोकल AI जवाब नहीं दे पाया") }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    fun newChat(buildMode: Boolean) {
        engineScope.launch {
            try {
                if (buildMode) {
                    buildConversation?.close()
                    buildConversation = engine?.createConversation(
                        ConversationConfig(systemInstruction = Contents.of("You are an Android coding assistant. Help design Android apps and write complete Kotlin Jetpack Compose code. State limitations honestly."))
                    )
                    _state.update { it.copy(buildMessages = listOf(ChatLine(nextId++, "नई Build Studio चैट शुरू हुई।", false))) }
                } else {
                    aiConversation?.close()
                    aiConversation = engine?.createConversation(
                        ConversationConfig(systemInstruction = Contents.of("You are a helpful Hindi and English assistant. Answer clearly and honestly."))
                    )
                    _state.update { it.copy(aiMessages = listOf(ChatLine(nextId++, "नई AI चैट शुरू हुई।", false))) }
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun close() {
        engineScope.launch {
            try { aiConversation?.close() } catch (_: Exception) {}
            try { buildConversation?.close() } catch (_: Exception) {}
            try { engine?.close() } catch (_: Exception) {}
            aiConversation = null
            buildConversation = null
            engine = null
            dispatcher.close()
            executor.shutdown()
        }
        ioScope.cancel()
    }
}

class MainActivity : ComponentActivity() {
    private var controller: LocalAiController? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = LocalAiController(applicationContext)
        controller?.inspectModel()
        setContent { BuildChatApp(controller!!) }
    }
    override fun onDestroy() {
        controller?.close()
        controller = null
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BuildChatApp(controller: LocalAiController) {
    val state by controller.state.collectAsState()
    var page by remember { mutableStateOf(AppPage.AI_CHAT) }
    var input by remember { mutableStateOf("") }
    val bg = Color(0xFF080D18)
    val panel = Color(0xFF14243B)
    val cyan = Color(0xFF29B6F6)
    val messages = if (page == AppPage.AI_CHAT) state.aiMessages else state.buildMessages
    MaterialTheme(colorScheme = darkColorScheme(primary = cyan, background = bg, surface = panel, onBackground = Color.White, onSurface = Color.White)) {
        Scaffold(
            containerColor = bg,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(if (page == AppPage.AI_CHAT) "LOCAL AI CHAT" else "BUILD STUDIO", fontWeight = FontWeight.Black, fontSize = 19.sp)
                            Text("Tilak • On-device AI • No API key", color = Color(0xFF91A9C5), fontSize = 11.sp)
                        }
                    },
                    navigationIcon = { Icon(Icons.Default.SmartToy, null, tint = cyan, modifier = Modifier.padding(start = 14.dp).size(28.dp)) },
                    actions = {
                        IconButton(onClick = { controller.newChat(page == AppPage.BUILD_STUDIO) }) { Icon(Icons.Default.Add, "नई चैट", tint = Color.White) }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0D1626), titleContentColor = Color.White)
                )
            },
            bottomBar = {
                NavigationBar(containerColor = Color(0xFF0D1626)) {
                    NavigationBarItem(selected = page == AppPage.AI_CHAT, onClick = { page = AppPage.AI_CHAT }, icon = { Icon(Icons.Default.SmartToy, null) }, label = { Text("AI Chat") })
                    NavigationBarItem(selected = page == AppPage.BUILD_STUDIO, onClick = { page = AppPage.BUILD_STUDIO }, icon = { Icon(Icons.Default.Build, null) }, label = { Text("Build Studio") })
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.SmartToy, null, tint = cyan)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Qwen3 0.6B • लोकल मॉडल", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(state.status, color = Color(0xFFB9C9DA), fontSize = 11.sp)
                            }
                            if (state.modelReady) Text("READY", color = Color(0xFF73E0A1), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                        if (state.downloading) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(progress = state.progress / 100f, modifier = Modifier.fillMaxWidth())
                            Text("${state.progress}% • लगभग 328 MiB", color = Color(0xFFB9C9DA), fontSize = 11.sp)
                        } else if (!state.modelReady) {
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { controller.downloadModel() }, enabled = !state.downloading, modifier = Modifier.fillMaxWidth()) {
                                Text(if (state.modelPresent) "मॉडल फिर से शुरू करें" else "लोकल AI मॉडल डाउनलोड करें (328 MiB)")
                            }
                        }
                        state.error?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp)) }
                    }
                }
                Text(if (page == AppPage.AI_CHAT) "सामान्य सवालों की अलग चैट" else "ऐप डिजाइन और Kotlin कोड की अलग चैट", color = Color(0xFF9CB1C9), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), contentPadding = PaddingValues(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(messages, key = { it.id }) { msg ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = if (msg.fromUser) Arrangement.End else Arrangement.Start) {
                            Surface(color = if (msg.fromUser) Color(0xFF164D70) else panel, shape = RoundedCornerShape(18.dp), modifier = Modifier.widthIn(max = 330.dp)) {
                                Text(msg.text.ifEmpty { "लिख रहा है…" }, Modifier.padding(14.dp), color = Color.White, fontSize = 14.sp, lineHeight = 20.sp)
                            }
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().background(Color(0xFF0D1626)).padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).background(Color(0xFF17243A), RoundedCornerShape(24.dp)).padding(horizontal = 16.dp, vertical = 14.dp)) {
                            if (input.isEmpty()) Text(if (page == AppPage.AI_CHAT) "अपना सवाल लिखें…" else "ऐप का डिजाइन या कोड लिखें…", color = Color(0xFF8295AE))
                            BasicTextField(value = input, onValueChange = { input = it }, modifier = Modifier.fillMaxWidth(), textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 15.sp), enabled = !state.busy)
                        }
                        Spacer(Modifier.width(8.dp))
                        IconButton(
                            onClick = {
                                controller.send(input, page == AppPage.BUILD_STUDIO)
                                input = ""
                            },
                            enabled = state.modelReady && !state.busy && input.isNotBlank(),
                            modifier = Modifier.size(50.dp).background(if (state.modelReady && !state.busy) cyan else Color(0xFF46566B), CircleShape)
                        ) { Icon(Icons.Default.ArrowUpward, "भेजें", tint = Color(0xFF06111D)) }
                    }
                    Text(if (state.modelReady) "AI आपके फोन पर चलता है • कोई API key नहीं" else "पहले लोकल मॉडल डाउनलोड और इंस्टॉल करें", color = Color(0xFF8295AE), fontSize = 10.sp, modifier = Modifier.padding(start = 8.dp, top = 7.dp))
                }
            }
        }
    }
}
