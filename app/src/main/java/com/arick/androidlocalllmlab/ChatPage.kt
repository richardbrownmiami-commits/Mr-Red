package com.arick.androidlocalllmlab
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ChatLine(val text: String, val user: Boolean)

@Composable
fun ChatPage(runtime: LocalLlmRuntime, agent: ToolCallingAgent) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lines = remember { mutableStateListOf(ChatLine("Import a GGUF model to begin chatting. Model inference runs locally on this device.", false)) }
    val listState = rememberLazyListState()
    var model by remember { mutableStateOf(runtime.loadedModelName) }
    var draft by remember { mutableStateOf("") }
    var status by remember { mutableStateOf(if (runtime.isLoaded) "Model ready" else "No model loaded") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true; error = null; status = "Importing model…"
            try {
                val file = withContext(Dispatchers.IO) { ModelFileImporter.import(context, uri) }
                check(runtime.load(file.absolutePath)) { "Native model load failed. Check Android logcat for MrRedNative diagnostics; use a small ARMv7-compatible GGUF quantization." }
                model = file.name; status = "Model ready"
                lines.add(ChatLine("Model loaded. I'm ready.", false))
            } catch (t: Throwable) { status = "Model load failed"; error = "${t.javaClass.simpleName}: ${t.message ?: "No additional error details"}" }
            finally { busy = false }
        }
    }
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) listState.animateScrollToItem(lines.lastIndex) }
    Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("MR-RED LOCAL AI", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Text(model ?: "No model selected", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(status, style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !busy && !runtime.isLoaded) { Text("Import GGUF") }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(lines) { line ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (line.user) Arrangement.End else Arrangement.Start) {
                    Surface(Modifier.fillMaxWidth(0.88f), shape = RoundedCornerShape(18.dp), color = if (line.user) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant) {
                        Text(line.text, Modifier.padding(horizontal = 14.dp, vertical = 11.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (busy && runtime.isLoaded) item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Mr-Red is thinking…", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        OutlinedTextField(value = draft, onValueChange = { draft = it }, modifier = Modifier.fillMaxWidth(), enabled = runtime.isLoaded && !busy, placeholder = { Text("Message Mr-Red…") }, maxLines = 4)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = {
                if (!busy) scope.launch {
                    busy = true
                    try { agent.clearConversation(); lines.clear(); lines.add(ChatLine("New conversation started.", false)); error = null }
                    catch (t: Throwable) { error = t.message }
                    finally { busy = false }
                }
            }, enabled = runtime.isLoaded && !busy) { Text("New chat") }
            Spacer(Modifier.weight(1f))
            Button(onClick = {
                val prompt = draft.trim()
                if (prompt.isNotEmpty() && runtime.isLoaded && !busy) {
                    draft = ""; lines.add(ChatLine(prompt, true)); busy = true; error = null
                    scope.launch {
                        try { lines.add(ChatLine(agent.respond(prompt), false)) }
                        catch (t: Throwable) { val message = t.message ?: t.javaClass.simpleName; error = message; lines.add(ChatLine("Request failed: " + message, false)) }
                        finally { busy = false }
                    }
                }
            }, enabled = runtime.isLoaded && draft.isNotBlank() && !busy) { Text("Send") }
        }
        Text("Android actions use Mr-Red's existing tool registry.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
