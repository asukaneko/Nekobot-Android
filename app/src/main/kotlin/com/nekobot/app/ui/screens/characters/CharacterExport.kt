package com.nekobot.app.ui.screens.characters

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.local.card.CharacterExportFormat
import com.nekobot.app.data.local.card.TavernCardMapper
import com.nekobot.app.data.local.card.TavernPngCodec
import com.nekobot.app.data.model.CharacterPreset
import com.nekobot.app.ui.components.NekoDialog
import com.nekobot.app.ui.components.resolveAvatarUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.InputStream

/** 构建角色卡导出文件内容（Nekobot JSON / 酒馆 PNG / 酒馆 V2、V3 JSON）。 */
suspend fun buildCharacterExportBytes(
    context: Context,
    preset: CharacterPreset,
    format: CharacterExportFormat
): ByteArray = withContext(Dispatchers.IO) {
    when (format) {
        CharacterExportFormat.NEKOBOT_JSON ->
            TavernCardMapper.toNekobotJson(preset, pretty = true).toByteArray(Charsets.UTF_8)
        CharacterExportFormat.TAVERN_V2_JSON ->
            TavernCardMapper.toV2Json(preset, pretty = true).toByteArray(Charsets.UTF_8)
        CharacterExportFormat.TAVERN_V3_JSON ->
            TavernCardMapper.toV3Json(preset, pretty = true).toByteArray(Charsets.UTF_8)
        CharacterExportFormat.TAVERN_PNG -> {
            val v2 = TavernCardMapper.toV2Json(preset, pretty = false)
            val v3 = TavernCardMapper.toV3Json(preset, pretty = false)
            val basePng = loadCharacterBasePng(context, preset) ?: renderPlaceholderCardPng(preset.displayName)
            TavernPngCodec.embedCharacter(basePng, v2, v3)
        }
    }
}

suspend fun writeCharacterExportToUri(
    context: Context,
    uri: Uri,
    bytes: ByteArray
): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val resolver = context.contentResolver
        val stream = resolver.openOutputStream(uri, "wt") ?: resolver.openOutputStream(uri)
            ?: return@withContext false
        stream.use { output ->
            output.write(bytes)
            output.flush()
        }
        true
    }.getOrElse {
        runCatching { context.contentResolver.delete(uri, null, null) }
        false
    }
}

/** 导出格式选择对话框：先选 Nekobot 还是酒馆，酒馆下再选 PNG / V2 / V3。 */
@Composable
fun CharacterExportDialog(
    exporting: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (CharacterExportFormat) -> Unit
) {
    var tavernFormat by remember { mutableStateOf(true) }
    var selectedFormat by remember { mutableStateOf(CharacterExportFormat.TAVERN_PNG) }

    NekoDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.character_export_title),
        confirmText = stringResource(R.string.common_export),
        confirmEnabled = !exporting,
        onConfirm = {
            onConfirm(
                if (tavernFormat) selectedFormat else CharacterExportFormat.NEKOBOT_JSON
            )
        },
        cancelText = stringResource(R.string.common_cancel),
        onCancel = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ExportRadioRow(
                    label = stringResource(R.string.character_export_source_tavern),
                    selected = tavernFormat,
                    onSelect = { tavernFormat = true },
                    modifier = Modifier.weight(1f)
                )
                ExportRadioRow(
                    label = stringResource(R.string.character_export_source_nekobot),
                    selected = !tavernFormat,
                    onSelect = { tavernFormat = false },
                    modifier = Modifier.weight(1f)
                )
            }
            if (tavernFormat) {
                ExportRadioRow(
                    label = stringResource(R.string.character_export_tavern_png),
                    selected = selectedFormat == CharacterExportFormat.TAVERN_PNG,
                    onSelect = { selectedFormat = CharacterExportFormat.TAVERN_PNG }
                )
                ExportRadioRow(
                    label = stringResource(R.string.character_export_tavern_v2),
                    selected = selectedFormat == CharacterExportFormat.TAVERN_V2_JSON,
                    onSelect = { selectedFormat = CharacterExportFormat.TAVERN_V2_JSON }
                )
                ExportRadioRow(
                    label = stringResource(R.string.character_export_tavern_v3),
                    selected = selectedFormat == CharacterExportFormat.TAVERN_V3_JSON,
                    onSelect = { selectedFormat = CharacterExportFormat.TAVERN_V3_JSON }
                )
            } else {
                ExportRadioRow(
                    label = stringResource(R.string.character_export_nekobot_json),
                    selected = true,
                    onSelect = {}
                )
            }
        }
    }
}

