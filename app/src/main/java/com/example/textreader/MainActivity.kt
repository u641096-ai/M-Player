package com.example.textreader

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.Layout
import android.text.StaticLayout
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.Charset

class MainActivity : AppCompatActivity() {

    private lateinit var topBar: LinearLayout
    private lateinit var homeView: FrameLayout
    private lateinit var viewerView: LinearLayout
    private lateinit var settingsView: LinearLayout

    private lateinit var btnHome: TextView
    private lateinit var btnFile: TextView
    private lateinit var btnSearch: TextView
    private lateinit var btnClose: TextView
    private lateinit var btnSettings: TextView

    private lateinit var lvFiles: ListView
    private lateinit var tvEmptyHome: TextView
    private lateinit var tvContent: TextView
    private lateinit var tvPageInfo: TextView

    private lateinit var tvBtnSizeLabel: TextView
    private lateinit var tvBodySizeLabel: TextView
    private lateinit var btnSaveSettings: TextView
    private lateinit var btnUiSizeDown: TextView
    private lateinit var btnUiSizeUp: TextView
    private lateinit var btnBodySizeDown: TextView
    private lateinit var btnBodySizeUp: TextView

    data class BookItem(val uri: String, val name: String)

    private val bookList = mutableListOf<BookItem>()
    private lateinit var fileAdapter: ArrayAdapter<BookItem>

    private var currentScreen = "HOME"
    private var previousScreenBeforeSettings = "HOME"

    private var fullText = ""
    private var pages: List<Pair<Int, Int>> = emptyList()
    private var currentPage = 0
    private var currentCharOffset = 0
    private var currentUriString = ""

    private var bodyFontSize = 20f
    private var uiFontSize = 15f
    private var tempBodyFontSize = 20f
    private var tempUiFontSize = 15f

    private val prefs by lazy { getSharedPreferences("TextReaderPrefs", Context.MODE_PRIVATE) }

    private val openDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            try {
                contentResolver.takePersistableUriPermission(
                    it, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) { }

            val name = getFileName(it)
            val uriStr = it.toString()
            if (bookList.none { item -> item.uri == uriStr }) {
                bookList.add(0, BookItem(uriStr, name))
                saveBookList()
                refreshFileListUI()
            }
            switchScreen("HOME")
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        hideSystemUI()

        bindViews()
        applyButtonBorders()
        loadSavedPreferences()
        applyUiSizes(uiFontSize, bodyFontSize)
        setupFileList()
        setupListeners()

        val savedScreen = prefs.getString("last_screen", "HOME") ?: "HOME"
        val savedUri = prefs.getString("last_uri", "") ?: ""

        if (savedScreen == "VIEWER" && savedUri.isNotEmpty()) {
            openBook(savedUri)
        } else {
            switchScreen("HOME")
        }
    }

