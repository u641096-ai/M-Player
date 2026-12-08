package com.example.textreader

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.text.Layout
import android.text.StaticLayout
import android.util.TypedValue
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.nio.charset.Charset

class MainActivity : AppCompatActivity() {

    private lateinit var tvContent: TextView
    private lateinit var menuLayout: LinearLayout
    private lateinit var tvPageInfo: TextView

    private var fullText: String = ""
    private var pages: List<Pair<Int, Int>> = emptyList()
    private var currentPage: Int = 0
    private var currentCharOffset: Int = 0
    private var currentUriString: String = ""
    private var fontSizeSp: Float = 20f

    private val prefs by lazy { getSharedPreferences("TextReaderPrefs", Context.MODE_PRIVATE) }

    private val openDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            try {
                contentResolver.takePersistableUriPermission(
                    it, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) { }
            loadTxtFile(it)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        hideSystemUI()

        tvContent = findViewById(R.id.tvContent)
        menuLayout = findViewById(R.id.menuLayout)
        tvPageInfo = findViewById(R.id.tvPageInfo)

        fontSizeSp = prefs.getFloat("font_size", 20f)
        tvContent.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp)

        tvContent.setOnTouchListener { v, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                if (menuLayout.visibility == View.VISIBLE) {
                    menuLayout.visibility = View.GONE
                    return@setOnTouchListener true
                }
                val width = v.width
                when {
                    event.x < width * 0.3f -> prevPage()
                    event.x > width * 0.7f -> nextPage()
                    else -> toggleMenu()
                }
            }
            true
        }

        findViewById<Button>(R.id.btnOpen).setOnClickListener {
            openDocumentLauncher.launch(arrayOf("text/plain", "text/*"))
        }

        findViewById<Button>(R.id.btnSizeUp).setOnClickListener {
            changeFontSize(2f)
        }

        findViewById<Button>(R.id.btnSizeDown).setOnClickListener {
            changeFontSize(-2f)
        }

        findViewById<Button>(R.id.btnSearch).setOnClickListener {
            showSearchDialog()
        }

        val lastUri = prefs.getString("last_uri", null)
        if (lastUri != null) {
            try {
                loadTxtFile(Uri.parse(lastUri))
            } catch (_: Exception) { }
        }
    }

    private fun hideSystemUI() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).let { controller ->
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUI()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> { prevPage(); true }
            KeyEvent.KEYCODE_VOLUME_DOWN -> { nextPage(); true }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    private fun loadTxtFile(uri: Uri) {
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return
            var text = String(bytes, Charsets.UTF_8)
            if (text.contains('\uFFFD')) {
                text = String(bytes, Charset.forName("EUC-KR"))
            }
            fullText = text
            currentUriString = uri.toString()
            prefs.edit().putString("last_uri", currentUriString).apply()

            currentCharOffset = prefs.getInt("offset_$currentUriString", 0)
            menuLayout.visibility = View.GONE

            tvContent.post {
                paginateText()
                jumpToOffset(currentCharOffset)
            }
        } catch (e: Exception) {
            Toast.makeText(this, "파일을 열 수 없습니다.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun paginateText() {
        if (fullText.isEmpty()) return
        val availableWidth = tvContent.width - tvContent.paddingLeft - tvContent.paddingRight
        val availableHeight = tvContent.height - tvContent.paddingTop - tvContent.paddingBottom
        if (availableWidth <= 0 || availableHeight <= 0) return

        val staticLayout = StaticLayout.Builder.obtain(
            fullText, 0, fullText.length, tvContent.paint, availableWidth
        )
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(tvContent.lineSpacingExtra, tvContent.lineSpacingMultiplier)
            .setIncludePad(tvContent.includeFontPadding)
            .build()

        val pageList = mutableListOf<Pair<Int, Int>>()
        var startLine = 0
        val totalLines = staticLayout.lineCount

        while (startLine < totalLines) {
            val startTop = staticLayout.getLineTop(startLine)
            var endLine = startLine
            while (endLine < totalLines &&
                staticLayout.getLineBottom(endLine) - startTop <= availableHeight
            ) {
                endLine++
            }
            if (endLine == startLine) endLine++
            val startOffset = staticLayout.getLineStart(startLine)
            val endOffset = staticLayout.getLineEnd(endLine - 1)
            pageList.add(Pair(startOffset, endOffset))
            startLine = endLine
        }

        pages = pageList
    }

    private fun showPage(pageIndex: Int) {
        if (pages.isEmpty()) return
        currentPage = pageIndex.coerceIn(0, pages.size - 1)
        val (start, end) = pages[currentPage]
        currentCharOffset = start
        tvContent.text = fullText.substring(start, end)
        tvPageInfo.text = "${currentPage + 1} / ${pages.size} 페이지 (${fontSizeSp.toInt()}sp)"

        if (currentUriString.isNotEmpty()) {
            prefs.edit().putInt("offset_$currentUriString", currentCharOffset).apply()
        }
    }

    private fun jumpToOffset(offset: Int) {
        if (pages.isEmpty()) return
        val targetPage = pages.indexOfFirst { offset in it.first until it.second }
            .let { if (it == -1) 0 else it }
        showPage(targetPage)
    }

    private fun nextPage() {
        if (currentPage < pages.size - 1) showPage(currentPage + 1)
    }

    private fun prevPage() {
        if (currentPage > 0) showPage(currentPage - 1)
    }

    private fun toggleMenu() {
        menuLayout.visibility = if (menuLayout.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }

    private fun changeFontSize(delta: Float) {
        fontSizeSp = (fontSizeSp + delta).coerceIn(12f, 48f)
        tvContent.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp)
        prefs.edit().putFloat("font_size", fontSizeSp).apply()

        tvContent.post {
            paginateText()
            jumpToOffset(currentCharOffset)
        }
    }

    private fun showSearchDialog() {
        if (fullText.isEmpty()) return
        val input = EditText(this).apply { hint = "검색할 단어 입력" }
        AlertDialog.Builder(this)
            .setTitle("본문 검색")
            .setView(input)
            .setPositiveButton("이동") { _, _ ->
                val query = input.text.toString()
                if (query.isNotEmpty()) {
                    var foundIndex = fullText.indexOf(query, currentCharOffset + 1, ignoreCase = true)
                    if (foundIndex == -1) {
                        foundIndex = fullText.indexOf(query, 0, ignoreCase = true)
                    }
                    if (foundIndex != -1) {
                        jumpToOffset(foundIndex)
                        menuLayout.visibility = View.GONE
                    } else {
                        Toast.makeText(this, "검색 결과가 없습니다.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("취소", null)
            .show()
    }
}
