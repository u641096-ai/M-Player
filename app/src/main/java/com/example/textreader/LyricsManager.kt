package com.example.textreader

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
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

        // BOM 체크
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

        // UTF-8 우선 디코딩 시도 후 실패 시 MS949(EUC-KR 확장)로 폴백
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
