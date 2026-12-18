package com.example.textreader

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Paint
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.LineHeightSpan
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

class LyricsManager(private val context: Context) {

    data class LyricsItem(val uri: String, val name: String)

    val lyricsList = mutableListOf<LyricsItem>()
    private val mainHandler = Handler(Looper.getMainLooper())

    companion object {
        private const val PREF_LYRICS_JSON = "lyrics_json"
    }

    fun load(prefs: SharedPreferences) {
        lyricsList.clear()
        val raw = prefs.getString(PREF_LYRICS_JSON, "") ?: ""
        if (raw.isEmpty()) return
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val uri = obj.getString("uri")
                val name = obj.getString("name")
                lyricsList.add(LyricsItem(uri, name))
            }
        } catch (ex: Exception) { }
    }

    fun save(prefs: SharedPreferences) {
        val arr = JSONArray()
        for (item in lyricsList) {
            val obj = JSONObject()
            obj.put("uri", item.uri)
            obj.put("name", item.name)
            arr.put(obj)
        }
        prefs.edit().putString(PREF_LYRICS_JSON, arr.toString()).apply()
    }

    fun addFromUri(uri: Uri, prefs: SharedPreferences): Boolean {
        val uriStr = uri.toString()
        if (lyricsList.any { it.uri == uriStr }) {
            return false
        }
        val name = resolveFileName(uri)
        lyricsList.add(LyricsItem(uriStr, name))
        save(prefs)
        return true
    }

    fun deleteByUris(targets: Set<String>, prefs: SharedPreferences) {
        for (u in targets) {
            try {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(u), Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (ex: Exception) { }
        }
        lyricsList.removeAll { it.uri in targets }
        save(prefs)
    }

    fun readTextAsync(uriString: String, onComplete: (Result<String>) -> Unit) {
        Thread {
            val result = try {
                val uri = Uri.parse(uriString)
                val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                    val buffer = ByteArrayOutputStream()
                    val chunk = ByteArray(8192)
                    while (true) {
                        val read = input.read(chunk)
                        if (read <= 0) break
                        buffer.write(chunk, 0, read)
                    }
                    buffer.toByteArray()
                } ?: throw IllegalStateException("파일 스트림을 열 수 없습니다.")

                Result.success(decodeTextBytes(bytes))
            } catch (ex: Exception) {
                Result.failure(ex)
            }
            mainHandler.post { onComplete(result) }
        }.start()
    }

    /**
     * 가사 텍스트 내 빈 줄로 구분된 문단 사이에 설정된 문단간격(paragraphGapPx)을 적용한다.
     */
    fun formatLyricsText(rawText: String, paragraphGapPx: Int): CharSequence {
        if (rawText.isEmpty()) return ""
        val normalized = rawText.replace("\r\n", "\n").replace("\r", "\n")
        val lines = normalized.split("\n")

        data class ParsedLine(val text: String, val hasParagraphBreakAfter: Boolean)
        val parsed = mutableListOf<ParsedLine>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.trim().isEmpty()) {
                i++
                continue
            }
            var j = i + 1
            var sawBlank = false
            while (j < lines.size && lines[j].trim().isEmpty()) {
                sawBlank = true
                j++
            }
            val hasNextContent = j < lines.size
            parsed.add(ParsedLine(line, sawBlank && hasNextContent))
            i = j
        }

        if (parsed.isEmpty()) return ""

        val ssb = SpannableStringBuilder()
        for (idx in parsed.indices) {
            val item = parsed[idx]
            val start = ssb.length
            ssb.append(item.text)
            if (idx < parsed.lastIndex) {
                ssb.append('\n')
            }
            val end = ssb.length
            if (item.hasParagraphBreakAfter && paragraphGapPx > 0) {
                ssb.setSpan(
                    ParagraphGapSpan(paragraphGapPx, end),
                    start,
                    end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
        return ssb
    }

    private class ParagraphGapSpan(
        private val gapPx: Int,
        private val paragraphEnd: Int
    ) : LineHeightSpan {
        override fun chooseHeight(
            text: CharSequence,
            start: Int,
            end: Int,
            spanstartv: Int,
            lineHeight: Int,
            fm: Paint.FontMetricsInt
        ) {
            val isLastVisualLine = end >= paragraphEnd ||
                (end == paragraphEnd - 1 && end < text.length && text[end] == '\n')
            if (isLastVisualLine) {
                fm.descent += gapPx
                fm.bottom += gapPx
            }
        }
    }

    private fun resolveFileName(uri: Uri): String {
        try {
            context.contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val displayName = cursor.getString(idx)
                        if (!displayName.isNullOrBlank()) return displayName
                    }
                }
            }
        } catch (ex: Exception) { }

        return DocumentFile.fromSingleUri(context, uri)?.name ?: "텍스트 파일"
    }

    private fun decodeTextBytes(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""

        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }

        return try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (ex: Exception) {
            try {
                String(bytes, Charset.forName("MS949"))
            } catch (ex2: Exception) {
                String(bytes, Charsets.UTF_8)
            }
        }
    }
}
