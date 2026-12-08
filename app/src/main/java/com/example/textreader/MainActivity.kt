package com.example.textreader

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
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
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

class MainActivity : AppCompatActivity() {

    // ───────── 뷰 ─────────
    private lateinit var rootLayout: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var searchBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var homeView: FrameLayout
    private lateinit var viewerView: LinearLayout
    private lateinit var settingsView: ScrollView

    private lateinit var btnHome: TextView
    private lateinit var btnFile: TextView
    private lateinit var btnSearch: TextView
    private lateinit var btnClose: TextView
    private lateinit var btnSettings: TextView

    private lateinit var btnSelect: TextView
    private lateinit var btnDelete: TextView
    private lateinit var btnDeleteAll: TextView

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
    private lateinit var etBoxHeight: EditText
    private lateinit var etBtnTextSize: EditText
    private lateinit var etListTextSize: EditText
    private lateinit var etListSpacing: EditText
    private lateinit var etBodyTextSize: EditText
    private lateinit var etBodySpacing: EditText
    private lateinit var etPageTextSize: EditText

    // ───────── 데이터 ─────────
    data class BookItem(val uri: String, val name: String)

    private val bookList = mutableListOf<BookItem>()
    private lateinit var fileAdapter: ArrayAdapter<BookItem>

    // 파일 목록 선택 상태
    private var selectMode = false
    private val selectedUris = mutableSetOf<String>()

    private var currentScreen = "HOME"
    private var previousScreenBeforeSettings = "HOME"

    private var fullText = ""
    private var currentUriString = ""
    private var currentCharOffset = 0

    // 검색
    private val matchOffsets = mutableListOf<Int>()
    private var currentMatchIdx = -1
    private var lastSearchQuery = ""

    // 7가지 설정 값 (기본값 = 기존 값)
    private var boxHeightDp = 40f
    private var btnTextSizeSp = 15f
    private var listTextSizeSp = 17f
    private var listSpacingDp = 4f      // 목록 항목 사이 간격(dp) — 기존 dividerHeight 4dp
    private var bodyTextSizeSp = 20f
    private var bodySpacing = 1.35f     // 본문 줄간격 배수 — 기존 lineSpacingMultiplier 1.35
    private var pageTextSizeSp = 14f

