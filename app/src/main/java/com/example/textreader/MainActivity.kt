package com.example.textreader

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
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
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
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
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class MainActivity : AppCompatActivity() {

    // ───────── 뷰 ─────────
    private lateinit var rootLayout: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var browserView: LinearLayout
    private lateinit var detailHeader: LinearLayout
    private lateinit var settingsView: LinearLayout
    private lateinit var bottomPlayerContainer: LinearLayout

    // A. 상단 탭바 5개 버튼
    private lateinit var btnTabFolder: TextView
    private lateinit var btnTabPlaylist: TextView
    private lateinit var btnAdd: TextView
    private lateinit var btnDelete: TextView
    private lateinit var btnSettings: TextView

    // 상세페이지 헤더 & 리스트
    private lateinit var btnDetailBack: TextView
    private lateinit var tvDetailTitle: TextView
    private lateinit var btnSelectAll: TextView
    private lateinit var lvMain: ListView
    private lateinit var tvEmpty: TextView

    // C. 하단 고정 재생바
    private lateinit var tvNowPlaying: TextView
    private lateinit var viewerBottomBar: LinearLayout
    private lateinit var btnPlayMode: TextView
    private lateinit var btnAbRepeat: TextView
    private lateinit var btnPlayPause: TextView
    private lateinit var btnRewind: TextView
    private lateinit var btnForward: TextView
    private lateinit var tvAbStatus: TextView
    private lateinit var tvAudioTime: TextView
    private lateinit var seekBar: SeekBar

    // D. 설정 화면 뷰 (7개 항목)
    private lateinit var btnSaveSettings: TextView
    private lateinit var etBoxHeight: EditText
    private lateinit var etBtnTextSize: EditText
    private lateinit var etListTextSize: EditText
    private lateinit var etListSpacing: EditText
    private lateinit var etRewindSeconds: EditText
    private lateinit var etForwardSeconds: EditText
    private lateinit var keyMapContainer: LinearLayout
    private lateinit var keyMapBtns: Array<TextView>

    // ───────── 데이터 모델 ─────────
    data class AudioTrack(val uri: String, val name: String, val folderId: String)
    data class FolderItem(val treeUri: String, val name: String, val tracks: MutableList<AudioTrack>)
    data class PlaylistItem(val id: String, var name: String, val trackUris: MutableList<String>)

    enum class DisplayType { FOLDER, PLAYLIST, TRACK }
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

    private var currentScreen = "FOLDER"
    private var previousScreenBeforeSettings = "FOLDER"
    private var currentDetailId = ""
    private val selectedIds = mutableSetOf<String>()

    // ───────── 설정 값 ─────────
    private var boxHeightDp = 40f
    private var btnTextSizeSp = 15f
    private var listTextSizeSp = 17f
    private var listSpacingDp = 4f
    private var rewindSeconds = 10
    private var forwardSeconds = 10

    // 키보드 단축키 (0=▶, 1=⏮, 2=⏭, 3=↹ 구간 반복)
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

    // ───────── 오디오 & 큐(Queue) 상태 ─────────
    private var mediaPlayer: MediaPlayer? = null
    private var isPlayerPrepared = false
    private var isShuffleMode = false       // false = ✦ 순차재생, true = ❖ 랜덤재생
    private var activeQueue = mutableListOf<AudioTrack>()
    private var playOrder = mutableListOf<Int>()
    private var orderCursor = -1
    private var playingContextTitle = ""
    private var currentTrackUri = ""

    private var abRepeatState = 0
    private var abStartMs = -1
    private var abEndMs = -1
    private var lastTimeUiUpdate = 0L

    private val uiHandler = Handler(Looper.getMainLooper())
    private var audioFocusRequest: AudioFocusRequest? = null
    private var pausedByTransientLoss = false
    private var askedNotificationPermission = false

    private val prefs by lazy { getSharedPreferences("MusicPlayerPrefs", Context.MODE_PRIVATE) }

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
            } catch (_: Exception) { }

            val treeStr = it.toString()
            if (folderList.any { f -> f.treeUri == treeStr }) {
                Toast.makeText(this, "이미 등록된 폴더입니다.", Toast.LENGTH_SHORT).show()
                return@let
            }
            addFolderFromTreeUri(it)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        setupSystemBars()

        bindViews()
        buildKeyMapRows()
        setupImeInsets()
        applyButtonBorders()
        loadSavedPreferences()
        applyAllSizes()
        setupListView()
        setupListeners()
        setupAudioControls()
        fillSettingsInputs()
        updatePlayModeUI()

        tvNowPlaying.isSelected = true
        switchScreen("FOLDER")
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
            btnTabFolder, btnTabPlaylist, btnAdd, btnDelete, btnSettings,
            btnDetailBack, btnSelectAll, btnSaveSettings,
            etBoxHeight, etBtnTextSize, etListTextSize, etListSpacing,
            etRewindSeconds, etForwardSeconds
        )
        for (v in boxViews) {
            v.background = createBoxDrawable()
        }
        val inputs = listOf(
            etBoxHeight, etBtnTextSize, etListTextSize,
            etListSpacing, etRewindSeconds, etForwardSeconds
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
        detailHeader = findViewById(R.id.detailHeader)
        settingsView = findViewById(R.id.settingsView)
        bottomPlayerContainer = findViewById(R.id.bottomPlayerContainer)

        btnTabFolder = findViewById(R.id.btnTabFolder)
        btnTabPlaylist = findViewById(R.id.btnTabPlaylist)
        btnAdd = findViewById(R.id.btnAdd)
        btnDelete = findViewById(R.id.btnDelete)
        btnSettings = findViewById(R.id.btnSettings)

        btnDetailBack = findViewById(R.id.btnDetailBack)
        tvDetailTitle = findViewById(R.id.tvDetailTitle)
        btnSelectAll = findViewById(R.id.btnSelectAll)
        lvMain = findViewById(R.id.lvMain)
        tvEmpty = findViewById(R.id.tvEmpty)

        tvNowPlaying = findViewById(R.id.tvNowPlaying)
        viewerBottomBar = findViewById(R.id.viewerBottomBar)
        btnPlayMode = findViewById(R.id.btnPlayMode)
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
        etRewindSeconds = findViewById(R.id.etRewindSeconds)
        etForwardSeconds = findViewById(R.id.etForwardSeconds)
        keyMapContainer = findViewById(R.id.keyMapContainer)
    }

    // ───────── B. 목록 렌더링 (○ / ◉ 개별 선택 + 본문 터치 분리) ─────────
    private fun setupListView() {
        listAdapter = object : ArrayAdapter<DisplayRow>(this, 0, displayRows) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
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
                    }
                    tvTitle = TextView(context).apply {
                        setTextColor(Color.BLACK)
                        layoutParams = LinearLayout.LayoutParams(
                            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                        )
                    }
                    rowLayout.addView(tvCheck)
                    rowLayout.addView(tvTitle)
                }

                val item = getItem(position)!!
                val padV = dpToPx(listTextSizeSp * 0.55f)
                val checkPadH = dpToPx(10f)

                val isSelected = selectedIds.contains(item.id)
                tvCheck.text = if (isSelected) "◉" else "○"
                tvCheck.setTextSize(TypedValue.COMPLEX_UNIT_SP, listTextSizeSp)
                tvCheck.setPadding(checkPadH, padV, checkPadH, padV)
                tvCheck.setOnClickListener {
                    if (!selectedIds.add(item.id)) {
                        selectedIds.remove(item.id)
                    }
                    notifyDataSetChanged()
                }

                val isPlayingThis = item.type == DisplayType.TRACK && item.id == currentTrackUri
                val prefix = if (isPlayingThis) "▶ " else ""
                tvTitle.text = "$prefix${item.title}${item.subInfo}"
                tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, listTextSizeSp)
                tvTitle.setTypeface(null, if (isPlayingThis) Typeface.BOLD else Typeface.NORMAL)
                tvTitle.setPadding(dpToPx(4f), padV, dpToPx(8f), padV)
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
            DisplayType.FOLDER -> {
                currentDetailId = item.id
                switchScreen("DETAIL_FOLDER")
            }
            DisplayType.PLAYLIST -> {
                currentDetailId = item.id
                switchScreen("DETAIL_PLAYLIST")
            }
            DisplayType.TRACK -> {
                val tracksInCurrentView = displayRows.mapNotNull { it.track }
                val clickedIndex = tracksInCurrentView.indexOfFirst { it.uri == item.id }
                if (clickedIndex >= 0) {
                    val contextTitle = when (currentScreen) {
                        "DETAIL_FOLDER" -> folderList.find { it.treeUri == currentDetailId }?.name ?: "폴더"
                        "DETAIL_PLAYLIST" -> playlistList.find { it.id == currentDetailId }?.name ?: "재생목록"
                        else -> "목록"
                    }
                    startQueuePlayback(tracksInCurrentView, clickedIndex, contextTitle)
                }
            }
        }
    }

    private fun switchScreen(screen: String) {
        currentScreen = screen
        selectedIds.clear()

        val isSettings = screen == "SETTINGS"
        browserView.visibility = if (isSettings) View.GONE else View.VISIBLE
        settingsView.visibility = if (isSettings) View.VISIBLE else View.GONE

        val folderActive = screen == "FOLDER" || screen == "DETAIL_FOLDER"
        val playlistActive = screen == "PLAYLIST" || screen == "DETAIL_PLAYLIST"
        btnTabFolder.background = createBoxDrawable(filled = folderActive)
        btnTabFolder.setTextColor(if (folderActive) Color.WHITE else Color.BLACK)
        btnTabPlaylist.background = createBoxDrawable(filled = playlistActive)
        btnTabPlaylist.setTextColor(if (playlistActive) Color.WHITE else Color.BLACK)

        if (!isSettings) {
            refreshBrowserList()
        }
    }
    private fun refreshBrowserList() {
        displayRows.clear()
        when (currentScreen) {
            "FOLDER" -> {
                detailHeader.visibility = View.GONE
                for (f in folderList) {
                    displayRows.add(
                        DisplayRow(
                            id = f.treeUri,
                            title = f.name,
                            subInfo = " (${f.tracks.size}곡)",
                            type = DisplayType.FOLDER
                        )
                    )
                }
                tvEmpty.text = "상단 '추가' 버튼을 눌러 폴더를 지정하세요."
            }
            "PLAYLIST" -> {
                detailHeader.visibility = View.GONE
                for (p in playlistList) {
                    displayRows.add(
                        DisplayRow(
                            id = p.id,
                            title = p.name,
                            subInfo = " (${p.trackUris.size}곡)",
                            type = DisplayType.PLAYLIST
                        )
                    )
                }
                tvEmpty.text = "상단 '추가' 버튼을 눌러 새 재생목록을 만드세요."
            }
            "DETAIL_FOLDER" -> {
                val folder = folderList.find { it.treeUri == currentDetailId }
                if (folder == null) {
                    switchScreen("FOLDER")
                    return
                }
                detailHeader.visibility = View.VISIBLE
                tvDetailTitle.text = folder.name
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
                detailHeader.visibility = View.VISIBLE
                tvDetailTitle.text = playlist.name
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
                tvEmpty.text = "상단 '추가' 버튼을 눌러 이 재생목록에 곡을 담으세요."
            }
        }
        listAdapter.notifyDataSetChanged()
        tvEmpty.visibility = if (displayRows.isEmpty()) View.VISIBLE else View.GONE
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
    // ───────── A. 상단 탭바 [폴더] [재생목록] [추가] [삭제] [설정] ─────────
    private fun setupListeners() {
        btnTabFolder.setOnClickListener {
            switchScreen("FOLDER")
        }

        btnTabPlaylist.setOnClickListener {
            switchScreen("PLAYLIST")
        }

        btnAdd.setOnClickListener {
            when (currentScreen) {
                "FOLDER" -> folderPickerLauncher.launch(null)
                "PLAYLIST" -> showCreatePlaylistDialog()
                "DETAIL_PLAYLIST" -> showAddTracksToPlaylistDialog()
                "DETAIL_FOLDER" -> {
                    Toast.makeText(this, "폴더 추가는 [폴더] 화면에서 진행하세요.", Toast.LENGTH_SHORT).show()
                }
                else -> switchScreen("FOLDER")
            }
        }

        btnDelete.setOnClickListener {
            if (currentScreen == "SETTINGS") return@setOnClickListener
            if (selectedIds.isEmpty()) {
                Toast.makeText(this, "좌측 ○를 눌러 삭제할 항목을 먼저 선택하세요.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            handleDeleteSelected()
        }

        btnSettings.setOnClickListener {
            if (currentScreen != "SETTINGS") {
                previousScreenBeforeSettings = currentScreen
            }
            fillSettingsInputs()
            switchScreen("SETTINGS")
        }

        btnDetailBack.setOnClickListener {
            if (currentScreen == "DETAIL_FOLDER") switchScreen("FOLDER")
            else if (currentScreen == "DETAIL_PLAYLIST") switchScreen("PLAYLIST")
        }

        btnSelectAll.setOnClickListener {
            if (selectedIds.size == displayRows.size && displayRows.isNotEmpty()) {
                selectedIds.clear()
            } else {
                selectedIds.clear()
                for (r in displayRows) selectedIds.add(r.id)
            }
            listAdapter.notifyDataSetChanged()
        }

        btnSaveSettings.setOnClickListener { saveSettings() }
    }

    // ───────── 폴더 스캔 & 추가 ─────────
    private fun addFolderFromTreeUri(treeUri: Uri) {
        Toast.makeText(this, "폴더의 음악 파일을 불러오는 중...", Toast.LENGTH_SHORT).show()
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
                Toast.makeText(this, "'$folderName' (${tracks.size}곡) 추가됨", Toast.LENGTH_SHORT).show()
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
                    } catch (_: Exception) { }
                }
                folderList.removeAll { it.treeUri in targets }
                val validUris = getAllTracksMap().keys
                for (p in playlistList) {
                    p.trackUris.retainAll(validUris)
                }
                if (currentTrackUri.isNotEmpty() && currentTrackUri !in validUris) {
                    releasePlayer()
                }
                saveData()
                selectedIds.clear()
                refreshBrowserList()
                Toast.makeText(this, "선택한 폴더가 삭제되었습니다.", Toast.LENGTH_SHORT).show()
            }
            "PLAYLIST" -> {
                val targets = selectedIds.toSet()
                playlistList.removeAll { it.id in targets }
                saveData()
                selectedIds.clear()
                refreshBrowserList()
                Toast.makeText(this, "선택한 재생목록이 삭제되었습니다.", Toast.LENGTH_SHORT).show()
            }
            "DETAIL_FOLDER" -> {
                val folder = folderList.find { it.treeUri == currentDetailId } ?: return
                val targets = selectedIds.toSet()
                folder.tracks.removeAll { it.uri in targets }
                val validUris = getAllTracksMap().keys
                for (p in playlistList) {
                    p.trackUris.retainAll(validUris)
                }
                saveData()
                selectedIds.clear()
                refreshBrowserList()
                Toast.makeText(this, "목록에서 제외되었습니다.", Toast.LENGTH_SHORT).show()
            }
            "DETAIL_PLAYLIST" -> {
                val playlist = playlistList.find { it.id == currentDetailId } ?: return
                val targets = selectedIds.toSet()
                playlist.trackUris.removeAll { it in targets }
                saveData()
                selectedIds.clear()
                refreshBrowserList()
                Toast.makeText(this, "재생목록에서 삭제되었습니다.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showCreatePlaylistDialog() {
        val input = EditText(this).apply {
            hint = "새 재생목록 이름 입력"
            setTextColor(Color.BLACK)
            setHintTextColor(Color.GRAY)
            background = createBoxDrawable()
            setPadding(dpToPx(12f), dpToPx(10f), dpToPx(12f), dpToPx(10f))
            isSingleLine = true

        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(20f), dpToPx(12f), dpToPx(20f), dpToPx(4f))
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("재생목록 만들기")
            .setView(container)
            .setPositiveButton("생성") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) {
                    Toast.makeText(this, "이름을 입력하세요.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val newId = "pl_${System.currentTimeMillis()}"
                playlistList.add(PlaylistItem(newId, name, mutableListOf()))
                saveData()
                refreshBrowserList()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun showAddTracksToPlaylistDialog() {
        val playlist = playlistList.find { it.id == currentDetailId } ?: return
        val allTracks = getAllTracksMap().values.toList()
        if (allTracks.isEmpty()) {
            Toast.makeText(this, "먼저 [폴더] 탭에서 음악 폴더를 추가하세요.", Toast.LENGTH_LONG).show()
            return
        }

        val names = allTracks.map { it.name }.toTypedArray()
        val checked = BooleanArray(allTracks.size) { false }

        AlertDialog.Builder(this)
            .setTitle("'${playlist.name}'에 담을 곡 선택")
            .setMultiChoiceItems(names, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton("추가") { _, _ ->
                var addedCount = 0
                for (i in allTracks.indices) {
                    if (checked[i]) {
                        val u = allTracks[i].uri
                        if (u !in playlist.trackUris) {
                            playlist.trackUris.add(u)
                            addedCount++
                        }
                    }
                }
                saveData()
                refreshBrowserList()
                Toast.makeText(this, "${addedCount}곡이 추가되었습니다.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    // ───────── C. 하단 고정 재생바 & 큐(순차 ✦ / 랜덤 ❖) 재생 ─────────
    private fun setupAudioControls() {
        btnPlayMode.setOnClickListener {
            isShuffleMode = !isShuffleMode
            prefs.edit().putBoolean("is_shuffle_mode", isShuffleMode).apply()
            rebuildPlayOrder(keepCurrentTrack = true)
            updatePlayModeUI()
            Toast.makeText(
                this,
                if (isShuffleMode) "❖ 랜덤 재생" else "✦ 순차 재생",
                Toast.LENGTH_SHORT
            ).show()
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

    private fun updatePlayModeUI() {
        btnPlayMode.text = if (isShuffleMode) "❖" else "✦"
        btnPlayMode.background = createBoxDrawable(filled = isShuffleMode)
        btnPlayMode.setTextColor(if (isShuffleMode) Color.WHITE else Color.BLACK)
    }

    private fun startQueuePlayback(tracks: List<AudioTrack>, startIndex: Int, contextTitle: String) {
        if (tracks.isEmpty()) return
        activeQueue.clear()
        activeQueue.addAll(tracks)
        playingContextTitle = contextTitle

        val safeStart = startIndex.coerceIn(0, activeQueue.size - 1)
        playOrder.clear()
        if (isShuffleMode) {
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
        if (isShuffleMode) {
            val others = activeQueue.indices.filter { it != currentQueueIdx }.shuffled()
            playOrder.add(currentQueueIdx)
            playOrder.addAll(others)
            orderCursor = 0
        } else {
            for (i in activeQueue.indices) playOrder.add(i)
            orderCursor = currentQueueIdx.coerceIn(0, playOrder.size - 1)
        }
    }

    private fun playTrackAtCurrentCursor() {
        if (playOrder.isEmpty() || orderCursor !in playOrder.indices) return
        val track = activeQueue[playOrder[orderCursor]]
        currentTrackUri = track.uri
        tvNowPlaying.text = "$playingContextTitle : ${track.name}"
        listAdapter.notifyDataSetChanged()
        prepareAndPlayTrack(track)
    }

    private fun playNextTrackInQueue() {
        if (playOrder.isEmpty()) return
        if (orderCursor + 1 < playOrder.size) {
            orderCursor++
            playTrackAtCurrentCursor()
        } else {
            if (isShuffleMode) {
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


    private fun setAudioControlsEnabled(enabled: Boolean) {
        for (b in listOf(btnAbRepeat, btnPlayPause, btnRewind, btnForward)) {
            b.isEnabled = enabled
            b.alpha = if (enabled) 1f else 0.35f
        }
        seekBar.isEnabled = enabled
    }

    private fun prepareAndPlayTrack(track: AudioTrack) {
        releasePlayer(keepUiTitle = true)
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
                seekBar.max = maxOf(mp.duration, 0)
                seekBar.progress = 0

                requestAudioFocus()
                mp.start()
                btnPlayPause.text = "❚❚"
                startProgressUpdater()
                startKeepAlive()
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
                    playNextTrackInQueue()
                }
            }
            newPlayer.setOnErrorListener { mp, _, _ ->
                if (mp === mediaPlayer) {
                    releasePlayer(keepUiTitle = true)
                    tvAudioTime.text = "재생 오류"
                }
                true
            }
            mediaPlayer = newPlayer
            newPlayer.prepareAsync()
        } catch (e: Exception) {
            releasePlayer(keepUiTitle = true)
            tvAudioTime.text = "재생 불가"
            Toast.makeText(this, "파일을 재생할 수 없습니다.", Toast.LENGTH_SHORT).show()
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
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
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

    // ↹ A-B 구간 반복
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

    private fun releasePlayer(keepUiTitle: Boolean = false) {
        uiHandler.removeCallbacks(progressRunnable)
        clearAbRepeat()
        pausedByTransientLoss = false
        abandonAudioFocus()
        stopKeepAlive()
        val mp = mediaPlayer
        mediaPlayer = null
        isPlayerPrepared = false
        try { mp?.stop() } catch (_: Exception) { }
        try { mp?.release() } catch (_: Exception) { }
        btnPlayPause.text = "▶"
        setAudioControlsEnabled(false)
        seekBar.progress = 0
        tvAudioTime.text = "00:00 / 00:00"
        if (!keepUiTitle) {
            currentTrackUri = ""
            tvNowPlaying.text = "재생 중인 곡 없음"
            if (::listAdapter.isInitialized) listAdapter.notifyDataSetChanged()
        }
    }

    // ───────── D. 설정창 (7개 항목) ─────────
    private fun fmt(v: Float): String =
        if (v % 1f == 0f) v.toInt().toString() else v.toString()

    private fun fillSettingsInputs() {
        etBoxHeight.setText(fmt(boxHeightDp))
        etBtnTextSize.setText(fmt(btnTextSizeSp))
        etListTextSize.setText(fmt(listTextSizeSp))
        etListSpacing.setText(fmt(listSpacingDp))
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
        rewindSeconds = parseIntInput(etRewindSeconds, rewindSeconds, 1, 600)
        forwardSeconds = parseIntInput(etForwardSeconds, forwardSeconds, 1, 600)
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
            .apply()

        hideKeyboard()
        fillSettingsInputs()
        applyAllSizes()
        listAdapter.notifyDataSetChanged()
        Toast.makeText(this, "저장되었습니다.", Toast.LENGTH_SHORT).show()

        switchScreen(previousScreenBeforeSettings)
    }

    private fun applyAllSizes() {
        val heightPx = dpToPx(boxHeightDp)
        val heightViews = listOf<TextView>(
            btnTabFolder, btnTabPlaylist, btnAdd, btnDelete, btnSettings,
            btnSaveSettings
        )
        for (v in heightViews) {
            val lp = v.layoutParams
            lp.height = heightPx
            v.layoutParams = lp
            v.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnTextSizeSp)
        }

        val subHeightPx = maxOf(dpToPx(32f), (heightPx * 0.85f).toInt())
        for (v in listOf(btnDetailBack, btnSelectAll)) {
            val lp = v.layoutParams
            lp.height = subHeightPx
            v.layoutParams = lp
            v.setTextSize(TypedValue.COMPLEX_UNIT_SP, maxOf(10f, btnTextSizeSp * 0.9f))
        }
        tvDetailTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, listTextSizeSp)

        viewerBottomBar.minimumHeight = heightPx
        for (b in listOf(btnPlayMode, btnAbRepeat, btnPlayPause, btnRewind, btnForward)) {
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnTextSizeSp)
        }
        tvNowPlaying.setTextSize(TypedValue.COMPLEX_UNIT_SP, maxOf(11f, btnTextSizeSp * 0.88f))
        tvAudioTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, maxOf(8f, btnTextSizeSp * 0.75f))
        tvAbStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, maxOf(8f, btnTextSizeSp * 0.65f))
        lvMain.dividerHeight = dpToPx(listSpacingDp)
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
        listSpacingDp = prefs.getFloat("list_spacing_dp", 4f)
        rewindSeconds = prefs.getInt("audio_rewind_seconds", 10).coerceIn(1, 600)
        forwardSeconds = prefs.getInt("audio_forward_seconds", 10).coerceIn(1, 600)
        isShuffleMode = prefs.getBoolean("is_shuffle_mode", false)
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
        } catch (_: Exception) { }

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
        } catch (_: Exception) { }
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

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when (currentScreen) {
            "DETAIL_FOLDER" -> switchScreen("FOLDER")
            "DETAIL_PLAYLIST" -> switchScreen("PLAYLIST")
            "SETTINGS" -> switchScreen(previousScreenBeforeSettings)
            else -> super.onBackPressed()
        }
    }

    override fun onResume() {
        super.onResume()
        syncAudioUi()
    }

    override fun onDestroy() {
        AudioKeepAliveService.onStopRequested = null
        releasePlayer()
        uiHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