@Composable
private fun ExportRadioRow(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.clickable(onClick = onSelect).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
    }
}

private const val MAX_IMAGE_BYTES = 24 * 1024 * 1024
private const val MAX_IMAGE_DIMENSION = 2048

private fun loadCharacterBasePng(context: Context, preset: CharacterPreset): ByteArray? {
    val sources = listOfNotNull(
        preset.portrait?.trim()?.takeIf { it.isNotEmpty() },
        preset.avatar?.trim()?.takeIf { it.isNotEmpty() }
    ).distinct()
    for (raw in sources) {
        val bytes = runCatching { readImageBytes(context, raw) }.getOrNull() ?: continue
        if (bytes.isEmpty()) continue
        val png = convertToPngBytes(bytes) ?: continue
        return png
    }
    return null
}

private fun readImageBytes(context: Context, rawPath: String): ByteArray? {
    val trimmed = rawPath.trim()
    if (trimmed.isBlank()) return null
    val lower = trimmed.lowercase()
    return when {
        lower.startsWith("http://") || lower.startsWith("https://") -> {
            val url = trimmed
            ServiceContainer.network.client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body ?: return@use null
                if (body.contentLength() > MAX_IMAGE_BYTES) return@use null
                body.byteStream().use { readLimited(it) }
            }
        }
        lower.startsWith("file:") -> {
            val path = Uri.parse(trimmed).path ?: return null
            val file = java.io.File(path)
            if (!file.exists() || !file.isFile || file.length() > MAX_IMAGE_BYTES) return null
            file.inputStream().use { readLimited(it) }
        }
        lower.startsWith("content://") -> {
            context.contentResolver.openInputStream(Uri.parse(trimmed))?.use { readLimited(it) }
        }
        java.io.File(trimmed).let { it.exists() && it.isFile } -> {
            val file = java.io.File(trimmed)
            if (file.length() > MAX_IMAGE_BYTES) null else file.inputStream().use { readLimited(it) }
        }
        else -> {
            val resolved = resolveAvatarUrl(trimmed) ?: return null
            if (!resolved.startsWith("http://") && !resolved.startsWith("https://")) return null
            ServiceContainer.network.client.newCall(Request.Builder().url(resolved).build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body ?: return@use null
                if (body.contentLength() > MAX_IMAGE_BYTES) return@use null
                body.byteStream().use { readLimited(it) }
            }
        }
    }
}

private fun readLimited(input: InputStream): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    var total = 0
    while (true) {
        val n = input.read(buffer)
        if (n <= 0) break
        total += n
        if (total > MAX_IMAGE_BYTES) return null
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}

private fun convertToPngBytes(bytes: ByteArray): ByteArray? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (w <= 0 || h <= 0) return null
    if (TavernPngCodec.isPng(bytes) && w <= MAX_IMAGE_DIMENSION && h <= MAX_IMAGE_DIMENSION) {
        return bytes
    }
    var sample = 1
    while (maxOf(w, h) / sample > MAX_IMAGE_DIMENSION) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
    return try {
        val scaled = if (maxOf(decoded.width, decoded.height) > MAX_IMAGE_DIMENSION) {
            val scale = MAX_IMAGE_DIMENSION.toFloat() / maxOf(decoded.width, decoded.height)
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * scale).toInt().coerceAtLeast(1),
                (decoded.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else decoded
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
        if (scaled !== decoded) scaled.recycle()
        out.toByteArray()
    } finally {
        decoded.recycle()
    }
}

private fun renderPlaceholderCardPng(name: String): ByteArray {
    val width = 640
    val height = 960
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(Color.rgb(58, 63, 88))
    val initial = name.trim().firstOrNull()?.toString() ?: "C"
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(236, 238, 246)
        textSize = 220f
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    val fm = paint.fontMetrics
    val baseline = height / 2f - (fm.ascent + fm.descent) / 2f
    canvas.drawText(initial, width / 2f, baseline, paint)
    val out = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
    bitmap.recycle()
    return out.toByteArray()
}