    private fun createBoxDrawable(): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.WHITE)
            setStroke(dpToPx(1.5f), Color.BLACK)
            cornerRadius = dpToPx(8f).toFloat()
        }
    }

    private fun applyButtonBorders() {
        val boxButtons = listOf(
            btnHome, btnFile, btnSearch, btnClose, btnSettings,
            btnSaveSettings, btnUiSizeDown, btnUiSizeUp, btnBodySizeDown, btnBodySizeUp
        )
        for (btn in boxButtons) {
            btn.background = createBoxDrawable()
        }
    }

    private fun bindViews() {
        topBar = findViewById(R.id.topBar)
        homeView = findViewById(R.id.homeView)
        viewerView = findViewById(R.id.viewerView)
        settingsView = findViewById(R.id.settingsView)

        btnHome = findViewById(R.id.btnHome)
        btnFile = findViewById(R.id.btnFile)
        btnSearch = findViewById(R.id.btnSearch)
        btnClose = findViewById(R.id.btnClose)
        btnSettings = findViewById(R.id.btnSettings)

        lvFiles = findViewById(R.id.lvFiles)
        tvEmptyHome = findViewById(R.id.tvEmptyHome)
        tvContent = findViewById(R.id.tvContent)
        tvPageInfo = findViewById(R.id.tvPageInfo)

        tvBtnSizeLabel = findViewById(R.id.tvBtnSizeLabel)
        tvBodySizeLabel = findViewById(R.id.tvBodySizeLabel)
        btnSaveSettings = findViewById(R.id.btnSaveSettings)
        btnUiSizeDown = findViewById(R.id.btnUiSizeDown)
        btnUiSizeUp = findViewById(R.id.btnUiSizeUp)
        btnBodySizeDown = findViewById(R.id.btnBodySizeDown)
        btnBodySizeUp = findViewById(R.id.btnBodySizeUp)
    }

    private fun setupFileList() {
        fileAdapter = object : ArrayAdapter<BookItem>(this, 0, bookList) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = (convertView as? TextView) ?: TextView(context).apply {
                    setTextColor(Color.BLACK)
                    setBackgroundColor(Color.WHITE)
                }
                val item = getItem(position)!!
                val savedOffset = prefs.getInt("offset_${item.uri}", 0)
                val statusText = if (savedOffset > 0) " (읽는 중)" else ""
                tv.text = "${item.name}$statusText"
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, uiFontSize)
                val padV = dpToPx(uiFontSize * 0.65f)
                val padH = dpToPx(8f)
                tv.setPadding(padH, padV, padH, padV)
                return tv
            }
        }
        lvFiles.adapter = fileAdapter
        refreshFileListUI()

        lvFiles.setOnItemClickListener { _, _, position, _ ->
            openBook(bookList[position].uri)
        }
    }
    @SuppressLint("ClickableViewAccessibility")
    private fun setupListeners() {
        btnHome.setOnClickListener {
            saveCurrentState()
            switchScreen("HOME")
        }

        btnFile.setOnClickListener {
            openDocumentLauncher.launch(arrayOf("text/plain", "text/*"))
        }

        btnSearch.setOnClickListener {
            if (currentScreen != "VIEWER" || fullText.isEmpty()) {
                Toast.makeText(this, "먼저 파일을 열어주세요.", Toast.LENGTH_SHORT).show()
            } else {
                showSearchDialog()
            }
        }

        btnClose.setOnClickListener {
            saveCurrentState()
            finishAffinity()
        }

        btnSettings.setOnClickListener {
            if (currentScreen != "SETTINGS") {
                previousScreenBeforeSettings = currentScreen
            }
            tempUiFontSize = uiFontSize
            tempBodyFontSize = bodyFontSize
            updateSettingsLabels()
            switchScreen("SETTINGS")
        }

        btnUiSizeDown.setOnClickListener {
            tempUiFontSize = (tempUiFontSize - 1f).coerceIn(11f, 26f)
            updateSettingsLabels()
        }

        btnUiSizeUp.setOnClickListener {
            tempUiFontSize = (tempUiFontSize + 1f).coerceIn(11f, 26f)
            updateSettingsLabels()
        }

        btnBodySizeDown.setOnClickListener {
            tempBodyFontSize = (tempBodyFontSize - 2f).coerceIn(12f, 48f)
            updateSettingsLabels()
        }

        btnBodySizeUp.setOnClickListener {
            tempBodyFontSize = (tempBodyFontSize + 2f).coerceIn(12f, 48f)
            updateSettingsLabels()
        }

        btnSaveSettings.setOnClickListener {
            uiFontSize = tempUiFontSize
            bodyFontSize = tempBodyFontSize
            prefs.edit()
                .putFloat("ui_font_size", uiFontSize)
                .putFloat("body_font_size", bodyFontSize)
                .apply()

            applyUiSizes(uiFontSize, bodyFontSize)
            fileAdapter.notifyDataSetChanged()

            if (previousScreenBeforeSettings == "VIEWER" && fullText.isNotEmpty()) {
                switchScreen("VIEWER")
                tvContent.post {
                    paginateText()
                    jumpToOffset(currentCharOffset)
                }
            } else {
                switchScreen("HOME")
            }
        }

        tvContent.setOnTouchListener { v, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                val width = v.width
                when {
                    event.x < width * 0.3f -> prevPage()
                    event.x > width * 0.7f -> nextPage()
                    else -> {
                        topBar.visibility =
                            if (topBar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                        tvContent.post {
                            paginateText()
                            jumpToOffset(currentCharOffset)
                        }
                    }
                }
            }
            true
        }
    }

    private fun switchScreen(screen: String) {
        currentScreen = screen
        homeView.visibility = if (screen == "HOME") View.VISIBLE else View.GONE
        viewerView.visibility = if (screen == "VIEWER") View.VISIBLE else View.GONE
        settingsView.visibility = if (screen == "SETTINGS") View.VISIBLE else View.GONE

        if (screen == "HOME" || screen == "SETTINGS") {
            topBar.visibility = View.VISIBLE
        }
        if (screen == "HOME") {
            refreshFileListUI()
        }
        saveCurrentState()
    }

    private fun applyUiSizes(uSize: Float, bSize: Float) {
        val topButtons = listOf(btnHome, btnFile, btnSearch, btnClose, btnSettings)
        val vPad = dpToPx(uSize * 0.55f)
        for (btn in topButtons) {
            btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, uSize)
            btn.setPadding(0, vPad, 0, vPad)
        }
        tvContent.setTextSize(TypedValue.COMPLEX_UNIT_SP, bSize)
    }

    private fun updateSettingsLabels() {
        tvBtnSizeLabel.text = "버튼 글씨 & 테두리 크기: ${tempUiFontSize.toInt()}"
        tvBodySizeLabel.text = "본문 글씨 크기: ${tempBodyFontSize.toInt()}"
    }

    private fun openBook(uriStr: String) {
        try {
            val uri = Uri.parse(uriStr)
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: run {
                Toast.makeText(this, "파일에 접근할 수 없습니다.", Toast.LENGTH_SHORT).show()
                switchScreen("HOME")
                return
            }
            var text = String(bytes, Charsets.UTF_8)
            if (text.contains('\uFFFD')) {
                text = String(bytes, Charset.forName("EUC-KR"))
            }
            fullText = text
            currentUriString = uriStr
            currentCharOffset = prefs.getInt("offset_$currentUriString", 0)

            switchScreen("VIEWER")
            tvContent.post {
                paginateText()
                jumpToOffset(currentCharOffset)
            }
        } catch (e: Exception) {
            Toast.makeText(this, "파일 열기 오류", Toast.LENGTH_SHORT).show()
            switchScreen("HOME")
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
        tvPageInfo.text = "${currentPage + 1} / ${pages.size}"

        saveCurrentState()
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

    private fun showSearchDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(20f), dpToPx(20f), dpToPx(20f), dpToPx(20f))
            background = createBoxDrawable()
        }

        val title = TextView(this).apply {
            text = "단어 검색"
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, uiFontSize + 2f)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dpToPx(12f))
        }

        val input = EditText(this).apply {
            hint = "검색어 입력"
            setHintTextColor(Color.DKGRAY)
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, uiFontSize)
            background = createBoxDrawable()
            setPadding(dpToPx(12f), dpToPx(10f), dpToPx(12f), dpToPx(10f))
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dpToPx(14f), 0, 0)
        }

        val btnCancel = TextView(this).apply {
            text = "취소"
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, uiFontSize)
            gravity = Gravity.CENTER
            background = createBoxDrawable()
            setPadding(0, dpToPx(8f), 0, dpToPx(8f))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dpToPx(6f)
            }
        }

        val btnFind = TextView(this).apply {
            text = "이동"
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, uiFontSize)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = createBoxDrawable()
            setPadding(0, dpToPx(8f), 0, dpToPx(8f))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dpToPx(6f)
            }
        }

        btnRow.addView(btnCancel)
        btnRow.addView(btnFind)
        container.addView(title)
        container.addView(input)
        container.addView(btnRow)

        val dialog = AlertDialog.Builder(this)
            .setView(container)
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        btnCancel.setOnClickListener { dialog.dismiss() }
        btnFind.setOnClickListener {
            val query = input.text.toString()
            if (query.isNotEmpty()) {
                var foundIndex = fullText.indexOf(query, currentCharOffset + 1, ignoreCase = true)
                if (foundIndex == -1) {
                    foundIndex = fullText.indexOf(query, 0, ignoreCase = true)
                }
                if (foundIndex != -1) {
                    jumpToOffset(foundIndex)
                    dialog.dismiss()
                } else {
                    Toast.makeText(this, "검색 결과가 없습니다.", Toast.LENGTH_SHORT).show()
                }
            }
        }

        dialog.show()
    }

    private fun saveCurrentState() {
        val editor = prefs.edit()
        val screenToSave = if (currentScreen == "SETTINGS") "HOME" else currentScreen
        editor.putString("last_screen", screenToSave)

        if (currentUriString.isNotEmpty()) {
            editor.putString("last_uri", currentUriString)
            editor.putInt("offset_$currentUriString", currentCharOffset)
        }
        editor.apply()
    }

    private fun saveBookList() {
        val arr = JSONArray()
        for (item in bookList) {
            val obj = JSONObject()
            obj.put("uri", item.uri)
            obj.put("name", item.name)
            arr.put(obj)
        }
        prefs.edit().putString("book_list", arr.toString()).apply()
    }

    private fun loadSavedPreferences() {
        uiFontSize = prefs.getFloat("ui_font_size", 15f)
        bodyFontSize = prefs.getFloat("body_font_size", 20f)

        bookList.clear()
        val jsonStr = prefs.getString("book_list", "") ?: ""
        try {
            val arr = JSONArray(jsonStr)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                bookList.add(BookItem(obj.getString("uri"), obj.getString("name")))
            }
        } catch (_: Exception) { }
    }

    private fun refreshFileListUI() {
        fileAdapter.notifyDataSetChanged()
        tvEmptyHome.visibility = if (bookList.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun getFileName(uri: Uri): String {
        var result = "문서.txt"
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) result = cursor.getString(idx)
            }
        }
        return result
    }

    private fun dpToPx(dp: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics
        ).toInt()
    }

    override fun onPause() {
        super.onPause()
        saveCurrentState()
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
        if (currentScreen == "VIEWER") {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> { prevPage(); return true }
                KeyEvent.KEYCODE_VOLUME_DOWN -> { nextPage(); return true }
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}
