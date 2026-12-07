package com.apix.app.player.subtitles

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MimeTypes
import com.apix.app.data.SubtitleTrack
import com.apix.app.ui.theme.Gold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * "إضافة ترجمة خارجية +" in the player's subtitle list: a direct subtitle link or a subtitle
 * file imported from the device. Both end up as a local UTF-8 SRT/VTT/ASS file (Arabic files
 * saved as Windows-1256 are converted), so the player shows them like any other track.
 */
object ExternalSubtitleImport {
    private val client by lazy {
        com.apix.app.security.SecureNetwork.builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true).followSslRedirects(true)
            .build()
    }

    private fun decode(bytes: ByteArray): String {
        // UTF-8 (with or without BOM) first; Arabic subtitles are often Windows-1256.
        val utf8 = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val text = runCatching { utf8.decode(ByteBuffer.wrap(bytes)).toString() }.getOrNull()
            ?: runCatching { String(bytes, Charset.forName("windows-1256")) }.getOrNull()
            ?: String(bytes, Charsets.ISO_8859_1)
        return text.removePrefix("\uFEFF")
    }

    private fun format(name: String, text: String): Pair<String, String> {
        val lowerName = name.lowercase(Locale.ROOT).substringBefore('?')
        val head = text.trimStart().take(200)
        return when {
            head.startsWith("WEBVTT", true) || lowerName.endsWith(".vtt") -> "vtt" to MimeTypes.TEXT_VTT
            head.contains("[Script Info]", true) || lowerName.endsWith(".ass") || lowerName.endsWith(".ssa") -> "ass" to MimeTypes.TEXT_SSA
            else -> "srt" to MimeTypes.APPLICATION_SUBRIP
        }
    }

    private fun looksLikeSubtitle(text: String): Boolean {
        val t = text.trimStart()
        return t.startsWith("WEBVTT", true) || t.contains("[Script Info]", true) ||
            Regex("""\d{1,2}:\d{2}:\d{2}[,.]\d{1,3}\s*-->""").containsMatchIn(t.take(4000))
    }

    private fun language(text: String): String {
        val sample = text.take(6000)
        val arabic = sample.count { it in '\u0600'..'\u06FF' }
        val latin = sample.count { it in 'a'..'z' || it in 'A'..'Z' }
        return when {
            arabic > 20 && arabic * 3 > latin -> "ar"
            latin > 50 -> "en"
            else -> "und"
        }
    }

    private fun save(context: Context, name: String, bytes: ByteArray): SubtitleTrack? {
        val text = decode(bytes)
        if (!looksLikeSubtitle(text)) return null
        val (ext, mime) = format(name, text)
        val dir = File(context.cacheDir, "external_subtitles").apply { mkdirs() }
        val file = File(dir, "sub_${System.currentTimeMillis()}.$ext")
        file.writeText(text, Charsets.UTF_8)
        val display = name.substringAfterLast('/').substringBefore('?').take(40).ifBlank { "ملف ترجمة" }
        return SubtitleTrack(
            url = Uri.fromFile(file).toString(),
            language = language(text),
            label = "ترجمة مضافة • $display",
            mimeType = mime,
            source = "user",
        )
    }

    /** Direct link: downloaded once so any format/encoding works; falls back to streaming it. */
    suspend fun fromUrl(context: Context, url: String): SubtitleTrack? = withContext(Dispatchers.IO) {
        val clean = url.trim()
        if (!clean.startsWith("http", true)) return@withContext null
        val bytes = runCatching {
            client.newCall(Request.Builder().url(clean).header("User-Agent", "Mozilla/5.0").build()).execute().use { r ->
                if (r.isSuccessful) r.body?.bytes() else null
            }
        }.getOrNull()
        bytes?.takeIf { it.size in 1..(15 * 1024 * 1024) }?.let { save(context, clean, it) }
            ?: SubtitleTrack(
                url = clean,
                language = "und",
                label = "ترجمة مضافة • رابط مباشر",
                mimeType = if (clean.substringBefore('?').endsWith(".srt", true)) MimeTypes.APPLICATION_SUBRIP else "",
                source = "user",
            )
    }

    suspend fun fromFile(context: Context, uri: Uri): SubtitleTrack? = withContext(Dispatchers.IO) {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty()
        val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            ?: return@withContext null
        save(context, name, bytes)
    }
}

/**
 * The "إضافة ترجمة خارجية +" row and its two options. [onAdded] receives the ready track,
 * which the player selects immediately.
 */
@Composable
fun AddExternalSubtitleSection(onAdded: (SubtitleTrack) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var linkMode by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun finish(track: SubtitleTrack?) {
        busy = false
        if (track == null) {
            Toast.makeText(context, "تعذر قراءة ملف الترجمة، تأكد أنه SRT أو VTT أو ASS", Toast.LENGTH_LONG).show()
        } else {
            expanded = false; linkMode = false; link = ""
            onAdded(track)
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch { finish(ExternalSubtitleImport.fromFile(context, uri)) }
        }
    }
    fun openPicker() {
        try {
            picker.launch(arrayOf("application/x-subrip", "text/vtt", "text/x-ssa", "text/plain", "application/octet-stream", "*/*"))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "لا يوجد مدير ملفات على هذا الجهاز لاستيراد الترجمة", Toast.LENGTH_LONG).show()
        }
    }
    // Storage access: Android 12 and older ask for read access first; Android 13+ uses the
    // system file picker, which grants access to the chosen file only.
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { openPicker() }
    fun importFile() {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2 &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            storagePermission.launch(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        } else openPicker()
    }

    Column(Modifier.fillMaxWidth()) {
        ExternalRow(
            text = "إضافة ترجمة خارجية +",
            gold = true,
            onClick = { expanded = !expanded; linkMode = false },
        )
        if (expanded) {
            Column(Modifier.fillMaxWidth().padding(start = 14.dp)) {
                ExternalRow(text = "إضافة رابط مباشر", onClick = { linkMode = !linkMode })
                if (linkMode) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = link,
                            onValueChange = { link = it },
                            singleLine = true,
                            placeholder = { Text("https://…/subtitle.srt", color = Color.Gray, fontSize = 13.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = {
                                if (link.isNotBlank() && !busy) { busy = true; scope.launch { finish(ExternalSubtitleImport.fromUrl(context, link)) } }
                            }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                                focusedBorderColor = Gold, unfocusedBorderColor = Color(0xFF333333), cursorColor = Gold,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { if (link.isNotBlank() && !busy) { busy = true; scope.launch { finish(ExternalSubtitleImport.fromUrl(context, link)) } } },
                            enabled = !busy && link.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black),
                        ) { Text("تشغيل", fontWeight = FontWeight.Bold) }
                    }
                }
                ExternalRow(text = "استيراد ملف ترجمة", onClick = { if (!busy) importFile() })
                if (busy) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = Gold, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("جاري إضافة الترجمة…", color = Color(0xFFAAAAAA), fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExternalRow(text: String, gold: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(2.dp)
            .clip(RoundedCornerShape(8.dp))
            .border(if (focused) 2.dp else 0.dp, if (focused) Gold else Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            color = if (gold || focused) Gold else Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}
