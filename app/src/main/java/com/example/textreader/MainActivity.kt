package com.example.textreader

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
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
    private lateinit var searchBar: LinearLayout
    private lateinit var homeView: FrameLayout
    private lateinit var viewerView: LinearLayout
    private lateinit var settingsView: ScrollView

    private lateinit var btnHome: TextView
    private lateinit var btnFile: TextView
    private lateinit var btnSearch: TextView
    private lateinit var btnClose: TextView
    private lateinit var btnSettings: TextView

    private lateinit var etSearchQuery: EditText
    private lateinit var tvSearchCount: TextView
    private lateinit var btnGoMatch: TextView
    private lateinit var btnCloseSearch: TextView

    private lateinit var lvFiles: ListView
    private lateinit var tvEmptyHome: TextView
    private lateinit var scrollView: ScrollView
    private lateinit var tvContent: TextView
    private lateinit var tvPageInfo: TextView

    private lateinit var btnSaveSettings: TextView
    private lateinit var tvBoxHeightLabel: TextView
    private lateinit var btnBoxHeightDown: TextView
    private lateinit var btnBoxHeightUp: TextView
    private lateinit var tvBtnTextSizeLabel: TextView
    private lateinit var btnTextSizeDown: TextView
    private lateinit var btnTextSizeUp: TextView
    private lateinit var tvListTextSizeLabel: TextView
    private lateinit var btnListSizeDown: TextView
    private lateinit var btnListSizeUp: TextView
    private lateinit var tvBodyTextSizeLabel: TextView
    private lateinit var btnBodySizeDown: TextView
    private lateinit var btnBodySizeUp: TextView
    private lateinit var tvPageTextSizeLabel: TextView
    private lateinit var btnPageSizeDown: TextView
    private lateinit var btnPageSizeUp: TextView

    data class BookItem(val uri: String, val name: String)

    private val bookList = mutableListOf<BookItem>()
    private lateinit var fileAdapter: ArrayAdapter<BookItem>

    private var currentScreen = "HOME"
    private var previousScreenBeforeSettings = "HOME"

    private var fullText = ""
    private var currentUriString = ""
    private var currentCharOffset = 0

    // 검색 결과 위치 목록
    private val matchOffsets = mutableListOf<Int>()
    private var currentMatchIdx = -1

    // 5가지 설정 값
    private var boxHeightDp = 40f
    private var btnTextSizeSp = 15f
    private var listTextSizeSp = 17f
    private var bodyTextSizeSp = 20f
    private var pageTextSizeSp = 14f

    private var tempBoxHeight = 40f
    private var tempBtnTextSize = 15f
    private var tempListTextSize = 17f
    private var tempBodyTextSize = 20f
    private var tempPageTextSize = 14f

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        hideSystemUI()

        bindViews()
        applyButtonBorders()
        loadSavedPreferences()
        applyAllSizes()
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
        val boxViews = listOf(
            btnHome, btnFile, btnSearch, btnClose, btnSettings,
            etSearchQuery, btnGoMatch, btnCloseSearch,
            btnSaveSettings,
            btnBoxHeightDown, btnBoxHeightUp,
            btnTextSizeDown, btnTextSizeUp,
            btnListSizeDown, btnListSizeUp,
            btnBodySizeDown, btnBodySizeUp,
            btnPageSizeDown, btnPageSizeUp
        )
        for (v in boxViews) {
            v.background = createBoxDrawable()
        }
    }

    private fun bindViews() {
        topBar = findViewById(R.id.topBar)
        searchBar = findViewById(R.id.searchBar)
        homeView = findViewById(R.id.homeView)
        viewerView = findViewById(R.id.viewerView)
        settingsView = findViewById(R.id.settingsView)

        btnHome = findViewById(R.id.btnHome)
        btnFile = findViewById(R.id.btnFile)
        btnSearch = findViewById(R.id.btnSearch)
        btnClose = findViewById(R.id.btnClose)
        btnSettings = findViewById(R.id.btnSettings)

        etSearchQuery = findViewById(R.id.etSearchQuery)
        tvSearchCount = findViewById(R.id.tvSearchCount)
        btnGoMatch = findViewById(R.id.btnGoMatch)
        btnCloseSearch = findViewById(R.id.btnCloseSearch)

        lvFiles = findViewById(R.id.lvFiles)
        tvEmptyHome = findViewById(R.id.tvEmptyHome)
        scrollView = findViewById(R.id.scrollView)
        tvContent = findViewById(R.id.tvContent)
        tvPageInfo = findViewById(R.id.tvPageInfo)

        btnSaveSettings = findViewById(R.id.btnSaveSettings)
        tvBoxHeightLabel = findViewById(R.id.tvBoxHeightLabel)
        btnBoxHeightDown = findViewById(R.id.btnBoxHeightDown)
        btnBoxHeightUp = findViewById(R.id.btnBoxHeightUp)
        tvBtnTextSizeLabel = findViewById(R.id.tvBtnTextSizeLabel)
        btnTextSizeDown = findViewById(R.id.btnTextSizeDown)
        btnTextSizeUp = findViewById(R.id.btnTextSizeUp)
        tvListTextSizeLabel = findViewById(R.id.tvListTextSizeLabel)
        btnListSizeDown = findViewById(R.id.btnListSizeDown)
        btnListSizeUp = findViewById(R.id.btnListSizeUp)
        tvBodyTextSizeLabel = findViewById(R.id.tvBodyTextSizeLabel)
        btnBodySizeDown = findViewById(R.id.btnBodySizeDown)
        btnBodySizeUp = findViewById(R.id.btnBodySizeUp)
        tvPageTextSizeLabel = findViewById(R.id.tvPageTextSizeLabel)
        btnPageSizeDown = findViewById(R.id.btnPageSizeDown)
        btnPageSizeUp = findViewById(R.id.btnPageSizeUp)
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
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, listTextSizeSp)
                val padV = dpToPx(listTextSizeSp * 0.6f)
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
            hideSearchBar()
            saveCurrentState()
            switchScreen("HOME")
        }

        btnFile.setOnClickListener {
            hideSearchBar()
            openDocumentLauncher.launch(arrayOf("text/plain", "text/*"))
        }

        btnSearch.setOnClickListener {
            if (currentScreen != "VIEWER" || fullText.isEmpty()) {
                Toast.makeText(this, "먼저 파일을 열어주세요.", Toast.LENGTH_SHORT).show()
            } else {
                searchBar.visibility = View.VISIBLE
                etSearchQuery.requestFocus()
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(etSearchQuery, InputMethodManager.SHOW_IMPLICIT)
            }
        }

        btnClose.setOnClickListener {
            saveCurrentState()
            finishAffinity()
        }

        btnSettings.setOnClickListener {
            hideSearchBar()
            if (currentScreen != "SETTINGS") {
                previousScreenBeforeSettings = currentScreen
            }
            tempBoxHeight = boxHeightDp
            tempBtnTextSize = btnTextSizeSp
            tempListTextSize = listTextSizeSp
            tempBodyTextSize = bodyTextSizeSp
            tempPageTextSize = pageTextSizeSp
            updateSettingsLabels()
            switchScreen("SETTINGS")
        }

        // 검색 입력창에서 엔터(검색) 키 입력 시 개수 계산
        etSearchQuery.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                performSearch()
                true
            } else {
                false
            }
        }

        // '바로가기' 클릭 시 검색 결과 순환 이동
        btnGoMatch.setOnClickListener {
            if (matchOffsets.isEmpty()) {
                performSearch()
            }
            if (matchOffsets.isNotEmpty()) {
                currentMatchIdx = (currentMatchIdx + 1) % matchOffsets.size
                tvSearchCount.text = "${currentMatchIdx + 1}/${matchOffsets.size}"
                scrollToOffset(matchOffsets[currentMatchIdx])
            }
        }

        // '창닫기' 클릭 시 검색창 닫기
        btnCloseSearch.setOnClickListener {
            hideSearchBar()
        }

        // 5가지 설정 조절 버튼 리스너
        btnBoxHeightDown.setOnClickListener {
            tempBoxHeight = (tempBoxHeight - 2f).coerceIn(28f, 70f)
            updateSettingsLabels()
        }
        btnBoxHeightUp.setOnClickListener {
            tempBoxHeight = (tempBoxHeight + 2f).coerceIn(28f, 70f)
            updateSettingsLabels()
        }

        btnTextSizeDown.setOnClickListener {
            tempBtnTextSize = (tempBtnTextSize - 1f).coerceIn(10f, 26f)
            updateSettingsLabels()
        }
        btnTextSizeUp.setOnClickListener {
            tempBtnTextSize = (tempBtnTextSize + 1f).coerceIn(10f, 26f)
            updateSettingsLabels()
        }

        btnListSizeDown.setOnClickListener {
            tempListTextSize = (tempListTextSize - 1f).coerceIn(12f, 32f)
            updateSettingsLabels()
        }
        btnListSizeUp.setOnClickListener {
            tempListTextSize = (tempListTextSize + 1f).coerceIn(12f, 32f)
            updateSettingsLabels()
        }

        btnBodySizeDown.setOnClickListener {
            tempBodyTextSize = (tempBodyTextSize - 2f).coerceIn(12f, 48f)
            updateSettingsLabels()
        }
        btnBodySizeUp.setOnClickListener {
            tempBodyTextSize = (tempBodyTextSize + 2f).coerceIn(12f, 48f)
            updateSettingsLabels()
        }

        btnPageSizeDown.setOnClickListener {
            tempPageTextSize = (tempPageTextSize - 1f).coerceIn(10f, 26f)
            updateSettingsLabels()
        }
        btnPageSizeUp.setOnClickListener {
            tempPageTextSize = (tempPageTextSize + 1f).coerceIn(10f, 26f)
            updateSettingsLabels()
        }

        btnSaveSettings.setOnClickListener {
            boxHeightDp = tempBoxHeight
            btnTextSizeSp = tempBtnTextSize
            listTextSizeSp = tempListTextSize
            bodyTextSizeSp = tempBodyTextSize
            pageTextSizeSp = tempPageTextSize

            prefs.edit()
                .putFloat("box_height_dp", boxHeightDp)
                .putFloat("btn_text_size", btnTextSizeSp)
                .putFloat("list_text_size", listTextSizeSp)
                .putFloat("body_text_size", bodyTextSizeSp)
                .putFloat("page_text_size", pageTextSizeSp)
                .apply()

            applyAllSizes()
            fileAdapter.notifyDataSetChanged()

            if (previousScreenBeforeSettings == "VIEWER" && fullText.isNotEmpty()) {
                switchScreen("VIEWER")
                tvContent.post {
                    scrollToOffset(currentCharOffset)
                    updatePageInfoOnScroll()
                }
            } else {
                switchScreen("HOME")
            }
        }

        // 스크롤할 때마다 현재 줄의 글자 오프셋 및 페이지 번호 실시간 계산
        scrollView.viewTreeObserver.addOnScrollChangedListener {
            if (currentScreen == "VIEWER" && fullText.isNotEmpty()) {
                updatePageInfoOnScroll()
            }
        }
    }

    private fun performSearch() {
        val query = etSearchQuery.text.toString()
        matchOffsets.clear()
        currentMatchIdx = -1

        if (query.isEmpty() || fullText.isEmpty()) {
            tvSearchCount.text = "0/0"
            return
        }

        var idx = fullText.indexOf(query, 0, ignoreCase = true)
        while (idx != -1) {
            matchOffsets.add(idx)
            idx = fullText.indexOf(query, idx + query.length, ignoreCase = true)
        }

        if (matchOffsets.isEmpty()) {
            tvSearchCount.text = "0/0"
            Toast.makeText(this, "검색 결과가 없습니다.", Toast.LENGTH_SHORT).show()
        } else {
            // 현재 읽고 있는 위치 이후의 첫 번째 결과로 인덱스 맞춤
            val nextIdx = matchOffsets.indexOfFirst { it >= currentCharOffset }
            currentMatchIdx = if (nextIdx != -1) nextIdx else 0
            tvSearchCount.text = "${currentMatchIdx + 1}/${matchOffsets.size}"
            hideKeyboard()
        }
    }

    private fun hideSearchBar() {
        searchBar.visibility = View.GONE
        hideKeyboard()
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(etSearchQuery.windowToken, 0)
    }

    private fun switchScreen(screen: String) {
        currentScreen = screen
        homeView.visibility = if (screen == "HOME") View.VISIBLE else View.GONE
        viewerView.visibility = if (screen == "VIEWER") View.VISIBLE else View.GONE
        settingsView.visibility = if (screen == "SETTINGS") View.VISIBLE else View.GONE

        topBar.visibility = View.VISIBLE
        if (screen == "HOME") {
            refreshFileListUI()
        }
        saveCurrentState()
    }

    private fun applyAllSizes() {
        val heightPx = dpToPx(boxHeightDp)
        val heightViews = listOf(
            btnHome, btnFile, btnSearch, btnClose, btnSettings,
            etSearchQuery, btnGoMatch, btnCloseSearch,
            btnSaveSettings,
            btnBoxHeightDown, btnBoxHeightUp,
            btnTextSizeDown, btnTextSizeUp,
            btnListSizeDown, btnListSizeUp,
            btnBodySizeDown, btnBodySizeUp,
            btnPageSizeDown, btnPageSizeUp
        )
        for (v in heightViews) {
            val lp = v.layoutParams
            lp.height = heightPx
            v.layoutParams = lp
            if (v is TextView) {
                v.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnTextSizeSp)
            }
        }
        tvSearchCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnTextSizeSp)
        tvContent.setTextSize(TypedValue.COMPLEX_UNIT_SP, bodyTextSizeSp)
        tvPageInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, pageTextSizeSp)
    }

    private fun updateSettingsLabels() {
        tvBoxHeightLabel.text = "1. 버튼 박스 높이: ${tempBoxHeight.toInt()}"
        tvBtnTextSizeLabel.text = "2. 버튼 텍스트 크기: ${tempBtnTextSize.toInt()}"
        tvListTextSizeLabel.text = "3. 목록(홈) 텍스트 크기: ${tempListTextSize.toInt()}"
        tvBodyTextSizeLabel.text = "4. 본문(파일) 텍스트 크기: ${tempBodyTextSize.toInt()}"
        tvPageTextSizeLabel.text = "5. 본문(파일) 페이지 번호 크기: ${tempPageTextSize.toInt()}"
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

            matchOffsets.clear()
            currentMatchIdx = -1
            etSearchQuery.setText("")
            tvSearchCount.text = "0/0"

            switchScreen("VIEWER")
            tvContent.text = fullText

            tvContent.post {
                scrollToOffset(currentCharOffset)
                updatePageInfoOnScroll()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "파일 열기 오류", Toast.LENGTH_SHORT).show()
            switchScreen("HOME")
        }
    }

    // 글자 오프셋(인덱스)을 정확한 Y픽셀 좌표로 변환해 스크롤 이동
    private fun scrollToOffset(offset: Int) {
        val layout = tvContent.layout ?: return
        val safeOffset = offset.coerceIn(0, fullText.length)
        val line = layout.getLineForOffset(safeOffset)
        val y = layout.getLineTop(line)
        scrollView.scrollTo(0, y)
        currentCharOffset = safeOffset
        saveCurrentState()
    }

    // 현재 스크롤 위치 기준으로 현재 줄 글자 위치 및 페이지 번호 계산
    private fun updatePageInfoOnScroll() {
        val layout = tvContent.layout ?: return
        val scrollY = scrollView.scrollY
        val viewHeight = scrollView.height
        val contentHeight = tvContent.height

        if (viewHeight > 0 && contentHeight > 0) {
            val totalPages = ((contentHeight + viewHeight - 1) / viewHeight).coerceAtLeast(1)
            val currentPage = ((scrollY + viewHeight / 2) / viewHeight + 1).coerceIn(1, totalPages)
            tvPageInfo.text = "$currentPage / $totalPages"
        }

        val topLine = layout.getLineForVertical(scrollY.coerceAtLeast(0))
        currentCharOffset = layout.getLineStart(topLine)
        saveCurrentState()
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
        boxHeightDp = prefs.getFloat("box_height_dp", 40f)
        btnTextSizeSp = prefs.getFloat("btn_text_size", 15f)
        listTextSizeSp = prefs.getFloat("list_text_size", 17f)
        bodyTextSizeSp = prefs.getFloat("body_text_size", 20f)
        pageTextSizeSp = prefs.getFloat("page_text_size", 14f)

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
            val step = (scrollView.height * 0.85).toInt()
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    scrollView.smoothScrollBy(0, -step)
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    scrollView.smoothScrollBy(0, step)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}
