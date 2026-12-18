package com.example.textreader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class MainActivity : AppCompatActivity() {

    // ───────── 뷰 ─────────
    private lateinit var rootLayout: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var browserView: FrameLayout
    private lateinit var lyricsContainer: FrameLayout
    private lateinit var lyricsContentView: ScrollView
    private lateinit var lyricsCopyBar: LinearLayout
    private lateinit var btnLyricsCopy: TextView
    private lateinit var btnLyricsCopyCancel: TextView
    private lateinit var settingsView: LinearLayout
    private lateinit var bottomPlayerContainer: LinearLayout

    // A. 상단 탭바 6개 버튼
    private lateinit var btnTabFolder: TextView
    private lateinit var btnTabPlaylist: TextView
    private lateinit var btnTabLyrics: TextView
    private lateinit var btnAdd: TextView
    private lateinit var btnDelete: TextView
    private lateinit var btnSettings: TextView

    // 리스트
    private lateinit var lvMain: ListView
    private lateinit var tvEmpty: TextView

    // 가사 텍스트 뷰어
    private lateinit var tvLyricsTitle: TextView
    private lateinit var tvLyricsBody: LyricsTextView

    // C. 하단 고정 재생바
    private lateinit var tvNowPlaying: TextView
    private lateinit var viewerBottomBar: LinearLayout
    private lateinit var btnPlayMode: TextView
    private lateinit var btnAbRepeat: TextView
    private lateinit var btnPlayPause: TextView
    private lateinit var btnPrevTrack: TextView
    private lateinit var btnNextTrack: TextView
    private lateinit var btnRewind: TextView
    private lateinit var btnForward: TextView
    private lateinit var tvAbStatus: TextView
    private lateinit var tvAudioTime: TextView
    private lateinit var seekBar: SeekBar

    // D. 설정 화면 뷰 (10개 항목)
    private lateinit var btnSaveSettings: TextView
    private lateinit var etBoxHeight: EditText
    private lateinit var etBtnTextSize: EditText
    private lateinit var etListTextSize: EditText
    private lateinit var etListSpacing: EditText
    private lateinit var etRewindSeconds: EditText
    private lateinit var etForwardSeconds: EditText
    private lateinit var etLyricsTextSize: EditText
    private lateinit var etLyricsLineSpacing: EditText
    private lateinit var etLyricsParagraphSpacing: EditText
    private lateinit var keyMapContainer: LinearLayout
    private lateinit var keyMapBtns: Array<TextView>

    // ───────── 데이터 모델 ─────────
    data class AudioTrack(val uri: String, val name: String, val folderId: String)
    data class FolderItem(val treeUri: String, val name: String, val tracks: MutableList<AudioTrack>)
    data class PlaylistItem(val id: String, var name: String, val trackUris: MutableList<String>)
    enum class DisplayType { FOLDER, PLAYLIST, LYRICS, TRACK, HEADER }
    data class DisplayRow(
        val id: String,
        val title: String,
        val subInfo: String,
        val type: DisplayType,
        val track: AudioTrack? = null
    )

    private val folderList = mutableListOf<FolderItem>()
    private val playlistList = mutableListOf<PlaylistItem>()
    private val displayRows = mutableListOf<DisplayRow>()
    private lateinit var listAdapter: ArrayAdapter<DisplayRow>
    private lateinit var lyricsManager: LyricsManager

    private var currentScreen = "FOLDER"
    private var previousScreenBeforeSettings = "FOLDER"
    private var currentDetailId = ""
    private val selectedIds = mutableSetOf<String>()

    // 가사 현재 상태 & 포맷 캐싱
    private var currentLyricsUri = ""
    private var currentLyricsName = ""
    private var currentLyricsRawText = ""
    private var currentLyricsHasContent = false
    private var lastFormattedLyricsKey = ""

    // ───────── 설정 값 ─────────
    private var boxHeightDp = 40f
    private var btnTextSizeSp = 15f
    private var listTextSizeSp = 17f
    private var listSpacingDp = 12f
    private var rewindSeconds = 10
    private var forwardSeconds = 10
    private var lyricsTextSizeSp = 17f
    private var lyricsLineSpacingDp = 6f
    private var lyricsParagraphSpacingDp = 16f

    // 키보드 단축키 (0=▶, 1=❮ 이전곡, 2=❯ 다음곡, 3=⏮ 뒤로, 4=⏭ 앞으로, 5=⇔ 구간반복)
    private val keyCodes = IntArray(6)
    private val tempKeyCodes = IntArray(6)
    private val keyPrefNames = arrayOf(
        "key_play",
        "key_prev_track",
        "key_next_track",
        "key_rewind",
        "key_forward",
        "key_ab_repeat"
    )
    private val keyActionLabels = arrayOf(
        "▶  재생 / 일시정지",
        "❮  이전 곡",
        "❯  다음 곡",
        "⏮  뒤로 건너뛰기",
        "⏭  앞으로 건너뛰기",
        "⇔   구간 반복"
    )
    private var capturingKeyIndex = -1

    // ───────── 오디오 & 큐(Queue) 상태 ─────────
    private val PLAY_MODE_SHUFFLE = 0       // ✱ 랜덤 재생 (기본)
    private val PLAY_MODE_SEQUENTIAL = 1    // ✦ 순차 재생
    private val PLAY_MODE_REPEAT_ONE = 2    // ꝏ 현재 곡 반복 재생
    private var playMode = PLAY_MODE_SHUFFLE

    private var mediaPlayer: MediaPlayer? = null
    private var isPlayerPrepared = false
    private var activeQueue = mutableListOf<AudioTrack>()
    private var playOrder = mutableListOf<Int>()
    private var orderCursor = -1
    private var playingContextTitle = ""
    private var playingContextId = ""
    private var currentTrackUri = ""
    private var lastKnownPlaybackPosMs = 0
    private var abRepeatState = 0
    private var abStartMs = -1
    private var abEndMs = -1
    private var lastTimeUiUpdate = 0L
    private val uiHandler = Handler(Looper.getMainLooper())
    private var audioFocusRequest: AudioFocusRequest? = null
    private var pausedByTransientLoss = false
    private var askedNotificationPermission = false
    private var isRestoringState = false
    private lateinit var backPressedCallback: OnBackPressedCallback
    private val prefs by lazy { getSharedPreferences("MusicPlayerPrefs", Context.MODE_PRIVATE) }

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        val mp = mediaPlayer
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                try { mp?.setVolume(0.3f, 0.3f) } catch (ex: Exception) { }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                try {
                    if (mp != null && isPlayerPrepared && mp.isPlaying) {
                        mp.pause()
                        pausedByTransientLoss = true
                        btnPlayPause.text = "▶"
                    }
                } catch (ex: Exception) { }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                try {
                    mp?.setVolume(1f, 1f)
                    if (pausedByTransientLoss && mp != null && isPlayerPrepared) {
                        mp.start()
                        btnPlayPause.text = "❚❚"
                        startProgressUpdater()
                    }
                } catch (ex: Exception) { }
                pausedByTransientLoss = false
            }
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> }

    private val progressRunnable = object : Runnable {
        override fun run() {
            val mp = mediaPlayer ?: return
            if (!isPlayerPrepared) return
            try {
                if (!mp.isPlaying) return
                val position = mp.currentPosition
                lastKnownPlaybackPosMs = position
                val now = System.currentTimeMillis()
                if (abRepeatState == 2 && abEndMs > abStartMs && position >= abEndMs) {
                    mp.seekTo(abStartMs)
                    lastKnownPlaybackPosMs = abStartMs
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
            } catch (ex: Exception) {
                return
            }
            uiHandler.postDelayed(this, if (abRepeatState == 2) 100L else 500L)
        }
    }

    // A. 폴더 지정 (최하위 폴더 지정 시 해당 폴더 내 오디오 파일 스캔)
    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        treeUri?.let {
            try {
                contentResolver.takePersistableUriPermission(
                    it, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (ex: Exception) { }
            val treeStr = it.toString()
            if (folderList.any { f -> f.treeUri == treeStr }) {
                return@let
            }
            addFolderFromTreeUri(it)
        }
    }

    // 가사(.txt) 파일 선택기
    private val lyricsPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            try {
                contentResolver.takePersistableUriPermission(
                    it, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (ex: Exception) { }
            if (lyricsManager.addFromUri(it, prefs)) {
                if (currentScreen == "LYRICS") refreshBrowserList()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        lyricsManager = LyricsManager(this)
        setupSystemBars()
        bindViews()
        buildKeyMapRows()
        setupImeInsets()
        applyButtonBorders()
        loadSavedPreferences()
        applyAllSizes()
        setupListView()
        setupListeners()
        setupBackNavigation()
        setupAudioControls()
        fillSettingsInputs()
        updatePlayModeUI()
        tvNowPlaying.isSelected = true
        restoreRuntimeState()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyAllSizes()
        ViewCompat.requestApplyInsets(rootLayout)
    }

    // ───────── 스타일 ─────────
    private fun createBoxDrawable(bold: Boolean = false): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.WHITE)
            setStroke(dpToPx(if (bold) 3f else 1.5f), Color.BLACK)
            cornerRadius = dpToPx(8f).toFloat()
        }
    }

    private fun applyButtonBorders() {
        val boxViews = listOf<View>(
            btnTabFolder, btnTabPlaylist, btnTabLyrics, btnAdd, btnDelete, btnSettings,
            btnSaveSettings, btnLyricsCopy, btnLyricsCopyCancel,
            etBoxHeight, etBtnTextSize, etListTextSize, etListSpacing,
            etRewindSeconds, etForwardSeconds,
            etLyricsTextSize, etLyricsLineSpacing, etLyricsParagraphSpacing
        )
        for (v in boxViews) {
            v.background = createBoxDrawable()
        }
        lyricsCopyBar.background = createBoxDrawable(bold = true)

        val inputs = listOf(
            etBoxHeight, etBtnTextSize, etListTextSize,
            etListSpacing, etRewindSeconds, etForwardSeconds,
            etLyricsTextSize, etLyricsLineSpacing, etLyricsParagraphSpacing
        )
        for (e in inputs) {
            e.setPadding(dpToPx(10f), 0, dpToPx(10f), 0)
        }
    }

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
        browserView = findViewById(R.id.browserView)
        lyricsContainer = findViewById(R.id.lyricsContainer)
        lyricsContentView = findViewById(R.id.lyricsContentView)
        lyricsCopyBar = findViewById(R.id.lyricsCopyBar)
        btnLyricsCopy = findViewById(R.id.btnLyricsCopy)
        btnLyricsCopyCancel = findViewById(R.id.btnLyricsCopyCancel)
        settingsView = findViewById(R.id.settingsView)
        bottomPlayerContainer = findViewById(R.id.bottomPlayerContainer)

        btnTabFolder = findViewById(R.id.btnTabFolder)
        btnTabPlaylist = findViewById(R.id.btnTabPlaylist)
        btnTabLyrics = findViewById(R.id.btnTabLyrics)
        btnAdd = findViewById(R.id.btnAdd)
        btnDelete = findViewById(R.id.btnDelete)
        btnSettings = findViewById(R.id.btnSettings)

        lvMain = findViewById(R.id.lvMain)
        tvEmpty = findViewById(R.id.tvEmpty)

        tvLyricsTitle = findViewById(R.id.tvLyricsTitle)
        tvLyricsBody = findViewById(R.id.tvLyricsBody)

        tvNowPlaying = findViewById(R.id.tvNowPlaying)
        viewerBottomBar = findViewById(R.id.viewerBottomBar)
        btnPlayMode = findViewById(R.id.btnPlayMode)
        btnAbRepeat = findViewById(R.id.btnAbRepeat)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnPrevTrack = findViewById(R.id.btnPrevTrack)
        btnNextTrack = findViewById(R.id.btnNextTrack)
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
        etRewindSeconds = findViewById(R.id.etRewindSeconds)
        etForwardSeconds = findViewById(R.id.etForwardSeconds)
        etLyricsTextSize = findViewById(R.id.etLyricsTextSize)
        etLyricsLineSpacing = findViewById(R.id.etLyricsLineSpacing)
        etLyricsParagraphSpacing = findViewById(R.id.etLyricsParagraphSpacing)
        keyMapContainer = findViewById(R.id.keyMapContainer)
    }

    // ───────── B. 목록 렌더링 (상세 상단 [ 이름 ] 스크롤 + ○ / ◉ 개별 선택) ─────────
    private fun setupListView() {
        listAdapter = object : ArrayAdapter<DisplayRow>(this, 0, displayRows) {
            override fun getViewTypeCount(): Int = 2

            override fun getItemViewType(position: Int): Int {
                return if (getItem(position)?.type == DisplayType.HEADER) 0 else 1
            }

            override fun isEnabled(position: Int): Boolean {
                return getItem(position)?.type != DisplayType.HEADER
            }

            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val item = getItem(position)!!

                if (item.type == DisplayType.HEADER) {
                    val headerTv = if (convertView is TextView) {
                        convertView
                    } else {
                        TextView(context).apply {
                            setTextColor(Color.BLACK)
                            gravity = Gravity.START or Gravity.CENTER_VERTICAL
                            includeFontPadding = false
                            setTypeface(null, Typeface.BOLD)
                            setBackgroundColor(Color.WHITE)
                        }
                    }
                    headerTv.text = item.title
                    headerTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, listTextSizeSp)
                    headerTv.setPadding(dpToPx(16f), dpToPx(6f), dpToPx(16f), dpToPx(14f))
                    return headerTv
                }

                val rowLayout: LinearLayout
                val tvCheck: TextView
                val tvTitle: TextView
                if (convertView is LinearLayout && convertView.childCount == 2) {
                    rowLayout = convertView
                    tvCheck = rowLayout.getChildAt(0) as TextView
                    tvTitle = rowLayout.getChildAt(1) as TextView
                } else {
                    rowLayout = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setBackgroundColor(Color.WHITE)
                    }
                    tvCheck = TextView(context).apply {
                        setTextColor(Color.BLACK)
                        gravity = Gravity.CENTER
                        includeFontPadding = false
                    }
                    tvTitle = TextView(context).apply {
                        setTextColor(Color.BLACK)
                        gravity = Gravity.CENTER_VERTICAL
                        includeFontPadding = false
                        layoutParams = LinearLayout.LayoutParams(
                            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                        )
                    }
                    rowLayout.addView(tvCheck)
                    rowLayout.addView(tvTitle)
                }

                val checkLeftPx = dpToPx(16f)
                val checkRightPx = dpToPx(8f)
                val padV = dpToPx(listSpacingDp / 2f)

                val isSelected = selectedIds.contains(item.id)
                tvCheck.text = if (isSelected) "◉" else "○"
                tvCheck.setTextSize(TypedValue.COMPLEX_UNIT_SP, listTextSizeSp)
                tvCheck.setPadding(checkLeftPx, padV, checkRightPx, padV)
                tvCheck.setOnClickListener {
                    if (!selectedIds.add(item.id)) {
                        selectedIds.remove(item.id)
                    }
                    notifyDataSetChanged()
                }

                val isPlayingThis = item.type == DisplayType.TRACK && item.id == currentTrackUri
                val prefix = if (isPlayingThis) "➤ " else ""
                tvTitle.text = prefix + item.title + item.subInfo
                tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, listTextSizeSp)
                tvTitle.setTypeface(null, if (isPlayingThis) Typeface.BOLD else Typeface.NORMAL)
                tvTitle.setPadding(0, padV, dpToPx(16f), padV)
                tvTitle.setOnClickListener {
                    handleRowTitleClick(item)
                }

                return rowLayout
            }
        }
        lvMain.adapter = listAdapter
    }

    private fun handleRowTitleClick(item: DisplayRow) {
        when (item.type) {
            DisplayType.HEADER -> Unit
            DisplayType.FOLDER -> {
                currentDetailId = item.id
                switchScreen("DETAIL_FOLDER")
            }
            DisplayType.PLAYLIST -> {
                currentDetailId = item.id
                switchScreen("DETAIL_PLAYLIST")
            }
            DisplayType.LYRICS -> {
                openLyricsViewer(item.id, item.title)
            }
            DisplayType.TRACK -> {
                val tracksInCurrentView = displayRows.mapNotNull { it.track }
                val clickedIndex = tracksInCurrentView.indexOfFirst { it.uri == item.id }
                if (clickedIndex >= 0) {
                    val contextTitle = when (currentScreen) {
                        "DETAIL_FOLDER" -> folderList.find { it.treeUri == currentDetailId }?.name ?: "폴더"
                        "DETAIL_PLAYLIST" -> playlistList.find { it.id == currentDetailId }?.name ?: "선곡"
                        else -> "목록"
                    }
                    val contextId = if (currentScreen == "DETAIL_FOLDER" || currentScreen == "DETAIL_PLAYLIST") {
                        currentDetailId
                    } else ""
                    startQueuePlayback(tracksInCurrentView, clickedIndex, contextTitle, contextId)
                }
            }
        }
    }

    private fun openLyricsViewer(uriStr: String, fileName: String, restoreScrollY: Int = 0) {
        tvLyricsBody.clearSelection()
        currentLyricsUri = uriStr
        currentLyricsName = fileName
        tvLyricsTitle.text = "[ $fileName ]"
        currentLyricsRawText = ""
        currentLyricsHasContent = false
        lastFormattedLyricsKey = ""
        tvLyricsBody.text = "불러오는 중..."
        switchScreen("LYRICS_VIEW")
        lyricsContentView.post { lyricsContentView.scrollTo(0, 0) }
        lyricsManager.readTextAsync(uriStr) { result ->
            if (isFinishing || isDestroyed) return@readTextAsync
            if (currentLyricsUri != uriStr) return@readTextAsync
            result.onSuccess { text ->
                if (text.isEmpty()) {
                    currentLyricsRawText = ""
                    currentLyricsHasContent = false
                    tvLyricsBody.text = "(내용이 없는 빈 파일입니다.)"
                } else {
                    currentLyricsRawText = text
                    currentLyricsHasContent = true
                    renderCurrentLyricsBody()
                    if (restoreScrollY > 0) {
                        lyricsContentView.post { lyricsContentView.scrollTo(0, restoreScrollY) }
                    }
                }
            }.onFailure {
                currentLyricsRawText = ""
                currentLyricsHasContent = false
                tvLyricsBody.text = "파일을 읽을 수 없습니다.\n(파일이 이동되었거나 접근 권한이 만료되었을 수 있습니다.)"
            }
        }
    }

    private fun renderCurrentLyricsBody() {
        tvLyricsBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, lyricsTextSizeSp)
        tvLyricsBody.setLineSpacing(dpToPx(lyricsLineSpacingDp).toFloat(), 1.0f)
        if (currentLyricsHasContent) {
            val gapPx = dpToPx(lyricsParagraphSpacingDp)
            val key = "${currentLyricsUri}_${gapPx}_${currentLyricsRawText.length}"
            if (key != lastFormattedLyricsKey) {
                lastFormattedLyricsKey = key
                tvLyricsBody.text = lyricsManager.formatLyricsText(currentLyricsRawText, gapPx)
            }
        }
    }

    private fun switchScreen(screen: String) {
        currentScreen = screen
        selectedIds.clear()
        val isSettings = screen == "SETTINGS"
        val isLyricsView = screen == "LYRICS_VIEW"
        if (!isLyricsView) {
            tvLyricsBody.clearSelection()
        }
        browserView.visibility = if (!isSettings && !isLyricsView) View.VISIBLE else View.GONE
        lyricsContainer.visibility = if (isLyricsView) View.VISIBLE else View.GONE
        settingsView.visibility = if (isSettings) View.VISIBLE else View.GONE

        val folderActive = screen == "FOLDER" || screen == "DETAIL_FOLDER"
        val playlistActive = screen == "PLAYLIST" || screen == "DETAIL_PLAYLIST"
        val lyricsActive = screen == "LYRICS" || screen == "LYRICS_VIEW"
        val settingsActive = screen == "SETTINGS"

        updateTopTabStyle(btnTabFolder, folderActive)
        updateTopTabStyle(btnTabPlaylist, playlistActive)
        updateTopTabStyle(btnTabLyrics, lyricsActive)
        updateTopTabStyle(btnAdd, false)
        updateTopTabStyle(btnDelete, false)
        updateTopTabStyle(btnSettings, settingsActive)

        if (!isSettings && !isLyricsView) {
            refreshBrowserList()
        }
        if (!isRestoringState) {
            saveRuntimeState()
        }
    }

    private fun updateTopTabStyle(btn: TextView, selected: Boolean) {
        btn.background = createBoxDrawable(bold = selected)
        btn.setTextColor(Color.BLACK)
        btn.setTypeface(null, Typeface.BOLD)
    }

    private fun refreshBrowserList() {
        displayRows.clear()
        when (currentScreen) {
            "FOLDER" -> {
                for (f in folderList) {
                    displayRows.add(
                        DisplayRow(
                            id = f.treeUri,
                            title = f.name,
                            subInfo = " (" + f.tracks.size + "곡)",
                            type = DisplayType.FOLDER
                        )
                    )
                }
                tvEmpty.text = "상단 '추가' 버튼을 눌러 폴더를 지정하세요."
            }
            "PLAYLIST" -> {
                for (p in playlistList) {
                    displayRows.add(
                        DisplayRow(
                            id = p.id,
                            title = p.name,
                            subInfo = " (" + p.trackUris.size + "곡)",
                            type = DisplayType.PLAYLIST
                        )
                    )
                }
                tvEmpty.text = "상단 '추가' 버튼을 눌러 새 선곡을 만드세요."
            }
            "LYRICS" -> {
                for (l in lyricsManager.lyricsList) {
                    displayRows.add(
                        DisplayRow(
                            id = l.uri,
                            title = l.name,
                            subInfo = "",
                            type = DisplayType.LYRICS
                        )
                    )
                }
                tvEmpty.text = "상단 '추가' 버튼을 눌러 텍스트 파일을 등록하세요."
            }
            "DETAIL_FOLDER" -> {
                val folder = folderList.find { it.treeUri == currentDetailId }
                if (folder == null) {
                    switchScreen("FOLDER")
                    return
                }
                displayRows.add(
                    DisplayRow(
                        id = "__HEADER__",
                        title = "[ " + folder.name + " ]",
                        subInfo = "",
                        type = DisplayType.HEADER
                    )
                )
                for (t in folder.tracks) {
                    displayRows.add(
                        DisplayRow(
                            id = t.uri,
                            title = t.name,
                            subInfo = "",
                            type = DisplayType.TRACK,
                            track = t
                        )
                    )
                }
                tvEmpty.text = "이 폴더에 재생 가능한 오디오 파일이 없습니다."
            }
            "DETAIL_PLAYLIST" -> {
                val playlist = playlistList.find { it.id == currentDetailId }
                if (playlist == null) {
                    switchScreen("PLAYLIST")
                    return
                }
                displayRows.add(
                    DisplayRow(
                        id = "__HEADER__",
                        title = "[ " + playlist.name + " ]",
                        subInfo = "",
                        type = DisplayType.HEADER
                    )
                )
                val trackMap = getAllTracksMap()
                for (u in playlist.trackUris) {
                    val t = trackMap[u] ?: continue
                    displayRows.add(
                        DisplayRow(
                            id = t.uri,
                            title = t.name,
                            subInfo = "",
                            type = DisplayType.TRACK,
                            track = t
                        )
                    )
                }
                tvEmpty.text = "폴더에서 곡을 선택(○)한 뒤 [추가]를 눌러 곡을 담으세요."
            }
        }
        listAdapter.notifyDataSetChanged()
        val hasContent = displayRows.any { it.type != DisplayType.HEADER }
        tvEmpty.visibility = if (hasContent) View.GONE else View.VISIBLE
    }

    private fun getAllTracksMap(): Map<String, AudioTrack> {
        val map = LinkedHashMap<String, AudioTrack>()
        for (f in folderList) {
            for (t in f.tracks) {
                map[t.uri] = t
            }
        }
        return map
    }

    // ───────── A. 상단 탭바 [폴더] [선곡] [가사] [추가] [삭제] [설정] ─────────
    private fun setupListeners() {
        btnTabFolder.setOnClickListener {
            switchScreen("FOLDER")
        }
        btnTabPlaylist.setOnClickListener {
            switchScreen("PLAYLIST")
        }
        btnTabLyrics.setOnClickListener {
            switchScreen("LYRICS")
        }
        btnAdd.setOnClickListener {
            when (currentScreen) {
                "FOLDER" -> folderPickerLauncher.launch(null)
                "PLAYLIST" -> showCreatePlaylistDialog()
                "LYRICS" -> lyricsPickerLauncher.launch(arrayOf("text/plain", "text/*"))
                "DETAIL_FOLDER" -> handleAddSelectedTracksToPlaylist()
                "DETAIL_PLAYLIST" -> showMessageDialog(
                    "선곡 추가 안내",
                    "폴더 목록에서 곡을 선택(○)한 뒤 상단 [추가] 버튼을 눌러 선곡에 담으세요."
                )
                "LYRICS_VIEW" -> { }
                else -> switchScreen("FOLDER")
            }
        }
        btnDelete.setOnClickListener {
            if (currentScreen == "SETTINGS" || currentScreen == "LYRICS_VIEW") return@setOnClickListener
            if (selectedIds.isEmpty()) return@setOnClickListener
            handleDeleteSelected()
        }
        btnSettings.setOnClickListener {
            if (currentScreen != "SETTINGS") {
                previousScreenBeforeSettings = currentScreen
            }
            fillSettingsInputs()
            switchScreen("SETTINGS")
        }
        btnSaveSettings.setOnClickListener { saveSettings() }

        tvLyricsBody.onSelectionChanged = { hasSel ->
            lyricsCopyBar.visibility = if (hasSel) View.VISIBLE else View.GONE
        }
        btnLyricsCopy.setOnClickListener {
            val selectedText = tvLyricsBody.getSelectedText()
            if (selectedText.isNotEmpty()) {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("lyrics", selectedText))
            }
            tvLyricsBody.clearSelection()
        }
        btnLyricsCopyCancel.setOnClickListener {
            tvLyricsBody.clearSelection()
        }
    }

    private fun setupBackNavigation() {
        backPressedCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when (currentScreen) {
                    "DETAIL_FOLDER" -> switchScreen("FOLDER")
                    "DETAIL_PLAYLIST" -> switchScreen("PLAYLIST")
                    "LYRICS_VIEW" -> {
                        if (tvLyricsBody.hasBracketSelection()) {
                            tvLyricsBody.clearSelection()
                        } else {
                            switchScreen("LYRICS")
                        }
                    }
                    "SETTINGS" -> switchScreen(previousScreenBeforeSettings)
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, backPressedCallback)
    }

    // ───────── 폴더 스캔 & 추가 ─────────
    private fun addFolderFromTreeUri(treeUri: Uri) {
        Thread {
            val docFile = DocumentFile.fromTreeUri(this, treeUri)
            val folderName = docFile?.name ?: "알 수 없는 폴더"
            val treeStr = treeUri.toString()
            val tracks = mutableListOf<AudioTrack>()
            val audioExtensions = setOf("mp3", "m4a", "wav", "flac", "ogg", "aac", "wma", "opus")
            val children = docFile?.listFiles() ?: emptyArray()
            for (file in children) {
                if (!file.isFile) continue
                val name = file.name ?: continue
                val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                val mime = file.type ?: ""
                if (mime.startsWith("audio/") || ext in audioExtensions) {
                    tracks.add(AudioTrack(file.uri.toString(), name, treeStr))
                }
            }
            tracks.sortBy { it.name.lowercase(Locale.ROOT) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                folderList.add(FolderItem(treeStr, folderName, tracks))
                saveData()
                if (currentScreen == "FOLDER") refreshBrowserList()
            }
        }.start()
    }

    private fun handleDeleteSelected() {
        when (currentScreen) {
            "FOLDER" -> {
                val targets = selectedIds.toSet()
                for (u in targets) {
                    try {
                        contentResolver.releasePersistableUriPermission(
                            Uri.parse(u), Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    } catch (ex: Exception) { }
                }
                folderList.removeAll { it.treeUri in targets }
                val validUris = getAllTracksMap().keys
                for (p in playlistList) {
                    p.trackUris.retainAll(validUris)
                }
                pruneQueueByValidUris(validUris)
                saveData()
                selectedIds.clear()
                refreshBrowserList()
            }
            "PLAYLIST" -> {
                val targets = selectedIds.toSet()
                playlistList.removeAll { it.id in targets }
                saveData()
                selectedIds.clear()
                refreshBrowserList()
            }
            "LYRICS" -> {
                val targets = selectedIds.toSet()
                lyricsManager.deleteByUris(targets, prefs)
                if (currentLyricsUri in targets) {
                    currentLyricsUri = ""
                    currentLyricsName = ""
                    currentLyricsRawText = ""
                    currentLyricsHasContent = false
                }
                selectedIds.clear()
                refreshBrowserList()
            }
            "DETAIL_FOLDER" -> {
                val folder = folderList.find { it.treeUri == currentDetailId } ?: return
                val targets = selectedIds.toSet()
                folder.tracks.removeAll { it.uri in targets }
                val validUris = getAllTracksMap().keys
                for (p in playlistList) {
                    p.trackUris.retainAll(validUris)
                }
                pruneQueueByValidUris(validUris)
                saveData()
                selectedIds.clear()
                refreshBrowserList()
            }
            "DETAIL_PLAYLIST" -> {
                val playlist = playlistList.find { it.id == currentDetailId } ?: return
                val targets = selectedIds.toSet()
                playlist.trackUris.removeAll { it in targets }
                if (playingContextId == playlist.id) {
                    pruneQueueByRemovedUris(targets)
                }
                saveData()
                selectedIds.clear()
                refreshBrowserList()
            }
        }
        saveRuntimeState()
    }

    private fun pruneQueueByValidUris(validUris: Set<String>) {
        val removed = activeQueue.filter { it.uri !in validUris }.map { it.uri }.toSet()
        if (removed.isNotEmpty()) {
            pruneQueueByRemovedUris(removed)
        }
    }

    private fun pruneQueueByRemovedUris(removedUris: Set<String>) {
        if (activeQueue.isEmpty()) return
        val wasPlayingUri = currentTrackUri
        activeQueue.removeAll { it.uri in removedUris }
        if (activeQueue.isEmpty()) {
            playOrder.clear()
            orderCursor = -1
            releasePlayer(keepUiTitle = false, clearQueue = true)
            return
        }
        if (wasPlayingUri.isNotEmpty() && wasPlayingUri in removedUris) {
            releasePlayer(keepUiTitle = false, clearQueue = false)
            rebuildPlayOrder(keepCurrentTrack = false)
        } else {
            val currentIdx = activeQueue.indexOfFirst { it.uri == wasPlayingUri }
            playOrder.clear()
            if (currentIdx >= 0) {
                if (playMode == PLAY_MODE_SHUFFLE) {
                    val others = activeQueue.indices.filter { it != currentIdx }.shuffled()
                    playOrder.add(currentIdx)
                    playOrder.addAll(others)
                    orderCursor = 0
                } else {
                    for (i in activeQueue.indices) playOrder.add(i)
                    orderCursor = currentIdx
                }
            } else {
                rebuildPlayOrder(keepCurrentTrack = false)
            }
        }
        setAudioControlsEnabled(isPlayerPrepared)
    }

    // ───────── 흑백/투명 바탕 공통 팝업창 & 선곡 추가 로직 ─────────
    private fun showStyledPopup(
        titleText: String,
        bodyView: View,
        buttons: List<Pair<String, (AlertDialog) -> Unit>>,
        showKeyboard: Boolean = false
    ): AlertDialog {
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = createBoxDrawable(bold = true)
            setPadding(dpToPx(18f), dpToPx(16f), dpToPx(18f), dpToPx(16f))
        }

        val tvTitle = TextView(this).apply {
            text = titleText
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, maxOf(15f, listTextSizeSp))
            setTypeface(null, Typeface.BOLD)
            includeFontPadding = false
            setPadding(0, 0, 0, dpToPx(12f))
        }
        outer.addView(tvTitle)

        val divider = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(1.5f)
            ).apply { bottomMargin = dpToPx(14f) }
            setBackgroundColor(Color.BLACK)
        }
        outer.addView(divider)

        outer.addView(bodyView)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dpToPx(16f), 0, 0)
        }

        val dialog = AlertDialog.Builder(this)
            .setView(outer)
            .create()

        for (idx in buttons.indices) {
            val (label, onClick) = buttons[idx]
            val btn = TextView(this).apply {
                text = label
                setTextColor(Color.BLACK)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, btnTextSizeSp)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                includeFontPadding = false
                background = createBoxDrawable()
                minWidth = dpToPx(72f)
                setPadding(dpToPx(16f), 0, dpToPx(16f), 0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dpToPx(boxHeightDp)
                ).apply {
                    if (idx > 0) marginStart = dpToPx(8f)
                }
                setOnClickListener { onClick(dialog) }
            }
            btnRow.addView(btn)
        }
        outer.addView(btnRow)

        dialog.window?.let { w ->
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setDimAmount(0f)
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            if (showKeyboard) {
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
            }
        }
        dialog.show()
        return dialog
    }

    private fun showMessageDialog(title: String, message: String) {
        val tvMsg = TextView(this).apply {
            text = message
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, listTextSizeSp)
            includeFontPadding = false
        }
        showStyledPopup(
            titleText = title,
            bodyView = tvMsg,
            buttons = listOf("확인" to { d -> d.dismiss() })
        )
    }

    private fun showCreatePlaylistDialog(tracksToAddOnCreate: List<String> = emptyList()) {
        val input = EditText(this).apply {
            hint = "새 선곡 이름 입력"
            setTextColor(Color.BLACK)
            setHintTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, listTextSizeSp)
            highlightColor = Color.TRANSPARENT
            background = createBoxDrawable()
            setPadding(dpToPx(12f), dpToPx(10f), dpToPx(12f), dpToPx(10f))
            isSingleLine = true
        }
        showStyledPopup(
            titleText = "선곡 만들기",
            bodyView = input,
            buttons = listOf(
                "취소" to { d -> d.dismiss() },
                "생성" to { d ->
                    val name = input.text.toString().trim()
                    if (name.isEmpty()) return@to
                    val newId = "pl" + System.currentTimeMillis()
                    val uris = mutableListOf<String>()
                    for (u in tracksToAddOnCreate) {
                        if (u !in uris) uris.add(u)
                    }
                    playlistList.add(PlaylistItem(newId, name, uris))
                    saveData()
                    if (tracksToAddOnCreate.isNotEmpty()) {
                        selectedIds.clear()
                    }
                    if (currentScreen == "PLAYLIST" || currentScreen == "DETAIL_FOLDER") {
                        refreshBrowserList()
                    }
                    d.dismiss()
                }
            ),
            showKeyboard = true
        )
        input.requestFocus()
    }

    private fun handleAddSelectedTracksToPlaylist() {
        val selectedTrackUris = displayRows
            .filter { it.type == DisplayType.TRACK && it.id in selectedIds }
            .map { it.id }

        if (selectedTrackUris.isEmpty()) {
            showMessageDialog("선곡 추가", "먼저 선곡에 추가할 곡을 선택(○)하세요.")
            return
        }

        if (playlistList.isEmpty()) {
            val tvMsg = TextView(this).apply {
                text = "등록된 선곡 폴더가 없습니다.\n먼저 선곡 폴더를 생성해 주세요."
                setTextColor(Color.BLACK)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, listTextSizeSp)
                includeFontPadding = false
            }
            showStyledPopup(
                titleText = "선곡 없음",
                bodyView = tvMsg,
                buttons = listOf(
                    "취소" to { d -> d.dismiss() },
                    "선곡 만들기" to { d ->
                        d.dismiss()
                        showCreatePlaylistDialog(selectedTrackUris)
                    }
                )
            )
            return
        }

        showSelectPlaylistForTracksDialog(selectedTrackUris)
    }

    private fun showSelectPlaylistForTracksDialog(trackUris: List<String>) {
        val listLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val scroll = ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(listLayout)
        }
        val dialog = showStyledPopup(
            titleText = "선곡 폴더 선택 (${trackUris.size}곡)",
            bodyView = scroll,
            buttons = listOf("취소" to { d -> d.dismiss() })
        )

        val maxScrollHeight = (resources.displayMetrics.heightPixels * 0.45f).toInt()
        scroll.post {
            if (scroll.height > maxScrollHeight) {
                val lp = scroll.layoutParams
                lp.height = maxScrollHeight
                scroll.layoutParams = lp
            }
        }

        for (i in playlistList.indices) {
            val playlist = playlistList[i]
            val rowBtn = TextView(this).apply {
                text = playlist.name + " (" + playlist.trackUris.size + "곡)"
                setTextColor(Color.BLACK)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, listTextSizeSp)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                includeFontPadding = false
                background = createBoxDrawable()
                setPadding(dpToPx(14f), dpToPx(10f), dpToPx(14f), dpToPx(10f))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (i > 0) topMargin = dpToPx(8f)
                }
                setOnClickListener {
                    for (u in trackUris) {
                        if (u !in playlist.trackUris) {
                            playlist.trackUris.add(u)
                        }
                    }
                    saveData()
                    selectedIds.clear()
                    listAdapter.notifyDataSetChanged()
                    dialog.dismiss()
                }
            }
            listLayout.addView(rowBtn)
        }
    }

    // ───────── C. 하단 고정 재생바 & 큐(랜덤 ✱ / 순차 ✦ / 한곡반복 ꝏ) 재생 ─────────
    private fun setupAudioControls() {
        btnPlayMode.setOnClickListener {
            playMode = (playMode + 1) % 3
            prefs.edit().putInt("play_mode", playMode).apply()
            rebuildPlayOrder(keepCurrentTrack = true)
            updatePlayModeUI()
            saveRuntimeState()
        }
        btnAbRepeat.setOnClickListener { toggleAbRepeat() }
        btnPlayPause.setOnClickListener { togglePlayPause() }
        btnPrevTrack.setOnClickListener { playPreviousTrackInQueue() }
        btnNextTrack.setOnClickListener { playNextTrackInQueue() }
        btnRewind.setOnClickListener { seekBySeconds(-rewindSeconds) }
        btnForward.setOnClickListener { seekBySeconds(forwardSeconds) }
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && isPlayerPrepared) {
                    try {
                        mediaPlayer?.seekTo(progress)
                        lastKnownPlaybackPosMs = progress
                    } catch (ex: Exception) { }
                    updateTimeLabel()
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        setAudioControlsEnabled(false)
    }

    private fun updatePlayModeUI() {
        btnPlayMode.text = when (playMode) {
            PLAY_MODE_SHUFFLE -> "✱"
            PLAY_MODE_SEQUENTIAL -> "✦"
            else -> "ꝏ"
        }
        btnPlayMode.setTextColor(Color.BLACK)
        btnPlayMode.setTypeface(null, Typeface.BOLD)
    }

    private fun startQueuePlayback(
        tracks: List<AudioTrack>,
        startIndex: Int,
        contextTitle: String,
        contextId: String = ""
    ) {
        if (tracks.isEmpty()) return
        activeQueue.clear()
        activeQueue.addAll(tracks)
        playingContextTitle = contextTitle
        playingContextId = contextId
        val safeStart = startIndex.coerceIn(0, activeQueue.size - 1)
        playOrder.clear()
        if (playMode == PLAY_MODE_SHUFFLE) {
            val others = activeQueue.indices.filter { it != safeStart }.shuffled().toMutableList()
            playOrder.add(safeStart)
            playOrder.addAll(others)
            orderCursor = 0
        } else {
            for (i in activeQueue.indices) playOrder.add(i)
            orderCursor = safeStart
        }
        playTrackAtCurrentCursor()
    }

    private fun rebuildPlayOrder(keepCurrentTrack: Boolean) {
        if (activeQueue.isEmpty()) return
        val currentQueueIdx = if (keepCurrentTrack && orderCursor in playOrder.indices) {
            playOrder[orderCursor]
        } else {
            0
        }
        playOrder.clear()
        if (playMode == PLAY_MODE_SHUFFLE) {
            val others = activeQueue.indices.filter { it != currentQueueIdx }.shuffled()
            playOrder.add(currentQueueIdx)
            playOrder.addAll(others)
            orderCursor = 0
        } else {
            for (i in activeQueue.indices) playOrder.add(i)
            orderCursor = currentQueueIdx.coerceIn(0, playOrder.size - 1)
        }
    }

    private fun playTrackAtCurrentCursor(
        autoPlay: Boolean = true,
        restorePosMs: Int = 0,
        restoreAbState: Int = 0,
        restoreAbStart: Int = -1,
        restoreAbEnd: Int = -1
    ) {
        if (playOrder.isEmpty() || orderCursor !in playOrder.indices) return
        val track = activeQueue[playOrder[orderCursor]]
        currentTrackUri = track.uri
        lastKnownPlaybackPosMs = restorePosMs
        tvNowPlaying.text = track.name
        listAdapter.notifyDataSetChanged()
        prepareAndPlayTrack(track, autoPlay, restorePosMs, restoreAbState, restoreAbStart, restoreAbEnd)
        if (!isRestoringState) {
            saveRuntimeState()
        }
    }

    private fun playPreviousTrackInQueue() {
        if (playOrder.isEmpty()) return
        if (orderCursor - 1 >= 0) {
            orderCursor--
        } else {
            orderCursor = playOrder.size - 1
        }
        playTrackAtCurrentCursor()
    }

    private fun playNextTrackInQueue() {
        if (playOrder.isEmpty()) return
        if (orderCursor + 1 < playOrder.size) {
            orderCursor++
            playTrackAtCurrentCursor()
        } else {
            if (playMode == PLAY_MODE_SHUFFLE) {
                val lastIdx = playOrder[orderCursor]
                val nextOrder = activeQueue.indices.shuffled().toMutableList()
                if (nextOrder.size > 1 && nextOrder[0] == lastIdx) {
                    val tmp = nextOrder[0]
                    nextOrder[0] = nextOrder[1]
                    nextOrder[1] = tmp
                }
                playOrder.clear()
                playOrder.addAll(nextOrder)
            }
            orderCursor = 0
            playTrackAtCurrentCursor()
        }
    }

    private fun setAudioControlsEnabled(trackReady: Boolean) {
        val hasQueue = activeQueue.isNotEmpty() && playOrder.isNotEmpty()
        for (b in listOf(btnAbRepeat, btnPlayPause, btnRewind, btnForward)) {
            b.isEnabled = trackReady
            b.setTextColor(Color.BLACK)
            b.alpha = 1f
        }
        for (b in listOf(btnPrevTrack, btnNextTrack)) {
            b.isEnabled = trackReady || hasQueue
            b.setTextColor(Color.BLACK)
            b.alpha = 1f
        }
        btnPlayMode.setTextColor(Color.BLACK)
        btnPlayMode.alpha = 1f
        seekBar.isEnabled = trackReady
    }

    private fun prepareAndPlayTrack(
        track: AudioTrack,
        autoPlay: Boolean = true,
        restorePosMs: Int = 0,
        restoreAbState: Int = 0,
        restoreAbStart: Int = -1,
        restoreAbEnd: Int = -1
    ) {
        releasePlayer(keepUiTitle = true, clearQueue = false)
        tvAudioTime.text = "준비 중..."
        try {
            val newPlayer = MediaPlayer()
            newPlayer.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            if (checkSelfPermission(android.Manifest.permission.WAKE_LOCK) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                newPlayer.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            }
            newPlayer.setDataSource(applicationContext, Uri.parse(track.uri))
            newPlayer.setOnPreparedListener { mp ->
                if (mp !== mediaPlayer) return@setOnPreparedListener
                isPlayerPrepared = true
                setAudioControlsEnabled(true)
                val dur = maxOf(mp.duration, 0)
                seekBar.max = dur
                val safeRestorePos = if (restorePosMs in 1 until dur) restorePosMs else 0
                if (safeRestorePos > 0) {
                    try { mp.seekTo(safeRestorePos) } catch (ex: Exception) { }
                }
                lastKnownPlaybackPosMs = safeRestorePos
                seekBar.progress = safeRestorePos

                if (restoreAbState == 2 && restoreAbStart >= 0 && restoreAbEnd > restoreAbStart && restoreAbEnd <= dur) {
                    abRepeatState = 2
                    abStartMs = restoreAbStart
                    abEndMs = restoreAbEnd
                    updateAbStatus()
                }

                if (autoPlay) {
                    requestAudioFocus()
                    mp.start()
                    btnPlayPause.text = "❚❚"
                    startProgressUpdater()
                    startKeepAlive()
                } else {
                    btnPlayPause.text = "▶"
                }
                updateTimeLabel()
            }
            newPlayer.setOnCompletionListener { completed ->
                if (completed !== mediaPlayer) return@setOnCompletionListener
                if (abRepeatState == 2 && abEndMs > abStartMs) {
                    try {
                        completed.seekTo(abStartMs)
                        completed.start()
                        lastKnownPlaybackPosMs = abStartMs
                        btnPlayPause.text = "❚❚"
                        startProgressUpdater()
                    } catch (ex: IllegalStateException) {
                        btnPlayPause.text = "▶"
                        abandonAudioFocus()
                    }
                } else if (playMode == PLAY_MODE_REPEAT_ONE) {
                    try {
                        completed.seekTo(0)
                        completed.start()
                        lastKnownPlaybackPosMs = 0
                        seekBar.progress = 0
                        updateTimeLabel()
                        btnPlayPause.text = "❚❚"
                        startProgressUpdater()
                    } catch (ex: IllegalStateException) {
                        playTrackAtCurrentCursor()
                    }
                } else {
                    playNextTrackInQueue()
                }
            }
            newPlayer.setOnErrorListener { mp, what, extra ->
                if (mp === mediaPlayer) {
                    releasePlayer(keepUiTitle = true, clearQueue = false)
                    tvAudioTime.text = "재생 오류"
                }
                true
            }
            mediaPlayer = newPlayer
            newPlayer.prepareAsync()
        } catch (e: Exception) {
            releasePlayer(keepUiTitle = true, clearQueue = false)
            tvAudioTime.text = "재생 불가"
        }
    }

    private fun togglePlayPause() {
        val mp = mediaPlayer
        if (mp == null || !isPlayerPrepared) {
            if (activeQueue.isNotEmpty() && orderCursor in playOrder.indices) {
                playTrackAtCurrentCursor(autoPlay = true, restorePosMs = lastKnownPlaybackPosMs)
            }
            return
        }
        try {
            if (mp.isPlaying) {
                mp.pause()
                lastKnownPlaybackPosMs = mp.currentPosition
                btnPlayPause.text = "▶"
                pausedByTransientLoss = false
                abandonAudioFocus()
                stopKeepAlive()
                saveRuntimeState()
            } else {
                requestAudioFocus()
                mp.start()
                btnPlayPause.text = "❚❚"
                startProgressUpdater()
                startKeepAlive()
            }
        } catch (ex: IllegalStateException) { }
    }

    private fun pausePlayback() {
        val mp = mediaPlayer ?: return
        if (!isPlayerPrepared) return
        try {
            if (mp.isPlaying) {
                lastKnownPlaybackPosMs = mp.currentPosition
                mp.pause()
            }
        } catch (ex: IllegalStateException) { }
        btnPlayPause.text = "▶"
        pausedByTransientLoss = false
        abandonAudioFocus()
        stopKeepAlive()
        saveRuntimeState()
    }

    private fun startKeepAlive() {
        if (Build.VERSION.SDK_INT >= 33 && !askedNotificationPermission &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            askedNotificationPermission = true
            try { notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS) } catch (ex: Exception) { }
        }
        AudioKeepAliveService.onStopRequested = { pausePlayback() }
        try { AudioKeepAliveService.start(this) } catch (ex: Exception) { }
    }

    private fun stopKeepAlive() {
        try { AudioKeepAliveService.stop(this) } catch (ex: Exception) { }
    }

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
        } catch (ex: IllegalStateException) { }
    }

    private fun requestAudioFocus() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val req = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(audioFocusListener)
                .build()
                .also { audioFocusRequest = it }
            am.requestAudioFocus(req)
        } catch (ex: Exception) { }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val req = audioFocusRequest ?: return
        try {
            (getSystemService(Context.AUDIO_SERVICE) as AudioManager).abandonAudioFocusRequest(req)
        } catch (ex: Exception) { }
    }

    private fun seekBySeconds(deltaSec: Int) {
        val mp = mediaPlayer ?: return
        if (!isPlayerPrepared) return
        try {
            val dur = mp.duration
            if (dur <= 0) return
            val target = (mp.currentPosition + deltaSec * 1000).coerceIn(0, dur)
            mp.seekTo(target)
            lastKnownPlaybackPosMs = target
            seekBar.progress = target
            updateTimeLabel()
        } catch (ex: IllegalStateException) { }
    }

    private fun startProgressUpdater() {
        uiHandler.removeCallbacks(progressRunnable)
        uiHandler.post(progressRunnable)
    }

    // ⇔ A-B 구간 반복
    private fun toggleAbRepeat() {
        val mp = mediaPlayer
        if (!isPlayerPrepared || mp == null) return
        try {
            when (abRepeatState) {
                0 -> {
                    abStartMs = mp.currentPosition.coerceIn(0, maxOf(mp.duration, 0))
                    abEndMs = -1
                    abRepeatState = 1
                    updateAbStatus()
                }
                1 -> {
                    val candidateEnd = mp.currentPosition.coerceIn(0, maxOf(mp.duration, 0))
                    if (candidateEnd <= abStartMs) return
                    abEndMs = candidateEnd
                    abRepeatState = 2
                    updateAbStatus()
                    mp.seekTo(abStartMs)
                    lastKnownPlaybackPosMs = abStartMs
                    seekBar.progress = abStartMs
                    updateTimeLabel()
                    if (mp.isPlaying) startProgressUpdater()
                }
                else -> {
                    clearAbRepeat()
                }
            }
            saveRuntimeState()
        } catch (ex: IllegalStateException) { }
    }

    private fun updateAbStatus() {
        if (abRepeatState == 0) {
            tvAbStatus.text = ""
            tvAbStatus.visibility = View.GONE
            return
        }
        val aText = "A " + formatAudioPosition(abStartMs)
        val bText = if (abRepeatState == 2) "B " + formatAudioPosition(abEndMs) else "B --:--"
        tvAbStatus.text = aText + "  " + bText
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
        } catch (ex: IllegalStateException) { }
    }

    private fun releasePlayer(keepUiTitle: Boolean = false, clearQueue: Boolean = true) {
        uiHandler.removeCallbacks(progressRunnable)
        clearAbRepeat()
        pausedByTransientLoss = false
        abandonAudioFocus()
        stopKeepAlive()
        val mp = mediaPlayer
        mediaPlayer = null
        isPlayerPrepared = false
        try { mp?.stop() } catch (ex: Exception) { }
        try { mp?.release() } catch (ex: Exception) { }
        btnPlayPause.text = "▶"
        if (clearQueue) {
            activeQueue.clear()
            playOrder.clear()
            orderCursor = -1
            playingContextTitle = ""
            playingContextId = ""
        }
        setAudioControlsEnabled(false)
        seekBar.progress = 0
        tvAudioTime.text = "00:00 / 00:00"
        if (!keepUiTitle) {
            currentTrackUri = ""
            lastKnownPlaybackPosMs = 0
            tvNowPlaying.text = "재생 중인 곡 없음"
            if (::listAdapter.isInitialized) listAdapter.notifyDataSetChanged()
        }
    }

    // ───────── D. 설정창 (10개 항목) ─────────
    private fun fmt(v: Float): String =
        if (v % 1f == 0f) v.toInt().toString() else v.toString()

    private fun fillSettingsInputs() {
        etBoxHeight.setText(fmt(boxHeightDp))
        etBtnTextSize.setText(fmt(btnTextSizeSp))
        etListTextSize.setText(fmt(listTextSizeSp))
        etListSpacing.setText(fmt(listSpacingDp))
        etRewindSeconds.setText(rewindSeconds.toString())
        etForwardSeconds.setText(forwardSeconds.toString())
        etLyricsTextSize.setText(fmt(lyricsTextSizeSp))
        etLyricsLineSpacing.setText(fmt(lyricsLineSpacingDp))
        etLyricsParagraphSpacing.setText(fmt(lyricsParagraphSpacingDp))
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
        rewindSeconds = parseIntInput(etRewindSeconds, rewindSeconds, 1, 600)
        forwardSeconds = parseIntInput(etForwardSeconds, forwardSeconds, 1, 600)
        lyricsTextSizeSp = parseInput(etLyricsTextSize, lyricsTextSizeSp, 8f, 60f)
        lyricsLineSpacingDp = parseInput(etLyricsLineSpacing, lyricsLineSpacingDp, 0f, 60f)
        lyricsParagraphSpacingDp = parseInput(etLyricsParagraphSpacing, lyricsParagraphSpacingDp, 0f, 120f)

        for (i in keyCodes.indices) keyCodes[i] = tempKeyCodes[i]
        capturingKeyIndex = -1

        val ed = prefs.edit()
        for (i in keyCodes.indices) ed.putInt(keyPrefNames[i], keyCodes[i])
        ed.putFloat("box_height_dp", boxHeightDp)
            .putFloat("btn_text_size", btnTextSizeSp)
            .putFloat("list_text_size", listTextSizeSp)
            .putFloat("list_spacing_dp", listSpacingDp)
            .putInt("audio_rewind_seconds", rewindSeconds)
            .putInt("audio_forward_seconds", forwardSeconds)
            .putFloat("lyrics_text_size", lyricsTextSizeSp)
            .putFloat("lyrics_line_spacing_dp", lyricsLineSpacingDp)
            .putFloat("lyrics_paragraph_spacing_dp", lyricsParagraphSpacingDp)
            .apply()

        hideKeyboard()
        fillSettingsInputs()
        applyAllSizes()
        listAdapter.notifyDataSetChanged()
        switchScreen(previousScreenBeforeSettings)
    }

    private fun applyAllSizes() {
        val heightPx = dpToPx(boxHeightDp)
        val heightViews = listOf<TextView>(
            btnTabFolder, btnTabPlaylist, btnTabLyrics, btnAdd, btnDelete, btnSettings,
            btnSaveSettings
        )
        for (v in heightViews) {
            val lp = v.layoutParams
            lp.height = heightPx
            v.layoutParams = lp
            v.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnTextSizeSp)
        }

        val copyBtnHeightPx = maxOf(dpToPx(34f), (heightPx * 0.9f).toInt())
        for (v in listOf(btnLyricsCopy, btnLyricsCopyCancel)) {
            val lp = v.layoutParams
            lp.height = copyBtnHeightPx
            v.layoutParams = lp
            v.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnTextSizeSp)
        }

        tvLyricsTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, listTextSizeSp)
        renderCurrentLyricsBody()

        val bottomBarLp = viewerBottomBar.layoutParams
        bottomBarLp.height = maxOf(dpToPx(38f), maxOf((heightPx * 0.95f).toInt(), dpToPx(btnTextSizeSp * 2.4f)))
        viewerBottomBar.layoutParams = bottomBarLp

        val fixedBtnWidthPx = dpToPx(maxOf(30f, btnTextSizeSp * 2.2f))
        for (b in listOf(btnPlayMode, btnAbRepeat, btnPlayPause, btnPrevTrack, btnNextTrack, btnRewind, btnForward)) {
            val lp = b.layoutParams
            lp.width = fixedBtnWidthPx
            b.layoutParams = lp
            b.setPadding(0, 0, 0, 0)
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnTextSizeSp)
            b.setTextColor(Color.BLACK)
            b.setTypeface(null, Typeface.BOLD)
        }

        tvNowPlaying.setTextSize(TypedValue.COMPLEX_UNIT_SP, maxOf(11f, btnTextSizeSp * 0.95f))
        val titleLp = tvNowPlaying.layoutParams
        titleLp.height = dpToPx(maxOf(24f, maxOf(btnTextSizeSp * 1.7f, boxHeightDp * 0.65f)))
        tvNowPlaying.layoutParams = titleLp
        val timeTextSp = maxOf(8f, btnTextSizeSp * 0.85f)

        tvAudioTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, timeTextSp)
        tvAbStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, timeTextSp)
        lvMain.dividerHeight = 0

        // ───────── 설정창 텍스트 크기 일괄 연동 ─────────
        val settingsLabelSp = maxOf(12f, listTextSizeSp * 0.94f)
        val settingsSubSp = maxOf(10f, btnTextSizeSp * 0.85f)

        for (et in listOf(
            etBoxHeight, etBtnTextSize, etListTextSize, etListSpacing,
            etRewindSeconds, etForwardSeconds,
            etLyricsTextSize, etLyricsLineSpacing, etLyricsParagraphSpacing
        )) {
            et.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnTextSizeSp)
        }

        val scrollView = findViewById<ScrollView>(R.id.settingsScrollView)
        val contentLayout = scrollView?.getChildAt(0) as? ViewGroup
        if (contentLayout != null) {
            for (i in 0 until contentLayout.childCount) {
                val child = contentLayout.getChildAt(i)
                if (child is TextView) {
                    if (child.text.toString().startsWith("10.")) {
                        child.setTextSize(TypedValue.COMPLEX_UNIT_SP, settingsLabelSp)
                    } else {
                        child.setTextSize(TypedValue.COMPLEX_UNIT_SP, settingsSubSp)
                    }
                } else if (child is ViewGroup && child.id != R.id.keyMapContainer) {
                    val labelView = child.getChildAt(0) as? TextView
                    labelView?.setTextSize(TypedValue.COMPLEX_UNIT_SP, settingsLabelSp)
                }
            }
        }

        for (i in 0 until keyMapContainer.childCount) {
            val row = keyMapContainer.getChildAt(i) as? ViewGroup ?: continue
            (row.getChildAt(0) as? TextView)?.setTextSize(TypedValue.COMPLEX_UNIT_SP, settingsLabelSp)
            (row.getChildAt(1) as? TextView)?.setTextSize(TypedValue.COMPLEX_UNIT_SP, settingsSubSp)
            (row.getChildAt(2) as? TextView)?.setTextSize(TypedValue.COMPLEX_UNIT_SP, settingsSubSp)
        }
    }

    // ───────── 키보드 단축키 ─────────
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
                includeFontPadding = false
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
                includeFontPadding = false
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
            keyMapBtns[i].setTypeface(null, if (capturing) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    private fun assignKey(index: Int, code: Int) {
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

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (capturingKeyIndex >= 0) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (code == KeyEvent.KEYCODE_BACK) cancelKeyCapture() else assignKey(capturingKeyIndex, code)
            }
            return true
        }
        if (currentScreen == "SETTINGS") return super.dispatchKeyEvent(event)
        if (code != KeyEvent.KEYCODE_UNKNOWN) {
            val idx = keyCodes.indexOf(code)
            if (idx >= 0) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    when (idx) {
                        0 -> togglePlayPause()
                        1 -> playPreviousTrackInQueue()
                        2 -> playNextTrackInQueue()
                        3 -> seekBySeconds(-rewindSeconds)
                        4 -> seekBySeconds(forwardSeconds)
                        5 -> toggleAbRepeat()
                    }
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // ───────── 상태 저장 및 복원 ─────────
    private fun saveRuntimeState() {
        val screenToSave = if (currentScreen == "SETTINGS") previousScreenBeforeSettings else currentScreen
        val listPos = if (::lvMain.isInitialized) lvMain.firstVisiblePosition else 0
        val listTop = if (::lvMain.isInitialized && lvMain.childCount > 0) lvMain.getChildAt(0).top else 0
        val lyricsScrollY = if (::lyricsContentView.isInitialized) lyricsContentView.scrollY else 0

        val currentPosMs = try {
            val mp = mediaPlayer
            if (mp != null && isPlayerPrepared) mp.currentPosition else lastKnownPlaybackPosMs
        } catch (ex: Exception) {
            lastKnownPlaybackPosMs
        }

        val queueArr = JSONArray()
        for (t in activeQueue) {
            val obj = JSONObject()
            obj.put("uri", t.uri)
            obj.put("name", t.name)
            obj.put("folderId", t.folderId)
            queueArr.put(obj)
        }
        val orderArr = JSONArray()
        for (idx in playOrder) orderArr.put(idx)

        prefs.edit()
            .putString("state_screen", screenToSave)
            .putString("state_detail_id", currentDetailId)
            .putInt("state_list_pos", listPos)
            .putInt("state_list_top", listTop)
            .putString("state_lyrics_uri", currentLyricsUri)
            .putString("state_lyrics_name", currentLyricsName)
            .putInt("state_lyrics_scroll_y", lyricsScrollY)
            .putString("state_queue_json", queueArr.toString())
            .putString("state_order_json", orderArr.toString())
            .putInt("state_order_cursor", orderCursor)
            .putString("state_context_title", playingContextTitle)
            .putString("state_context_id", playingContextId)
            .putInt("state_playback_pos_ms", currentPosMs)
            .putInt("state_ab_state", if (abRepeatState == 2) 2 else 0)
            .putInt("state_ab_start_ms", abStartMs)
            .putInt("state_ab_end_ms", abEndMs)
            .apply()
    }

    private fun restoreRuntimeState() {
        isRestoringState = true
        try {
            val savedScreen = prefs.getString("state_screen", "FOLDER") ?: "FOLDER"
            val savedDetailId = prefs.getString("state_detail_id", "") ?: ""
            val savedListPos = prefs.getInt("state_list_pos", 0)
            val savedListTop = prefs.getInt("state_list_top", 0)
            val savedLyricsUri = prefs.getString("state_lyrics_uri", "") ?: ""
            val savedLyricsName = prefs.getString("state_lyrics_name", "") ?: ""
            val savedLyricsScrollY = prefs.getInt("state_lyrics_scroll_y", 0)

            // 1. 화면 상태 복원
            when (savedScreen) {
                "LYRICS_VIEW" -> {
                    val exists = lyricsManager.lyricsList.any { it.uri == savedLyricsUri }
                    if (exists && savedLyricsUri.isNotEmpty()) {
                        openLyricsViewer(savedLyricsUri, savedLyricsName, savedLyricsScrollY)
                    } else {
                        switchScreen("LYRICS")
                    }
                }
                "DETAIL_FOLDER" -> {
                    currentDetailId = savedDetailId
                    switchScreen("DETAIL_FOLDER")
                    lvMain.post { lvMain.setSelectionFromTop(savedListPos, savedListTop) }
                }
                "DETAIL_PLAYLIST" -> {
                    currentDetailId = savedDetailId
                    switchScreen("DETAIL_PLAYLIST")
                    lvMain.post { lvMain.setSelectionFromTop(savedListPos, savedListTop) }
                }
                "PLAYLIST", "LYRICS", "FOLDER" -> {
                    switchScreen(savedScreen)
                    lvMain.post { lvMain.setSelectionFromTop(savedListPos, savedListTop) }
                }
                else -> switchScreen("FOLDER")
            }

            // 2. 오디오 큐 및 마지막 곡/위치 복원 (자동 재생하지 않고 일시정지 상태로 준비)
            val queueRaw = prefs.getString("state_queue_json", "") ?: ""
            val orderRaw = prefs.getString("state_order_json", "") ?: ""
            val savedCursor = prefs.getInt("state_order_cursor", -1)
            val savedPosMs = prefs.getInt("state_playback_pos_ms", 0)
            val savedAbState = prefs.getInt("state_ab_state", 0)
            val savedAbStart = prefs.getInt("state_ab_start_ms", -1)
            val savedAbEnd = prefs.getInt("state_ab_end_ms", -1)
            playingContextTitle = prefs.getString("state_context_title", "") ?: ""
            playingContextId = prefs.getString("state_context_id", "") ?: ""

            if (queueRaw.isNotEmpty() && orderRaw.isNotEmpty()) {
                val validUris = getAllTracksMap().keys
                val qArr = JSONArray(queueRaw)
                val restoredQueue = mutableListOf<AudioTrack>()
                for (i in 0 until qArr.length()) {
                    val obj = qArr.getJSONObject(i)
                    val uri = obj.getString("uri")
                    if (uri in validUris) {
                        restoredQueue.add(
                            AudioTrack(
                                uri = uri,
                                name = obj.getString("name"),
                                folderId = obj.optString("folderId", "")
                            )
                        )
                    }
                }
                if (restoredQueue.isNotEmpty()) {
                    activeQueue.clear()
                    activeQueue.addAll(restoredQueue)

                    val oArr = JSONArray(orderRaw)
                    playOrder.clear()
                    for (i in 0 until oArr.length()) {
                        val idx = oArr.getInt(i)
                        if (idx in activeQueue.indices && idx !in playOrder) {
                            playOrder.add(idx)
                        }
                    }
                    if (playOrder.size != activeQueue.size) {
                        rebuildPlayOrder(keepCurrentTrack = false)
                    } else {
                        orderCursor = savedCursor.coerceIn(0, playOrder.size - 1)
                    }

                    if (orderCursor in playOrder.indices) {
                        playTrackAtCurrentCursor(
                            autoPlay = false,
                            restorePosMs = savedPosMs,
                            restoreAbState = savedAbState,
                            restoreAbStart = savedAbStart,
                            restoreAbEnd = savedAbEnd
                        )
                    }
                }
            }
        } catch (ex: Exception) {
            switchScreen("FOLDER")
        } finally {
            isRestoringState = false
        }
    }

    // ───────── 데이터 저장 및 로드 ─────────
    private fun saveData() {
        val fArr = JSONArray()
        for (f in folderList) {
            val fObj = JSONObject()
            fObj.put("treeUri", f.treeUri)
            fObj.put("name", f.name)
            val tArr = JSONArray()
            for (t in f.tracks) {
                val tObj = JSONObject()
                tObj.put("uri", t.uri)
                tObj.put("name", t.name)
                tArr.put(tObj)
            }
            fObj.put("tracks", tArr)
            fArr.put(fObj)
        }
        val pArr = JSONArray()
        for (p in playlistList) {
            val pObj = JSONObject()
            pObj.put("id", p.id)
            pObj.put("name", p.name)
            val uArr = JSONArray()
            for (u in p.trackUris) uArr.put(u)
            pObj.put("trackUris", uArr)
            pArr.put(pObj)
        }
        prefs.edit()
            .putString("folders_json", fArr.toString())
            .putString("playlists_json", pArr.toString())
            .apply()
    }

    private fun loadSavedPreferences() {
        boxHeightDp = prefs.getFloat("box_height_dp", 40f)
        btnTextSizeSp = prefs.getFloat("btn_text_size", 15f)
        listTextSizeSp = prefs.getFloat("list_text_size", 17f)
        listSpacingDp = prefs.getFloat("list_spacing_dp", 12f)
        rewindSeconds = prefs.getInt("audio_rewind_seconds", 10).coerceIn(1, 600)
        forwardSeconds = prefs.getInt("audio_forward_seconds", 10).coerceIn(1, 600)
        lyricsTextSizeSp = prefs.getFloat("lyrics_text_size", 17f)
        lyricsLineSpacingDp = prefs.getFloat("lyrics_line_spacing_dp", 6f)
        lyricsParagraphSpacingDp = prefs.getFloat("lyrics_paragraph_spacing_dp", 16f)
        playMode = if (prefs.contains("play_mode")) {
            prefs.getInt("play_mode", PLAY_MODE_SHUFFLE).coerceIn(0, 2)
        } else {
            if (prefs.getBoolean("is_shuffle_mode", true)) PLAY_MODE_SHUFFLE else PLAY_MODE_SEQUENTIAL
        }
        for (i in keyCodes.indices) keyCodes[i] = prefs.getInt(keyPrefNames[i], 0)

        folderList.clear()
        val fJson = prefs.getString("folders_json", "") ?: ""
        try {
            val fArr = JSONArray(fJson)
            for (i in 0 until fArr.length()) {
                val fObj = fArr.getJSONObject(i)
                val treeUri = fObj.getString("treeUri")
                val name = fObj.getString("name")
                val tArr = fObj.getJSONArray("tracks")
                val tracks = mutableListOf<AudioTrack>()
                for (j in 0 until tArr.length()) {
                    val tObj = tArr.getJSONObject(j)
                    tracks.add(AudioTrack(tObj.getString("uri"), tObj.getString("name"), treeUri))
                }
                folderList.add(FolderItem(treeUri, name, tracks))
            }
        } catch (ex: Exception) { }

        playlistList.clear()
        val pJson = prefs.getString("playlists_json", "") ?: ""
        try {
            val pArr = JSONArray(pJson)
            for (i in 0 until pArr.length()) {
                val pObj = pArr.getJSONObject(i)
                val id = pObj.getString("id")
                val name = pObj.getString("name")
                val uArr = pObj.getJSONArray("trackUris")
                val uris = mutableListOf<String>()
                for (j in 0 until uArr.length()) {
                    uris.add(uArr.getString(j))
                }
                playlistList.add(PlaylistItem(id, name, uris))
            }
        } catch (ex: Exception) { }

        lyricsManager.load(prefs)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val token = currentFocus?.windowToken ?: rootLayout.windowToken
        imm.hideSoftInputFromWindow(token, 0)
        currentFocus?.clearFocus()
    }

    private fun dpToPx(dp: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics
        ).toInt()
    }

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

    override fun onResume() {
        super.onResume()
        syncAudioUi()
    }

    override fun onPause() {
        saveRuntimeState()
        super.onPause()
    }

    override fun onStop() {
        saveRuntimeState()
        super.onStop()
    }

    override fun onDestroy() {
        saveRuntimeState()
        AudioKeepAliveService.onStopRequested = null
        releasePlayer()
        uiHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
