package com.example.textreader

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.PowerManager
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.SpannableString
import android.text.Spanned
import android.text.style.LineHeightSpan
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
import android.widget.SeekBar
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
import java.util.Locale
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
    private lateinit var settingsView: LinearLayout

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

    // 하단 고정바(오디오 재생바)
    private lateinit var viewerBottomBar: LinearLayout
    private lateinit var btnAudioLink: TextView
    private lateinit var btnAbRepeat: TextView
    private lateinit var btnPlayPause: TextView
    private lateinit var btnRewind: TextView
    private lateinit var btnForward: TextView
    private lateinit var tvAbStatus: TextView
    private lateinit var tvAudioTime: TextView
    private lateinit var seekBar: SeekBar

    private lateinit var btnSaveSettings: TextView
    private lateinit var etBoxHeight: EditText
    private lateinit var etBtnTextSize: EditText
    private lateinit var etListTextSize: EditText
    private lateinit var etListSpacing: EditText
    private lateinit var etBodyTextSize: EditText
    private lateinit var etBodySpacing: EditText
    private lateinit var etPageTextSize: EditText
    private lateinit var etRewindSeconds: EditText
    private lateinit var etForwardSeconds: EditText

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

    // 설정 값 (기본값 = 기존 값)
    private var boxHeightDp = 40f
    private var btnTextSizeSp = 15f
    private var listTextSizeSp = 17f
    private var listSpacingDp = 4f      // 목록 항목 사이 간격(dp) — 기존 dividerHeight 4dp
    private var bodyTextSizeSp = 20f
    private var bodySpacing = 1.35f     // 본문 줄간격 배수 — 기존 lineSpacingMultiplier 1.35
    private var pageTextSizeSp = 14f
    private var rewindSeconds = 10
    private var forwardSeconds = 10
    private var paragraphGap = 1.0f     // 문단 간격(빈 줄 높이) 배수 — 1.0 = 기존 모습 그대로

    // 빈 줄 위치(문단 간격 적용용): [start, end) 범위 목록
    private var blankStarts = IntArray(0)
    private var blankEnds = IntArray(0)

    // 키보드 단축키 (0=▶, 1=⏮, 2=⏭, 3=↹ 구간 반복) / 값 0 = 미지정
    private val keyCodes = IntArray(4)
    private val tempKeyCodes = IntArray(4)
    private val keyPrefNames = arrayOf("key_play", "key_rewind", "key_forward", "key_ab_repeat")
    private val keyActionLabels = arrayOf(
        "▶  재생 / 일시정지",
        "⏮  뒤로 건너뛰기",
        "⏭  앞으로 건너뛰기",
        "↹  구간 반복"
    )
    private var capturingKeyIndex = -1
    private lateinit var keyMapContainer: LinearLayout
    private lateinit var keyMapBtns: Array<TextView>
    private lateinit var etParaGap: EditText

    // 파일 열기 안정화용
    private val uiHandler = Handler(Looper.getMainLooper())
    private var loadToken = 0           // 가장 최근 열기 요청만 유효
    private var restoreToken = 0        // 가장 최근 위치 복원만 유효
    private var isRestoring = false     // 위치 복원 중에는 스크롤 이벤트로 오프셋을 덮어쓰지 않음
    private val saveRunnable = Runnable { saveCurrentState() }

    // ───────── 오디오 상태 ─────────
    private var mediaPlayer: MediaPlayer? = null
    private var isPlayerPrepared = false
    // A-B 반복: 0=해제, 1=A 지정, 2=A-B 반복
    private var abRepeatState = 0
    private var abStartMs = -1
    private var abEndMs = -1
    private var lastTimeUiUpdate = 0L
    private var audioFocusRequest: AudioFocusRequest? = null
    private var playerBookUri = ""              // 현재 플레이어가 속한 책
    private var pausedByTransientLoss = false
    private var askedNotificationPermission = false
    // 다른 앱 실행·바탕화면 등으로는 멈추지 않음.
    // 전화/알람처럼 잠깐 소리를 가져가는 경우만 잠시 멈췄다가 끝나면 자동으로 이어서 재생.
    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        val mp = mediaPlayer
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                try { mp?.setVolume(0.3f, 0.3f) } catch (_: Exception) { }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                try {
                    if (mp != null && isPlayerPrepared && mp.isPlaying) {
                        mp.pause()
                        pausedByTransientLoss = true
                        btnPlayPause.text = "▶"
                    }
                } catch (_: Exception) { }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                try {
                    mp?.setVolume(1f, 1f)
                    if (pausedByTransientLoss && mp != null && isPlayerPrepared) {
                        mp.start()
                        btnPlayPause.text = "❚❚"
                        startProgressUpdater()
                    }
                } catch (_: Exception) { }
                pausedByTransientLoss = false
            }
            // AUDIOFOCUS_LOSS(다른 앱이 오디오를 시작함): 사용자가 정지하기 전까지 계속 재생
        }
    }
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }
    private val progressRunnable = object : Runnable {
        override fun run() {
            val mp = mediaPlayer ?: return
            if (!isPlayerPrepared) return
            try {
                if (!mp.isPlaying) return
                val position = mp.currentPosition
                val now = System.currentTimeMillis()
                if (abRepeatState == 2 && abEndMs > abStartMs && position >= abEndMs) {
                    mp.seekTo(abStartMs)
                    seekBar.progress = abStartMs
                    updateTimeLabel()
                    lastTimeUiUpdate = now
                } else {
                    seekBar.progress = position
                    if (now - lastTimeUiUpdate >= 400L) {
                        updateTimeLabel()
                        lastTimeUiUpdate = now
                    }
                }
            } catch (_: Exception) {
                return
            }
            // A-B 반복 중에도 과도한 UI 갱신을 피하도록 100ms 간격으로 확인, 평소엔 0.5초 간격
            uiHandler.postDelayed(this, if (abRepeatState == 2) 100L else 500L)
        }
    }

    // ❖ : 현재 책에 연결할 오디오 파일 선택
    private val audioPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            if (currentUriString.isEmpty()) return@let
            try {
                contentResolver.takePersistableUriPermission(
                    it, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) { }
            releasePlayer(save = false)   // 이전 오디오의 재생 위치가 새 연결에 섞이지 않게
            prefs.edit()
                .putString("audio_$currentUriString", it.toString())
                .remove("audiopos_$currentUriString")
                .apply()
            preparePlayer(it.toString())
            Toast.makeText(this, "오디오를 연결했습니다.", Toast.LENGTH_SHORT).show()
        }
    }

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
        buildKeyMapRows()
        setupImeInsets()
        applyButtonBorders()
        loadSavedPreferences()
        applyAllSizes()
        setupFileList()
        setupListeners()
        setupAudioControls()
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
    private fun createBoxDrawable(filled: Boolean = false, bold: Boolean = false): GradientDrawable {
        return GradientDrawable().apply {
            setColor(if (filled) Color.BLACK else Color.WHITE)
            setStroke(dpToPx(if (bold) 3f else 1.5f), Color.BLACK)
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
            etBodyTextSize, etBodySpacing, etParaGap, etPageTextSize,
            etRewindSeconds, etForwardSeconds
        )
        for (v in boxViews) {
            v.background = createBoxDrawable()
        }
        // 입력창: 배경을 바꾸면 기본 패딩이 사라지므로 상하 패딩 0, 좌우만 주고 세로 가운데 정렬
        val inputs = listOf(
            etSearchQuery, etBoxHeight, etBtnTextSize, etListTextSize,
            etListSpacing, etBodyTextSize, etBodySpacing, etParaGap, etPageTextSize,
            etRewindSeconds, etForwardSeconds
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
        viewerBottomBar = findViewById(R.id.viewerBottomBar)
        btnAudioLink = findViewById(R.id.btnAudioLink)
        btnAbRepeat = findViewById(R.id.btnAbRepeat)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnRewind = findViewById(R.id.btnRewind)
        btnForward = findViewById(R.id.btnForward)
        tvAbStatus = findViewById(R.id.tvAbStatus)
        tvAudioTime = findViewById(R.id.tvAudioTime)
        seekBar = findViewById(R.id.seekBar)

        btnSaveSettings = findViewById(R.id.btnSaveSettings)
        etBoxHeight = findViewById(R.id.etBoxHeight)
        etBtnTextSize = findViewById(R.id.etBtnTextSize)
        etListTextSize = findViewById(R.id.etListTextSize)
        etListSpacing = findViewById(R.id.etListSpacing)
        etBodyTextSize = findViewById(R.id.etBodyTextSize)
        etBodySpacing = findViewById(R.id.etBodySpacing)
        etParaGap = findViewById(R.id.etParaGap)
        keyMapContainer = findViewById(R.id.keyMapContainer)
        etPageTextSize = findViewById(R.id.etPageTextSize)
        etRewindSeconds = findViewById(R.id.etRewindSeconds)
        etForwardSeconds = findViewById(R.id.etForwardSeconds)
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
        if (playerBookUri in uris) releasePlayer(save = false)
        val editor = prefs.edit()
        for (u in uris) {
            editor.remove("audio_$u")
            editor.remove("audiopos_$u")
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
        etParaGap.setText(fmt(paragraphGap))
        etPageTextSize.setText(fmt(pageTextSizeSp))
        etRewindSeconds.setText(rewindSeconds.toString())
        etForwardSeconds.setText(forwardSeconds.toString())
        for (i in keyCodes.indices) tempKeyCodes[i] = keyCodes[i]
        capturingKeyIndex = -1
        updateKeyMapButtons()
    }

    private fun parseInput(et: EditText, current: Float, min: Float, max: Float): Float {
        val v = et.text.toString().trim().replace(',', '.').toFloatOrNull() ?: return current
        return v.coerceIn(min, max)
    }

    private fun parseIntInput(et: EditText, current: Int, min: Int, max: Int): Int {
        val value = et.text.toString().trim().toIntOrNull() ?: return current
        return value.coerceIn(min, max)
    }

    private fun saveSettings() {
        boxHeightDp = parseInput(etBoxHeight, boxHeightDp, 20f, 120f)
        btnTextSizeSp = parseInput(etBtnTextSize, btnTextSizeSp, 8f, 40f)
        listTextSizeSp = parseInput(etListTextSize, listTextSizeSp, 8f, 60f)
        listSpacingDp = parseInput(etListSpacing, listSpacingDp, 0f, 60f)
        bodyTextSizeSp = parseInput(etBodyTextSize, bodyTextSizeSp, 8f, 80f)
        bodySpacing = parseInput(etBodySpacing, bodySpacing, 0.8f, 4f)
        pageTextSizeSp = parseInput(etPageTextSize, pageTextSizeSp, 8f, 40f)
        rewindSeconds = parseIntInput(etRewindSeconds, rewindSeconds, 1, 600)
        forwardSeconds = parseIntInput(etForwardSeconds, forwardSeconds, 1, 600)
        val oldGap = paragraphGap
        paragraphGap = parseInput(etParaGap, paragraphGap, 0f, 5f)
        for (i in keyCodes.indices) keyCodes[i] = tempKeyCodes[i]
        capturingKeyIndex = -1

        val ed = prefs.edit()
        for (i in keyCodes.indices) ed.putInt(keyPrefNames[i], keyCodes[i])
        ed.putFloat("paragraph_gap", paragraphGap)
            .putInt("audio_rewind_seconds", rewindSeconds)
            .putInt("audio_forward_seconds", forwardSeconds)
            .apply()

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
        if (oldGap != paragraphGap && fullText.isNotEmpty()) renderBody()   // 문단 간격 다시 적용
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
        tvPageInfo.minWidth = dpToPx(pageTextSizeSp * 5.2f)   // 페이지 수가 늘어도 줄어들지 않게 넉넉히 확보

        // 하단 고정바(오디오): 높이는 '버튼 박스 높이', 글자는 '버튼 텍스트 크기'에 연동
        viewerBottomBar.minimumHeight = heightPx
        for (b in listOf(btnAudioLink, btnAbRepeat, btnPlayPause, btnRewind, btnForward)) {
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnTextSizeSp)
        }
        tvAudioTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, maxOf(8f, btnTextSizeSp * 0.75f))
        tvAbStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, maxOf(8f, btnTextSizeSp * 0.65f))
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
            var text: String? = null
            var blanks: Pair<IntArray, IntArray> = Pair(IntArray(0), IntArray(0))
            try {
                text = readTextFile(uriStr)
                if (text != null) blanks = scanBlankLines(text)
            } catch (e: Throwable) {       // SecurityException, OOM 등 포함
                text = null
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
                    blankStarts = blanks.first
                    blankEnds = blanks.second
                    showBook(uriStr, text)
                }
            }
        }.start()
    }

    private fun showBook(uriStr: String, text: String) {
        val savedOffset = prefs.getInt("offset_$uriStr", 0).coerceIn(0, text.length)

        // 같은 책이면 재생 중인 오디오를 그대로 유지, 다른 책이면 이전 오디오 정리
        val keepPlayer = mediaPlayer != null && playerBookUri == uriStr
        if (!keepPlayer) releasePlayer()

        isRestoring = true                 // 아래 작업 중 스크롤 이벤트가 오프셋을 덮어쓰지 못하게 막음
        fullText = text
        currentUriString = uriStr
        currentCharOffset = savedOffset
        resetSearchState()
        searchBar.visibility = View.GONE

        renderBody()
        scrollView.scrollTo(0, 0)
        switchScreen("VIEWER")
        restoreScroll(savedOffset)

        // 이 책에 연결된 오디오가 있으면 준비
        if (keepPlayer) {
            syncAudioUi()
        } else {
            val linkedAudio = prefs.getString("audio_$uriStr", "") ?: ""
            if (linkedAudio.isNotEmpty()) preparePlayer(linkedAudio)
        }
    }

    // ───────── 문단 간격(빈 줄 높이) ─────────
    // 글자 수는 바꾸지 않고, 빈 줄의 높이만 배수로 조절 (1.0 = 기존과 동일, 0 = 빈 줄 숨김)
    private class BlankLineSpan(private val factor: Float) : LineHeightSpan {
        override fun chooseHeight(
            text: CharSequence, start: Int, end: Int,
            spanstartv: Int, lineHeight: Int, fm: Paint.FontMetricsInt
        ) {
            fm.ascent = (fm.ascent * factor).toInt()
            fm.descent = (fm.descent * factor).toInt()
            fm.top = (fm.top * factor).toInt()
            fm.bottom = (fm.bottom * factor).toInt()
        }
    }

    private fun scanBlankLines(text: String): Pair<IntArray, IntArray> {
        val starts = ArrayList<Int>()
        val ends = ArrayList<Int>()
        val n = text.length
        var ls = 0
        while (ls < n) {
            var nl = text.indexOf('\n', ls)
            val hasNl = nl != -1
            if (!hasNl) nl = n
            var blank = true
            var i = ls
            while (i < nl) {
                if (!text[i].isWhitespace()) { blank = false; break }
                i++
            }
            if (blank && hasNl) {
                starts.add(ls)
                ends.add(nl + 1)
            }
            ls = nl + 1
        }
        return Pair(starts.toIntArray(), ends.toIntArray())
    }

    private fun renderBody() {
        tvContent.clearFocus()
        if (paragraphGap == 1.0f || blankStarts.isEmpty()) {
            tvContent.setText(fullText, TextView.BufferType.NORMAL)
        } else {
            val sp = SpannableString(fullText)
            for (i in blankStarts.indices) {
                sp.setSpan(
                    BlankLineSpan(paragraphGap), blankStarts[i], blankEnds[i],
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            tvContent.setText(sp, TextView.BufferType.SPANNABLE)
        }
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
            tvPageInfo.text = "$currentPage/$totalPages"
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
        saveAudioPosition()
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
        rewindSeconds = prefs.getInt("audio_rewind_seconds", 10).coerceIn(1, 600)
        forwardSeconds = prefs.getInt("audio_forward_seconds", 10).coerceIn(1, 600)
        paragraphGap = prefs.getFloat("paragraph_gap", 1.0f)
        for (i in keyCodes.indices) keyCodes[i] = prefs.getInt(keyPrefNames[i], 0)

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

    // ═════════════ 오디오 재생 (❖ ↹ ▶ ⏮ ⏭ 오디오재생바) ═════════════
    private fun setupAudioControls() {
        btnAudioLink.setOnClickListener {
            if (currentUriString.isEmpty()) {
                Toast.makeText(this, "먼저 파일을 열어주세요.", Toast.LENGTH_SHORT).show()
            } else {
                audioPickerLauncher.launch(arrayOf("audio/*"))
            }
        }
        // ❖ 길게 누르면 연결 해제
        btnAudioLink.setOnLongClickListener {
            if (currentUriString.isNotEmpty() &&
                !prefs.getString("audio_$currentUriString", "").isNullOrEmpty()
            ) {
                releasePlayer(save = false)
                prefs.edit()
                    .remove("audio_$currentUriString")
                    .remove("audiopos_$currentUriString")
                    .apply()
                Toast.makeText(this, "오디오 연결을 해제했습니다.", Toast.LENGTH_SHORT).show()
            }
            true
        }
        btnAbRepeat.setOnClickListener { toggleAbRepeat() }
        btnPlayPause.setOnClickListener { togglePlayPause() }
        btnRewind.setOnClickListener { seekBySeconds(-rewindSeconds) }
        btnForward.setOnClickListener { seekBySeconds(forwardSeconds) }

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && isPlayerPrepared) {
                    try { mediaPlayer?.seekTo(progress) } catch (_: Exception) { }
                    updateTimeLabel()
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        setAudioControlsEnabled(false)
    }

    private fun setAudioControlsEnabled(enabled: Boolean) {
        for (b in listOf(btnAbRepeat, btnPlayPause, btnRewind, btnForward)) {
            b.isEnabled = enabled
            b.alpha = if (enabled) 1f else 0.35f
        }
        seekBar.isEnabled = enabled
    }

    private fun preparePlayer(uriStr: String) {
        releasePlayer()
        val boundBook = currentUriString
        playerBookUri = boundBook
        tvAudioTime.text = "준비 중..."
        try {
            val newPlayer = MediaPlayer()
            newPlayer.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            // 화면이 꺼져도 재생 유지 (매니페스트에 WAKE_LOCK 권한이 있을 때만 동작)
            if (checkSelfPermission(android.Manifest.permission.WAKE_LOCK) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                newPlayer.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            }
            newPlayer.setDataSource(applicationContext, Uri.parse(uriStr))
            newPlayer.setOnPreparedListener { mp ->
                if (mp !== mediaPlayer) return@setOnPreparedListener
                isPlayerPrepared = true
                setAudioControlsEnabled(true)
                btnPlayPause.text = "▶"
                seekBar.max = maxOf(mp.duration, 0)
                // 직전에 듣던 위치 복원
                val savedPos = prefs.getInt("audiopos_$boundBook", 0)
                if (savedPos > 0 && savedPos < mp.duration) {
                    try { mp.seekTo(savedPos) } catch (_: Exception) { }
                    seekBar.progress = savedPos
                }
                updateTimeLabel()
            }
            newPlayer.setOnCompletionListener { completed ->
                if (completed !== mediaPlayer) return@setOnCompletionListener
                if (abRepeatState == 2 && abEndMs > abStartMs) {
                    try {
                        completed.seekTo(abStartMs)
                        completed.start()
                        btnPlayPause.text = "❚❚"
                        startProgressUpdater()
                    } catch (_: IllegalStateException) {
                        btnPlayPause.text = "▶"
                        abandonAudioFocus()
                    }
                } else {
                    try { completed.seekTo(0) } catch (_: Exception) { }
                    seekBar.progress = 0
                    btnPlayPause.text = "▶"
                    abandonAudioFocus()
                    stopKeepAlive()
                    updateTimeLabel()
                }
            }
            newPlayer.setOnErrorListener { mp, _, _ ->
                if (mp === mediaPlayer) {
                    releasePlayer(save = false)
                    tvAudioTime.text = "오디오 오류"
                }
                true
            }
            mediaPlayer = newPlayer
            newPlayer.prepareAsync()
        } catch (e: Exception) {
            releasePlayer(save = false)
            tvAudioTime.text = "재생 불가"
            Toast.makeText(this, "오디오를 열 수 없습니다. ❖로 다시 연결해 보세요.", Toast.LENGTH_LONG).show()
        }
    }

    private fun togglePlayPause() {
        val mp = mediaPlayer ?: return
        if (!isPlayerPrepared) return
        try {
            if (mp.isPlaying) {
                mp.pause()
                btnPlayPause.text = "▶"
                pausedByTransientLoss = false
                abandonAudioFocus()
                stopKeepAlive()
            } else {
                requestAudioFocus()
                mp.start()
                btnPlayPause.text = "❚❚"
                startProgressUpdater()
                startKeepAlive()
            }
        } catch (_: IllegalStateException) { }
    }

    /** 오디오 포커스를 잃었을 때(전화, 다른 앱 재생 등)나 홈으로 나갈 때 일시정지 */
    private fun pausePlayback() {
        val mp = mediaPlayer ?: return
        if (!isPlayerPrepared) return
        try {
            if (mp.isPlaying) mp.pause()
        } catch (_: IllegalStateException) { }
        btnPlayPause.text = "▶"
        pausedByTransientLoss = false
        abandonAudioFocus()
        stopKeepAlive()
    }

    // 백그라운드(다른 앱·바탕화면)에서도 재생이 끊기지 않도록 포그라운드 서비스로 앱을 유지
    private fun startKeepAlive() {
        if (Build.VERSION.SDK_INT >= 33 && !askedNotificationPermission &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            askedNotificationPermission = true
            try { notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS) } catch (_: Exception) { }
        }
        AudioKeepAliveService.onStopRequested = { pausePlayback() }
        try { AudioKeepAliveService.start(this) } catch (_: Exception) { }
    }

    private fun stopKeepAlive() {
        try { AudioKeepAliveService.stop(this) } catch (_: Exception) { }
    }

    // 앱으로 돌아왔을 때(또는 같은 책을 다시 열 때) 재생 UI를 현재 재생 상태에 맞춤
    private fun syncAudioUi() {
        val mp = mediaPlayer ?: return
        if (!isPlayerPrepared) return
        try {
            setAudioControlsEnabled(true)
            seekBar.max = maxOf(mp.duration, 0)
            seekBar.progress = mp.currentPosition
            btnPlayPause.text = if (mp.isPlaying) "❚❚" else "▶"
            updateTimeLabel()
            updateAbStatus()
            if (mp.isPlaying) startProgressUpdater()
        } catch (_: IllegalStateException) { }
    }

    private fun requestAudioFocus() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val req = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(audioFocusListener)
                .build()
                .also { audioFocusRequest = it }
            am.requestAudioFocus(req)
        } catch (_: Exception) { }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val req = audioFocusRequest ?: return
        try {
            (getSystemService(Context.AUDIO_SERVICE) as AudioManager).abandonAudioFocusRequest(req)
        } catch (_: Exception) { }
    }

    private fun seekBySeconds(deltaSec: Int) {
        val mp = mediaPlayer ?: return
        if (!isPlayerPrepared) return
        try {
            val dur = mp.duration
            if (dur <= 0) return
            val target = (mp.currentPosition + deltaSec * 1000).coerceIn(0, dur)
            mp.seekTo(target)
            seekBar.progress = target
            updateTimeLabel()
        } catch (_: IllegalStateException) { }
    }

    private fun startProgressUpdater() {
        uiHandler.removeCallbacks(progressRunnable)
        uiHandler.post(progressRunnable)
    }

    // ↹ A-B 구간 반복: 첫 클릭 A 지정, 두 번째 클릭 B 지정, 세 번째 클릭 해제
    private fun toggleAbRepeat() {
        val mp = mediaPlayer
        if (!isPlayerPrepared || mp == null) {
            Toast.makeText(this, "오디오가 준비된 뒤 사용할 수 있습니다.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            when (abRepeatState) {
                0 -> {
                    abStartMs = mp.currentPosition.coerceIn(0, maxOf(mp.duration, 0))
                    abEndMs = -1
                    abRepeatState = 1
                    updateAbStatus()
                    Toast.makeText(this, "A 시작점 설정", Toast.LENGTH_SHORT).show()
                }
                1 -> {
                    val candidateEnd = mp.currentPosition.coerceIn(0, maxOf(mp.duration, 0))
                    if (candidateEnd <= abStartMs) {
                        Toast.makeText(this, "B 지점은 A 지점보다 뒤에 설정하세요.", Toast.LENGTH_SHORT).show()
                        return
                    }
                    abEndMs = candidateEnd
                    abRepeatState = 2
                    updateAbStatus()
                    mp.seekTo(abStartMs)
                    seekBar.progress = abStartMs
                    updateTimeLabel()
                    if (mp.isPlaying) startProgressUpdater()
                    Toast.makeText(this, "A-B 구간 반복 시작", Toast.LENGTH_SHORT).show()
                }
                else -> {
                    clearAbRepeat()
                    Toast.makeText(this, "A-B 반복 해제", Toast.LENGTH_SHORT).show()
                }
            }
        } catch (_: IllegalStateException) {
            Toast.makeText(this, "구간 반복을 설정할 수 없습니다.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateAbStatus() {
        if (abRepeatState == 0) {
            tvAbStatus.text = ""
            tvAbStatus.visibility = View.GONE
            return
        }
        val aText = "A ${formatAudioPosition(abStartMs)}"
        val bText = if (abRepeatState == 2) "B ${formatAudioPosition(abEndMs)}" else "B --:--"
        tvAbStatus.text = "$aText  $bText"
        tvAbStatus.visibility = View.VISIBLE
    }

    private fun formatAudioPosition(positionMs: Int): String {
        val totalSeconds = maxOf(positionMs, 0) / 1000
        return String.format(Locale.US, "%02d:%02d", totalSeconds / 60, totalSeconds % 60)
    }

    private fun clearAbRepeat() {
        abRepeatState = 0
        abStartMs = -1
        abEndMs = -1
        updateAbStatus()
    }

    private fun updateTimeLabel() {
        val mp = mediaPlayer ?: return
        if (!isPlayerPrepared) return
        try {
            val cur = mp.currentPosition / 1000
            val dur = maxOf(mp.duration, 0) / 1000
            tvAudioTime.text =
                String.format(Locale.US, "%02d:%02d / %02d:%02d", cur / 60, cur % 60, dur / 60, dur % 60)
        } catch (_: IllegalStateException) { }
    }

    private fun saveAudioPosition() {
        val mp = mediaPlayer ?: return
        if (!isPlayerPrepared || playerBookUri.isEmpty()) return
        try {
            prefs.edit().putInt("audiopos_$playerBookUri", mp.currentPosition).apply()
        } catch (_: Exception) { }
    }

    private fun releasePlayer(save: Boolean = true) {
        uiHandler.removeCallbacks(progressRunnable)
        if (save) saveAudioPosition()
        clearAbRepeat()
        pausedByTransientLoss = false
        abandonAudioFocus()
        stopKeepAlive()
        val mp = mediaPlayer
        playerBookUri = ""
        mediaPlayer = null          // 먼저 비워서 이전 플레이어의 콜백이 무시되도록 함
        isPlayerPrepared = false
        try { mp?.stop() } catch (_: Exception) { }
        try { mp?.release() } catch (_: Exception) { }
        btnPlayPause.text = "▶"
        setAudioControlsEnabled(false)
        seekBar.progress = 0
        tvAudioTime.text = "오디오 없음"
    }

    // ═════════════ 키보드 단축키 설정 (블루투스/USB 하드웨어 키보드용) ═════════════
    private fun buildKeyMapRows() {
        val btns = ArrayList<TextView>()
        for (i in keyActionLabels.indices) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dpToPx(4f), 0, dpToPx(4f))
            }
            val label = TextView(this).apply {
                text = keyActionLabels[i]
                setTextColor(Color.BLACK)
                textSize = 16f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val keyBtn = TextView(this).apply {
                text = "미지정"
                setTextColor(Color.BLACK)
                textSize = 14f
                gravity = Gravity.CENTER
                minWidth = dpToPx(110f)
                setPadding(dpToPx(8f), 0, dpToPx(8f), 0)
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dpToPx(40f)
                ).apply { setMargins(dpToPx(6f), 0, dpToPx(6f), 0) }
                setOnClickListener {
                    capturingKeyIndex = if (capturingKeyIndex == i) -1 else i
                    updateKeyMapButtons()
                }
            }
            val clearBtn = TextView(this).apply {
                text = "✕"
                setTextColor(Color.BLACK)
                textSize = 14f
                gravity = Gravity.CENTER
                background = createBoxDrawable()
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(dpToPx(40f), dpToPx(40f))
                setOnClickListener {
                    tempKeyCodes[i] = 0
                    if (capturingKeyIndex == i) capturingKeyIndex = -1
                    updateKeyMapButtons()
                }
            }
            btns.add(keyBtn)
            row.addView(label)
            row.addView(keyBtn)
            row.addView(clearBtn)
            keyMapContainer.addView(row)
        }
        keyMapBtns = btns.toTypedArray()
        updateKeyMapButtons()
    }

    private fun keyDisplayName(code: Int): String =
        if (code == 0) "미지정" else KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")

    private fun updateKeyMapButtons() {
        if (!::keyMapBtns.isInitialized) return
        for (i in keyMapBtns.indices) {
            val capturing = capturingKeyIndex == i
            keyMapBtns[i].text = if (capturing) "키를 누르세요…" else keyDisplayName(tempKeyCodes[i])
            keyMapBtns[i].background = createBoxDrawable(bold = capturing)
            keyMapBtns[i].setTypeface(null, if (capturing) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }
    }

    private fun assignKey(index: Int, code: Int) {
        // 같은 키가 다른 동작에 이미 지정돼 있으면 그쪽을 해제
        for (i in tempKeyCodes.indices) {
            if (i != index && tempKeyCodes[i] == code) tempKeyCodes[i] = 0
        }
        tempKeyCodes[index] = code
        capturingKeyIndex = -1
        updateKeyMapButtons()
    }

    private fun cancelKeyCapture() {
        capturingKeyIndex = -1
        updateKeyMapButtons()
    }

    /** 하드웨어 키보드 단축키 처리 + 설정 화면의 키 지정(캡처) */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode

        // 1) 키 지정 대기 중: 이번에 눌린 키를 해당 동작에 연결 (모든 키 입력을 가로챔)
        if (capturingKeyIndex >= 0) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (code == KeyEvent.KEYCODE_BACK) cancelKeyCapture() else assignKey(capturingKeyIndex, code)
            }
            return true
        }

        // 2) 설정 화면·검색어 입력 중에는 단축키 비활성 (타이핑과 충돌 방지)
        if (currentScreen == "SETTINGS" || etSearchQuery.hasFocus()) return super.dispatchKeyEvent(event)

        // 3) 지정된 단축키 실행 (꾹 누름 반복 입력은 무시)
        if (code != KeyEvent.KEYCODE_UNKNOWN) {
            val idx = keyCodes.indexOf(code)
            if (idx >= 0) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    when (idx) {
                        0 -> togglePlayPause()
                        1 -> seekBySeconds(-rewindSeconds)
                        2 -> seekBySeconds(forwardSeconds)
                        3 -> toggleAbRepeat()
                    }
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        syncAudioUi()
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(saveRunnable)
        saveCurrentState()
    }

    override fun onDestroy() {
        loadToken++
        restoreToken++
        AudioKeepAliveService.onStopRequested = null
        releasePlayer()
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