    // 파일 열기 안정화용
    private val uiHandler = Handler(Looper.getMainLooper())
    private var loadToken = 0           // 가장 최근 열기 요청만 유효
    private var restoreToken = 0        // 가장 최근 위치 복원만 유효
    private var isRestoring = false     // 위치 복원 중에는 스크롤 이벤트로 오프셋을 덮어쓰지 않음
    private val saveRunnable = Runnable { saveCurrentState() }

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
            } else {
                Toast.makeText(this, "이미 목록에 있는 파일입니다.", Toast.LENGTH_SHORT).show()
            }
            switchScreen("HOME")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        setupSystemBars()

        bindViews()
        tvContent.setTextIsSelectable(true)   // 본문 길게 눌러 복사
        setupImeInsets()
        applyButtonBorders()
        loadSavedPreferences()
        applyAllSizes()
        setupFileList()
        setupListeners()
        fillSettingsInputs()
        updateSelectButtonUI()

        val savedScreen = prefs.getString("last_screen", "HOME") ?: "HOME"
        val savedUri = prefs.getString("last_uri", "") ?: ""

        if (savedScreen == "VIEWER" && savedUri.isNotEmpty() && bookList.any { it.uri == savedUri }) {
            switchScreen("HOME")
            openBook(savedUri)
        } else {
            switchScreen("HOME")
        }
    }

    // ───────── 스타일 ─────────
    private fun createBoxDrawable(filled: Boolean = false): GradientDrawable {
        return GradientDrawable().apply {
            setColor(if (filled) Color.BLACK else Color.WHITE)
            setStroke(dpToPx(1.5f), Color.BLACK)
            cornerRadius = dpToPx(8f).toFloat()
        }
    }

    private fun applyButtonBorders() {
        val boxViews = listOf<View>(
            btnHome, btnFile, btnSearch, btnClose, btnSettings,
            etSearchQuery, btnGoMatch, btnCloseSearch,
            btnSaveSettings,
            btnSelect, btnDelete, btnDeleteAll,
            etBoxHeight, etBtnTextSize, etListTextSize, etListSpacing,
            etBodyTextSize, etBodySpacing, etPageTextSize
        )
        for (v in boxViews) {
            v.background = createBoxDrawable()
        }
        // 입력창: 배경을 바꾸면 기본 패딩이 사라지므로 상하 패딩 0, 좌우만 주고 세로 가운데 정렬
        val inputs = listOf(
            etSearchQuery, etBoxHeight, etBtnTextSize, etListTextSize,
            etListSpacing, etBodyTextSize, etBodySpacing, etPageTextSize
        )
        for (e in inputs) {
            e.setPadding(dpToPx(10f), 0, dpToPx(10f), 0)
        }
        etSearchQuery.gravity = Gravity.CENTER_VERTICAL or Gravity.START
    }

    // 상태표시줄/내비게이션바 영역만큼 여백을 주고, 키보드가 올라오면 그만큼 화면을 위로 밀어 올림
    // (AndroidManifest의 해당 Activity에 android:windowSoftInputMode="adjustResize" 권장)
    private fun setupImeInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
    }

    private fun bindViews() {
        rootLayout = findViewById(R.id.rootLayout)
        topBar = findViewById(R.id.topBar)
        searchBar = findViewById(R.id.searchBar)
        bottomBar = findViewById(R.id.bottomBar)
        homeView = findViewById(R.id.homeView)
        viewerView = findViewById(R.id.viewerView)
        settingsView = findViewById(R.id.settingsView)

        btnHome = findViewById(R.id.btnHome)
        btnFile = findViewById(R.id.btnFile)
        btnSearch = findViewById(R.id.btnSearch)
        btnClose = findViewById(R.id.btnClose)
        btnSettings = findViewById(R.id.btnSettings)

        btnSelect = findViewById(R.id.btnSelect)
        btnDelete = findViewById(R.id.btnDelete)
        btnDeleteAll = findViewById(R.id.btnDeleteAll)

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
        etBoxHeight = findViewById(R.id.etBoxHeight)
        etBtnTextSize = findViewById(R.id.etBtnTextSize)
        etListTextSize = findViewById(R.id.etListTextSize)
        etListSpacing = findViewById(R.id.etListSpacing)
        etBodyTextSize = findViewById(R.id.etBodyTextSize)
        etBodySpacing = findViewById(R.id.etBodySpacing)
        etPageTextSize = findViewById(R.id.etPageTextSize)
    }

    // ───────── 파일 목록 ─────────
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
                val mark = if (selectedUris.contains(item.uri)) "◉" else "○"
                tv.text = "$mark  ${item.name}$statusText"
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, listTextSizeSp)
                val padV = dpToPx(listTextSizeSp * 0.6f)
                val padH = dpToPx(8f)
                val indent = dpToPx(14f)      // ○ 항목 들여쓰기
                tv.setPadding(padH + indent, padV, padH, padV)
                return tv
            }
        }
        lvFiles.adapter = fileAdapter
        refreshFileListUI()

        lvFiles.setOnItemClickListener { _, _, position, _ ->
            val item = bookList.getOrNull(position) ?: return@setOnItemClickListener
            if (selectMode) {
                if (!selectedUris.add(item.uri)) selectedUris.remove(item.uri)
                fileAdapter.notifyDataSetChanged()
            } else {
                openBook(item.uri)
            }
        }
    }

    private fun updateSelectButtonUI() {
        btnSelect.background = createBoxDrawable(filled = selectMode)
        btnSelect.setTextColor(if (selectMode) Color.WHITE else Color.BLACK)
    }

    private fun setSelectMode(on: Boolean) {
        selectMode = on
        if (!on) selectedUris.clear()
        updateSelectButtonUI()
        fileAdapter.notifyDataSetChanged()
    }

    private fun deleteSelected() {
        if (selectedUris.isEmpty()) {
            Toast.makeText(this, "삭제할 파일을 먼저 선택하세요. (선택 → 파일 터치)", Toast.LENGTH_SHORT).show()
            return
        }
        removeBooks(selectedUris.toSet())
    }

    private fun confirmDeleteAll() {
        if (bookList.isEmpty()) {
            Toast.makeText(this, "삭제할 파일이 없습니다.", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setMessage("목록의 파일 ${bookList.size}개를 모두 삭제할까요?\n(원본 파일은 지워지지 않습니다)")
            .setPositiveButton("전체삭제") { _, _ -> removeBooks(bookList.map { it.uri }.toSet()) }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun removeBooks(uris: Set<String>) {
        loadToken++   // 진행 중이던 열기 요청 무효화
        val editor = prefs.edit()
        for (u in uris) {
            try {
                contentResolver.releasePersistableUriPermission(
                    Uri.parse(u), Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) { }
            editor.remove("offset_$u")
            if (prefs.getString("last_uri", "") == u) editor.remove("last_uri")
        }
        editor.apply()

        bookList.removeAll { it.uri in uris }
        if (currentUriString in uris) {
            currentUriString = ""
            fullText = ""
            currentCharOffset = 0
            tvContent.text = ""
        }
        saveBookList()
        setSelectMode(false)
        refreshFileListUI()
        Toast.makeText(this, "삭제되었습니다.", Toast.LENGTH_SHORT).show()
    }

    // ───────── 리스너 ─────────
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
            fillSettingsInputs()
            switchScreen("SETTINGS")
        }

        // 하단 고정 탭바
        btnSelect.setOnClickListener { setSelectMode(!selectMode) }
        btnDelete.setOnClickListener { deleteSelected() }
        btnDeleteAll.setOnClickListener { confirmDeleteAll() }

        // 검색 입력창에서 엔터(검색) → 결과 개수만 계산 (이동은 '바로가기')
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

        // '바로가기': 처음엔 항상 첫 번째 결과, 누를 때마다 다음 결과(마지막 다음은 처음으로)
        btnGoMatch.setOnClickListener {
            val query = normalizeQuery(etSearchQuery.text.toString())
            if (query.isEmpty()) {
                Toast.makeText(this, "검색어를 입력하세요.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (query != lastSearchQuery || matchOffsets.isEmpty()) {
                performSearch()
            }
            if (matchOffsets.isNotEmpty()) {
                currentMatchIdx = (currentMatchIdx + 1) % matchOffsets.size
                tvSearchCount.text = "${currentMatchIdx + 1}/${matchOffsets.size}"
                scrollToOffset(matchOffsets[currentMatchIdx])
                hideKeyboard()
            }
        }

        btnCloseSearch.setOnClickListener { hideSearchBar() }

        // 설정 저장: 7개 값을 한 번에 저장
        btnSaveSettings.setOnClickListener { saveSettings() }

        // 스크롤할 때 현재 줄의 글자 오프셋·페이지 번호 계산 (위치 복원 중에는 무시)
        scrollView.viewTreeObserver.addOnScrollChangedListener {
            if (currentScreen == "VIEWER" && fullText.isNotEmpty() && !isRestoring) {
                updatePageInfoOnScroll()
            }
        }
    }

    // ───────── 설정 ─────────
    private fun fmt(v: Float): String =
        if (v % 1f == 0f) v.toInt().toString() else v.toString()

    private fun fillSettingsInputs() {
        etBoxHeight.setText(fmt(boxHeightDp))
        etBtnTextSize.setText(fmt(btnTextSizeSp))
        etListTextSize.setText(fmt(listTextSizeSp))
        etListSpacing.setText(fmt(listSpacingDp))
        etBodyTextSize.setText(fmt(bodyTextSizeSp))
        etBodySpacing.setText(fmt(bodySpacing))
        etPageTextSize.setText(fmt(pageTextSizeSp))
    }

    private fun parseInput(et: EditText, current: Float, min: Float, max: Float): Float {
        val v = et.text.toString().trim().replace(',', '.').toFloatOrNull() ?: return current
        return v.coerceIn(min, max)
    }

    private fun saveSettings() {
        boxHeightDp = parseInput(etBoxHeight, boxHeightDp, 20f, 120f)
        btnTextSizeSp = parseInput(etBtnTextSize, btnTextSizeSp, 8f, 40f)
        listTextSizeSp = parseInput(etListTextSize, listTextSizeSp, 8f, 60f)
        listSpacingDp = parseInput(etListSpacing, listSpacingDp, 0f, 60f)
        bodyTextSizeSp = parseInput(etBodyTextSize, bodyTextSizeSp, 8f, 80f)
        bodySpacing = parseInput(etBodySpacing, bodySpacing, 0.8f, 4f)
        pageTextSizeSp = parseInput(etPageTextSize, pageTextSizeSp, 8f, 40f)

        prefs.edit()
            .putFloat("box_height_dp", boxHeightDp)
            .putFloat("btn_text_size", btnTextSizeSp)
            .putFloat("list_text_size", listTextSizeSp)
            .putFloat("list_spacing_dp", listSpacingDp)
            .putFloat("body_text_size", bodyTextSizeSp)
            .putFloat("body_line_spacing", bodySpacing)
            .putFloat("page_text_size", pageTextSizeSp)
            .apply()

        hideKeyboard()
        fillSettingsInputs()   // 범위를 벗어난 값은 보정된 값으로 다시 표시

        val offsetToKeep = currentCharOffset
        applyAllSizes()
        fileAdapter.notifyDataSetChanged()
        Toast.makeText(this, "저장되었습니다.", Toast.LENGTH_SHORT).show()

        if (previousScreenBeforeSettings == "VIEWER" && fullText.isNotEmpty()) {
            switchScreen("VIEWER")
            restoreScroll(offsetToKeep)   // 글자 크기·줄간격이 바뀌어도 읽던 위치 유지
        } else {
            switchScreen("HOME")
        }
    }

    private fun applyAllSizes() {
        val heightPx = dpToPx(boxHeightDp)
        val heightViews = listOf<TextView>(
            btnHome, btnFile, btnSearch, btnClose, btnSettings,
            btnGoMatch, btnCloseSearch, btnSaveSettings,
            btnSelect, btnDelete, btnDeleteAll
        )
        for (v in heightViews) {
            val lp = v.layoutParams
            lp.height = heightPx
            v.layoutParams = lp
            v.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnTextSizeSp)
        }

        // 검색 입력창: 글자가 박스보다 커서 잘리지 않도록 최소 높이를 글자 크기에 맞춤
        val etHeight = maxOf(heightPx, dpToPx(btnTextSizeSp * 2.1f))
        val etLp = etSearchQuery.layoutParams
        etLp.height = etHeight
        etSearchQuery.layoutParams = etLp
        etSearchQuery.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnTextSizeSp)

        tvSearchCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnTextSizeSp)
        tvContent.setTextSize(TypedValue.COMPLEX_UNIT_SP, bodyTextSizeSp)
        tvContent.setLineSpacing(0f, bodySpacing)
        tvPageInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, pageTextSizeSp)
        lvFiles.dividerHeight = dpToPx(listSpacingDp)
    }

    // ───────── 검색 ─────────
    // 한글 조합형/분해형(NFC/NFD) 차이, 보이지 않는 문자, 앞뒤 공백 때문에 검색이 빗나가지 않도록 정리
    private fun normalizeQuery(raw: String): String =
        Normalizer.normalize(raw, Normalizer.Form.NFC)
            .replace("\u200B", "").replace("\uFEFF", "")
            .trim()

    private fun performSearch() {
        val query = normalizeQuery(etSearchQuery.text.toString())
        matchOffsets.clear()
        currentMatchIdx = -1
        lastSearchQuery = query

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
            // 아직 이동 전이므로 0/총개수 — 바로가기를 처음 누르면 1번째 결과로 이동
            tvSearchCount.text = "0/${matchOffsets.size}"
            hideKeyboard()
        }
    }

    private fun resetSearchState() {
        matchOffsets.clear()
        currentMatchIdx = -1
        lastSearchQuery = ""
        etSearchQuery.setText("")
        tvSearchCount.text = "0/0"
    }

    private fun hideSearchBar() {
        searchBar.visibility = View.GONE
        hideKeyboard()
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val token = currentFocus?.windowToken ?: etSearchQuery.windowToken
        imm.hideSoftInputFromWindow(token, 0)
        currentFocus?.clearFocus()
    }

    // ───────── 화면 전환 ─────────
    private fun switchScreen(screen: String) {
        currentScreen = screen
        homeView.visibility = if (screen == "HOME") View.VISIBLE else View.GONE
        viewerView.visibility = if (screen == "VIEWER") View.VISIBLE else View.GONE
        settingsView.visibility = if (screen == "SETTINGS") View.VISIBLE else View.GONE
        // 하단 고정 탭바: 파일 목록 화면에서만
        bottomBar.visibility = if (screen == "HOME") View.VISIBLE else View.GONE

        topBar.visibility = View.VISIBLE
        if (screen == "HOME") {
            refreshFileListUI()
        } else if (selectMode) {
            setSelectMode(false)
        }
        saveCurrentState()
    }

    // ───────── 파일 열기 (백그라운드 읽기 + 최신 요청만 반영) ─────────
    private fun openBook(uriStr: String) {
        saveCurrentState()                 // 지금 보던 책의 위치를 먼저 저장
        val myToken = ++loadToken

        Thread {
            val text: String? = try {
                readTextFile(uriStr)
            } catch (e: Throwable) {       // SecurityException, OOM 등 포함
                null
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || myToken != loadToken) return@runOnUiThread
                if (text == null) {
                    Toast.makeText(
                        this,
                        "파일을 열 수 없습니다. 목록에서 삭제 후 다시 추가해 보세요.",
                        Toast.LENGTH_LONG
                    ).show()
                    if (currentScreen != "VIEWER") switchScreen("HOME")
                } else {
                    showBook(uriStr, text)
                }
            }
        }.start()
    }

    private fun showBook(uriStr: String, text: String) {
        val savedOffset = prefs.getInt("offset_$uriStr", 0).coerceIn(0, text.length)

        isRestoring = true                 // 아래 작업 중 스크롤 이벤트가 오프셋을 덮어쓰지 못하게 막음
        fullText = text
        currentUriString = uriStr
        currentCharOffset = savedOffset
        resetSearchState()
        searchBar.visibility = View.GONE

        tvContent.clearFocus()
        tvContent.setText(text, TextView.BufferType.NORMAL)
        scrollView.scrollTo(0, 0)
        switchScreen("VIEWER")
        restoreScroll(savedOffset)
    }

    // 레이아웃이 완료된 뒤(그리기 직전)에 저장된 글자 위치로 스크롤
    private fun restoreScroll(offset: Int) {
        val myToken = ++restoreToken
        isRestoring = true
        var done = false

        fun finish() {
            if (done || myToken != restoreToken) return
            done = true
            applyScrollToOffset(offset)
            isRestoring = false
            updatePageInfoOnScroll()
        }

        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val vto = tvContent.viewTreeObserver
                if (vto.isAlive) vto.removeOnPreDrawListener(this)
                finish()
                return true
            }
        }
        tvContent.viewTreeObserver.addOnPreDrawListener(listener)
        tvContent.requestLayout()
        // 안전장치: 혹시 그리기 콜백이 오지 않아도 복원 플래그가 영구히 남지 않도록
        uiHandler.postDelayed({
            if (myToken == restoreToken) {
                if (!done) finish()
                isRestoring = false
            }
        }, 3000)
    }

    private fun readTextFile(uriStr: String): String? {
        val bytes = contentResolver.openInputStream(Uri.parse(uriStr))?.use { it.readBytes() }
            ?: return null
        return decodeBytes(bytes)
    }

    // 본문도 NFC로 통일 (맥/일부 앱에서 만든 분해형 한글 파일도 검색되도록)
    private fun decodeBytes(bytes: ByteArray): String =
        Normalizer.normalize(decodeRaw(bytes), Normalizer.Form.NFC)

    private fun decodeRaw(bytes: ByteArray): String {
        // UTF-16 BOM
        if (bytes.size >= 2) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 0xFF && b1 == 0xFE) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            if (b0 == 0xFE && b1 == 0xFF) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        // 엄격한 UTF-8 → 실패하면 한글 ANSI(CP949/EUC-KR)
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (e: CharacterCodingException) {
            val cs = try { Charset.forName("MS949") } catch (_: Exception) { Charset.forName("EUC-KR") }
            String(bytes, cs)
        }
    }

    // 글자 오프셋 → Y좌표로 변환해 스크롤 (저장 없이 이동만)
    private fun applyScrollToOffset(offset: Int) {
        val layout = tvContent.layout ?: return
        val safeOffset = offset.coerceIn(0, fullText.length)
        val line = layout.getLineForOffset(safeOffset)
        scrollView.scrollTo(0, layout.getLineTop(line))
        currentCharOffset = safeOffset
    }

    // 검색 이동 등 사용자 동작용 (이동 + 저장)
    private fun scrollToOffset(offset: Int) {
        applyScrollToOffset(offset)
        saveCurrentState()
    }

    // 현재 스크롤 위치 기준 현재 줄 글자 위치 및 페이지 번호 계산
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
        scheduleSave()                     // 스크롤 중 매번 저장하지 않고 잠깐 모아서 저장
    }

    // ───────── 저장/복원 ─────────
    private fun scheduleSave() {
        uiHandler.removeCallbacks(saveRunnable)
        uiHandler.postDelayed(saveRunnable, 500)
    }

    private fun saveCurrentState() {
        val editor = prefs.edit()
        val screenToSave = if (currentScreen == "SETTINGS") previousScreenBeforeSettings else currentScreen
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
        listSpacingDp = prefs.getFloat("list_spacing_dp", 4f)
        bodyTextSizeSp = prefs.getFloat("body_text_size", 20f)
        bodySpacing = prefs.getFloat("body_line_spacing", 1.35f)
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
        try {
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) result = cursor.getString(idx) ?: result
                }
            }
        } catch (_: Exception) { }
        return result
    }

    private fun dpToPx(dp: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics
        ).toInt()
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(saveRunnable)
        saveCurrentState()
    }

    override fun onDestroy() {
        loadToken++
        restoreToken++
        uiHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // 상단(기기정보·배터리 등)과 하단 바를 표시: 흰 바탕 + 검은 아이콘/글씨
    @Suppress("DEPRECATION")
    private fun setupSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.WHITE
        window.navigationBarColor = Color.WHITE
        WindowInsetsControllerCompat(window, window.decorView).let { controller ->
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.isAppearanceLightStatusBars = true
            controller.isAppearanceLightNavigationBars = true
        }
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
