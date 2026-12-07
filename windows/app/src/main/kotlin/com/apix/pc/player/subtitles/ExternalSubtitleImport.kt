package com.apix.pc.player.subtitles

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apix.pc.data.SubtitleTrack
import com.apix.pc.ui.theme.Gold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * "إضافة ترجمة خارجية +" (same flow as Android ExternalSubtitleImport.kt): a direct subtitle
 * link, or a subtitle file chosen with the Windows file dialog. Both are saved as a local
 * UTF-8 copy that the player reads like any other subtitle track.
 */
object ExternalSubtitleImport {
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true).followSslRedirects(true).build()

    private fun looksLikeSubtitle(text: String): Boolean {
        val t = text.trimStart()
        return t.startsWith("WEBVTT", true) || t.contains("[Script Info]", true) ||
            Regex("""\d{1,2}:\d{2}:\d{2}[,.]\d{1,3}\s*-->""").containsMatchIn(t.take(4000))
    }

    private fun language(text: String): String {
        val sample = text.take(6000)
        val arabic = sample.count { it in '\u0600'..'\u06FF' }
        val latin = sample.count { it in 'a'..'z' || it in 'A'..'Z' }
        return if (arabic > 20 && arabic * 3 > latin) "ar" else "en"
    }

    private fun save(name: String, bytes: ByteArray): SubtitleTrack? {
        val text = SubtitleCues.decode(bytes).removePrefix("\uFEFF")
        if (!looksLikeSubtitle(text)) return null
        val lower = name.lowercase().substringBefore('?')
        val ext = when {
            text.trimStart().startsWith("WEBVTT", true) || lower.endsWith(".vtt") -> "vtt"
            text.contains("[Script Info]", true) || lower.endsWith(".ass") || lower.endsWith(".ssa") -> "ass"
            else -> "srt"
        }
        val dir = File(System.getProperty("java.io.tmpdir"), "apix_external_subtitles").apply { mkdirs() }
        val file = File(dir, "sub_${System.currentTimeMillis()}.$ext")
        file.writeText(text, Charsets.UTF_8)
        val display = name.substringAfterLast('/').substringAfterLast('\\').substringBefore('?').take(40).ifBlank { "ملف ترجمة" }
        return SubtitleTrack(url = file.toURI().toString(), language = language(text), label = "ترجمة مضافة • $display", source = "user")
    }

    suspend fun fromUrl(url: String): SubtitleTrack? = withContext(Dispatchers.IO) {
        val clean = url.trim()
        if (!clean.startsWith("http", true)) return@withContext null
        val bytes = runCatching {
            client.newCall(Request.Builder().url(clean).header("User-Agent", "Mozilla/5.0").build()).execute().use { r ->
                if (r.isSuccessful) r.body?.bytes() else null
            }
        }.getOrNull()
        bytes?.takeIf { it.size in 1..(15 * 1024 * 1024) }?.let { save(clean, it) }
            ?: SubtitleTrack(url = clean, language = "ar", label = "ترجمة مضافة • رابط مباشر", source = "user")
    }

    class PickResult(val track: SubtitleTrack?, val cancelled: Boolean)

    /** Windows "Open" dialog (no storage permission exists on Windows). */
    suspend fun pickFileResult(): PickResult {
        val chosen = withContext(Dispatchers.Main) {
            val dialog = java.awt.FileDialog(null as java.awt.Frame?, "استيراد ملف ترجمة", java.awt.FileDialog.LOAD)
            dialog.setFilenameFilter { _, n -> n.lowercase().let { it.endsWith(".srt") || it.endsWith(".vtt") || it.endsWith(".ass") || it.endsWith(".ssa") || it.endsWith(".txt") || it.endsWith(".sub") } }
            dialog.file = "*.srt;*.vtt;*.ass;*.ssa;*.txt"
            dialog.isVisible = true
            val dir = dialog.directory; val name = dialog.file
            if (dir == null || name == null) null else File(dir, name)
        } ?: return PickResult(null, cancelled = true)
        return withContext(Dispatchers.IO) {
            PickResult(runCatching { chosen.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { save(chosen.name, it) }, cancelled = false)
        }
    }
}

@Composable
fun AddExternalSubtitleSection(onAdded: (SubtitleTrack) -> Unit) {
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var linkMode by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun finish(track: SubtitleTrack?, cancelled: Boolean = false) {
        busy = false
        if (track == null) {
            if (!cancelled) error = "تعذر قراءة ملف الترجمة، تأكد أنه SRT أو VTT أو ASS"
            return
        }
        expanded = false; linkMode = false; link = ""; error = null
        onAdded(track)
    }
    fun submitLink() {
        if (link.isBlank() || busy) return
        busy = true; error = null
        scope.launch { finish(ExternalSubtitleImport.fromUrl(link)) }
    }

    Column(Modifier.fillMaxWidth()) {
        ExternalRow("إضافة ترجمة خارجية +", gold = true) { expanded = !expanded; linkMode = false }
        if (expanded) {
            Column(Modifier.fillMaxWidth().padding(start = 14.dp)) {
                ExternalRow("إضافة رابط مباشر") { linkMode = !linkMode }
                if (linkMode) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.06f))
                                .border(1.dp, Color(0xFF333333), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            if (link.isEmpty()) Text("https://…/subtitle.srt", color = Color.Gray, fontSize = 13.sp)
                            BasicTextField(
                                value = link,
                                onValueChange = { link = it },
                                singleLine = true,
                                textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                                cursorBrush = SolidColor(Gold),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { submitLink() }),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier.clip(RoundedCornerShape(8.dp)).background(if (link.isBlank() || busy) Gold.copy(alpha = 0.4f) else Gold)
                                .clickable { submitLink() }.padding(horizontal = 16.dp, vertical = 10.dp),
                        ) { Text("تشغيل", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                    }
                }
                ExternalRow("استيراد ملف ترجمة") {
                    if (!busy) {
                        busy = true; error = null
                        scope.launch {
                            val result = ExternalSubtitleImport.pickFileResult()
                            finish(result.track, cancelled = result.cancelled)
                        }
                    }
                }
                if (busy) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = Gold, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("جاري إضافة الترجمة…", color = Color(0xFFAAAAAA), fontSize = 13.sp)
                    }
                }
                error?.let { Text(it, color = Color(0xFFE57373), fontSize = 12.sp, modifier = Modifier.padding(10.dp)) }
            }
        }
    }
}

@Composable
private fun ExternalRow(text: String, gold: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        Modifier.fillMaxWidth().padding(2.dp).clip(RoundedCornerShape(8.dp))
            .border(if (focused) 2.dp else 0.dp, if (focused) Gold else Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
            .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = if (gold || focused) Gold else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}
