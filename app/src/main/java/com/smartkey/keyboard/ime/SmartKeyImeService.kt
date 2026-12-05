package com.smartkey.keyboard.ime

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.smartkey.keyboard.R
import com.smartkey.keyboard.SmartKeyApplication
import com.smartkey.keyboard.auth.AuthRepository
import com.smartkey.keyboard.auth.AuthUiState
import com.smartkey.keyboard.clipboard.ClipboardMonitor
import com.smartkey.keyboard.clipboard.PhoneNumberDetector
import com.smartkey.keyboard.data.db.ClipboardEntryEntity
import com.smartkey.keyboard.data.prefs.KeyboardConfig
import com.smartkey.keyboard.data.prefs.KeyboardPreferences
import com.smartkey.keyboard.data.prefs.KeyboardThemePreset
import com.smartkey.keyboard.data.repository.ClipboardFilterMode
import com.smartkey.keyboard.data.repository.ClipboardRepository
import com.smartkey.keyboard.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class SmartKeyImeService : InputMethodService() {

    private enum class PanelMode {
        KEYBOARD,
        CLIPBOARD,
        EMOJI
    }

    private lateinit var repository: ClipboardRepository
    private lateinit var preferences: KeyboardPreferences
    private lateinit var clipboardMonitor: ClipboardMonitor
    private lateinit var authRepository: AuthRepository

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var audioManager: AudioManager? = null
    private var vibrator: Vibrator? = null

    private var rootView: View? = null
    private var toolbarView: LinearLayout? = null
    private var contentContainer: View? = null
    private var lockOverlay: View? = null
    private var tvLockMessage: TextView? = null
    private var btnImeOpenLogin: TextView? = null
    private var btnImeSwitchKeyboard: TextView? = null
    private var keyboardView: DynamicKeyboardView? = null
    private var clipboardPanelRoot: View? = null
    private var emojiPanelRoot: View? = null

    private var tvClipboardBadge: TextView? = null
    private var tvClipboardToolbarLabel: TextView? = null
    private var ivClipboardToolbarIcon: ImageView? = null
    private var btnEmojiToolbar: ImageButton? = null
    private var btnThemeToolbar: ImageButton? = null
    private var btnSettingsToolbar: ImageButton? = null
    private var btnHideToolbar: ImageButton? = null
    private var btnToolbarClipboard: LinearLayout? = null

    private var tvFilterAll: TextView? = null
    private var tvFilterPhones: TextView? = null
    private var tvFilterPinned: TextView? = null
    private var btnPasteAllEntries: TextView? = null
    private var btnClipSearch: TextView? = null
    private var btnClipClear: TextView? = null
    private var btnClipBack: TextView? = null
    private var tvClipHint: TextView? = null
    private var tvClipEmpty: TextView? = null
    private var rvImeClipboard: RecyclerView? = null
    private var clipboardAdapter: ImeClipboardAdapter? = null

    private var clipboardListContainer: View? = null
    private var numberPickerContainer: View? = null
    private var btnPickerBack: TextView? = null
    private var tvPickerTitle: TextView? = null
    private var btnPickerPasteAll: TextView? = null
    private var btnPickerAbc: TextView? = null
    private var tvPickerFilterLabel: TextView? = null
    private var pickerDigitsContainer: LinearLayout? = null
    private var rvPickerNumbers: RecyclerView? = null
    private var singleNumberAdapter: ImeSingleNumberAdapter? = null
    private var activeBulkEntry: ClipboardEntryEntity? = null
    private var activeBulkNumbers: List<String> = emptyList()
    private var pickerDigitFilter: String = ""

    private var rvEmojis: RecyclerView? = null
    private var emojiAdapter: EmojiAdapter? = null
    private var currentEmojiCategory: EmojiCategory = EmojiCategory.SMILEYS
    private var tabSmileys: TextView? = null
    private var tabGestures: TextView? = null
    private var tabHearts: TextView? = null
    private var tabObjects: TextView? = null
    private var btnEmojiAbc: TextView? = null
    private var btnEmojiBackspace: TextView? = null

    private var currentPanel: PanelMode = PanelMode.KEYBOARD
    private var currentLayer: KeyboardLayer = KeyboardLayer.LETTERS
    private var shiftState: ShiftState = ShiftState.OFF
    private var lastShiftTapTime: Long = 0L
    private var lastSpaceTapTime: Long = 0L

    private var currentFilterMode: ClipboardFilterMode = ClipboardFilterMode.ALL
    private var cachedEntries: List<ClipboardEntryEntity> = emptyList()
    private var clearConfirmPending: Boolean = false
    private var clearResetJob: Job? = null
    private var tickerJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        val app = application as SmartKeyApplication
        repository = app.repository
        preferences = app.preferences
        clipboardMonitor = app.clipboardMonitor
        authRepository = app.authRepository
        clipboardMonitor.startListening()

        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

        observePreferencesAndClipboard()
    }

    private fun observePreferencesAndClipboard() {
        serviceScope.launch {
            preferences.config.collect { cfg ->
                applyThemeAndConfig(cfg)
            }
        }
        serviceScope.launch {
            repository.observeActiveEntries().collect { entries ->
                cachedEntries = entries
                updateClipboardUi()
            }
        }
        serviceScope.launch {
            authRepository.authState.collect { state ->
                applyAuthLockState(state)
            }
        }
    }

    private fun applyAuthLockState(state: AuthUiState) {
        val authorized = state is AuthUiState.Authenticated
        toolbarView?.visibility = if (authorized) View.VISIBLE else View.GONE
        contentContainer?.visibility = if (authorized) View.VISIBLE else View.GONE
        lockOverlay?.visibility = if (authorized) View.GONE else View.VISIBLE
        if (state is AuthUiState.LoggedOut) {
            tvLockMessage?.text = state.lockReason?.takeIf { it.isNotBlank() }
                ?: "Open SmartKey to sign in with your admin-issued credentials and activate this keyboard."
        }
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onCreateInputView(): View {
        val view = layoutInflater.inflate(R.layout.keyboard_container, null)
        rootView = view
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val navInsets = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, navInsets.bottom)
            insets
        }
        toolbarView = view.findViewById(R.id.ime_toolbar)
        contentContainer = view.findViewById(R.id.ime_content_container)
        lockOverlay = view.findViewById(R.id.ime_lock_overlay)
        tvLockMessage = view.findViewById(R.id.tv_ime_lock_message)
        btnImeOpenLogin = view.findViewById(R.id.btn_ime_open_login)
        btnImeSwitchKeyboard = view.findViewById(R.id.btn_ime_switch_keyboard)
        keyboardView = view.findViewById(R.id.dynamic_keyboard_view)

        btnImeOpenLogin?.setOnClickListener {
            openMainAppTab(MainActivity.TAB_HOME)
        }
        btnImeSwitchKeyboard?.setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
        }
        clipboardPanelRoot = view.findViewById(R.id.clipboard_panel_root)
        emojiPanelRoot = view.findViewById(R.id.emoji_panel_root)

        btnToolbarClipboard = view.findViewById(R.id.btn_toolbar_clipboard)
        ivClipboardToolbarIcon = view.findViewById(R.id.iv_toolbar_clipboard)
        tvClipboardToolbarLabel = view.findViewById(R.id.tv_toolbar_clipboard_label)
        tvClipboardBadge = view.findViewById(R.id.tv_clipboard_badge)
        btnEmojiToolbar = view.findViewById(R.id.btn_toolbar_emoji)
        btnThemeToolbar = view.findViewById(R.id.btn_toolbar_theme)
        btnSettingsToolbar = view.findViewById(R.id.btn_toolbar_settings)
        btnHideToolbar = view.findViewById(R.id.btn_toolbar_hide)

        setupKeyboardView()
        setupToolbar()
        setupClipboardPanel(view)
        setupEmojiPanel(view)

        applyThemeAndConfig(preferences.config.value)
        applyAuthLockState(authRepository.authState.value)
        switchPanel(PanelMode.KEYBOARD)
        updateClipboardUi()
        return view
    }

    private fun setupKeyboardView() {
        keyboardView?.actionListener = object : DynamicKeyboardView.OnKeyboardActionListener {
            override fun onKeyDownFeedback(key: KeySpec) {
                playFeedback(key.isSpecial)
            }

            override fun onKeyPress(key: KeySpec) {
                handleKeyPress(key)
            }

            override fun onLongPressCharacter(text: String) {
                playFeedback(isSpecial = false)
                commitTextWithAutoCap(text)
            }

            override fun onMoveCursor(delta: Int) {
                moveCursorBy(delta)
            }

            override fun onSwitchKeyboardRequested() {
                playFeedback(isSpecial = true)
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showInputMethodPicker()
            }
        }
    }

    private fun setupToolbar() {
        btnToolbarClipboard?.setOnClickListener {
            playFeedback(isSpecial = true)
            if (currentPanel == PanelMode.CLIPBOARD) {
                switchPanel(PanelMode.KEYBOARD)
            } else {
                serviceScope.launch {
                    clipboardMonitor.captureCurrentClipboard(forceRefresh = false)
                    repository.purgeExpired()
                    cachedEntries = repository.getActiveEntries()
                    updateClipboardUi()
                }
                switchPanel(PanelMode.CLIPBOARD)
            }
        }

        btnEmojiToolbar?.setOnClickListener {
            playFeedback(isSpecial = true)
            switchPanel(
                if (currentPanel == PanelMode.EMOJI) PanelMode.KEYBOARD else PanelMode.EMOJI
            )
        }

        btnThemeToolbar?.setOnClickListener {
            playFeedback(isSpecial = true)
            val presets = KeyboardThemePreset.entries.filter { it != KeyboardThemePreset.CUSTOM }
            val currentIdx = presets.indexOf(preferences.config.value.themePreset)
            val next = presets[(currentIdx + 1) % presets.size]
            preferences.update { it.copy(themePreset = next) }
        }

        btnSettingsToolbar?.setOnClickListener {
            playFeedback(isSpecial = true)
            openMainAppTab(MainActivity.TAB_CUSTOMIZE)
        }

        btnHideToolbar?.setOnClickListener {
            playFeedback(isSpecial = true)
            requestHideSelf(0)
        }
    }

    private fun setupClipboardPanel(root: View) {
        clipboardListContainer = root.findViewById(R.id.clipboard_list_container)
        numberPickerContainer = root.findViewById(R.id.number_picker_container)
        btnPickerBack = root.findViewById(R.id.btn_picker_back)
        tvPickerTitle = root.findViewById(R.id.tv_picker_title)
        btnPickerPasteAll = root.findViewById(R.id.btn_picker_paste_all)
        btnPickerAbc = root.findViewById(R.id.btn_picker_abc)
        tvPickerFilterLabel = root.findViewById(R.id.tv_picker_filter_label)
        pickerDigitsContainer = root.findViewById(R.id.picker_digits_container)
        rvPickerNumbers = root.findViewById(R.id.rv_picker_numbers)

        tvFilterAll = root.findViewById(R.id.tv_ime_clip_filter_all)
        tvFilterPhones = root.findViewById(R.id.tv_ime_clip_filter_phones)
        tvFilterPinned = root.findViewById(R.id.tv_ime_clip_filter_pinned)
        btnPasteAllEntries = root.findViewById(R.id.btn_ime_paste_all_entries)
        btnClipSearch = root.findViewById(R.id.btn_ime_clip_search)
        btnClipClear = root.findViewById(R.id.btn_ime_clip_clear)
        btnClipBack = root.findViewById(R.id.btn_ime_clip_back)
        tvClipHint = root.findViewById(R.id.tv_ime_clip_hint)
        tvClipEmpty = root.findViewById(R.id.tv_ime_clip_empty)
        rvImeClipboard = root.findViewById(R.id.rv_ime_clipboard)

        clipboardAdapter = ImeClipboardAdapter(
            onPasteClick = { entry ->
                playFeedback(isSpecial = false)
                // Paste entire entry (including all 500 numbers/emails if bulk-copied) WITHOUT deleting
                currentInputConnection?.commitText(entry.content, 1)
                serviceScope.launch {
                    repository.recordPaste(entry.id)
                }
            },
            onPickSingleClick = { entry, numbers ->
                playFeedback(isSpecial = true)
                openSingleNumberPicker(entry, numbers)
            },
            onDeleteClick = { entry ->
                playFeedback(isSpecial = true)
                serviceScope.launch {
                    repository.deleteEntry(entry.id)
                }
            }
        )

        singleNumberAdapter = ImeSingleNumberAdapter(
            onPasteSingle = { singleNumber ->
                playFeedback(isSpecial = false)
                // Paste single number or email WITHOUT auto-deleting it
                currentInputConnection?.commitText(singleNumber, 1)
                activeBulkEntry?.let { bulk ->
                    serviceScope.launch {
                        repository.recordPaste(bulk.id)
                    }
                }
            },
            onDeleteSingle = { item ->
                deleteSingleNumberFromPicker(item)
            }
        )

        rvPickerNumbers?.apply {
            layoutManager = LinearLayoutManager(this@SmartKeyImeService)
            adapter = singleNumberAdapter
        }

        // Swipe-left-to-delete on individual numbers inside the 500-number picker
        val pickerSwipeHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT) {
            private val deleteBgPaint = Paint().apply { color = Color.parseColor("#EF4444") }

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean = false

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val pos = viewHolder.bindingAdapterPosition
                val item = singleNumberAdapter?.getItemAt(pos) ?: return
                deleteSingleNumberFromPicker(item)
            }

            override fun onChildDraw(
                c: Canvas,
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                dX: Float,
                dY: Float,
                actionState: Int,
                isCurrentlyActive: Boolean
            ) {
                if (dX < 0) {
                    val row = viewHolder.itemView
                    c.drawRect(
                        row.right + dX,
                        row.top.toFloat(),
                        row.right.toFloat(),
                        row.bottom.toFloat(),
                        deleteBgPaint
                    )
                }
                super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
            }
        })
        pickerSwipeHelper.attachToRecyclerView(rvPickerNumbers)

        setupPickerDigitStrip()

        rvImeClipboard?.apply {
            layoutManager = LinearLayoutManager(this@SmartKeyImeService)
            adapter = clipboardAdapter
        }

        // Swipe-left-to-delete gesture inside IME clipboard drawer
        val swipeHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT) {
            private val deleteBgPaint = Paint().apply { color = Color.parseColor("#EF4444") }

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean = false

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val pos = viewHolder.bindingAdapterPosition
                val entry = clipboardAdapter?.getEntryAt(pos) ?: return
                playFeedback(isSpecial = true)
                serviceScope.launch {
                    repository.deleteEntry(entry.id)
                }
            }

            override fun onChildDraw(
                c: Canvas,
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                dX: Float,
                dY: Float,
                actionState: Int,
                isCurrentlyActive: Boolean
            ) {
                if (dX < 0) {
                    val item = viewHolder.itemView
                    c.drawRect(
                        item.right + dX,
                        item.top.toFloat(),
                        item.right.toFloat(),
                        item.bottom.toFloat(),
                        deleteBgPaint
                    )
                }
                super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
            }
        })
        swipeHelper.attachToRecyclerView(rvImeClipboard)

        tvFilterAll?.setOnClickListener {
            currentFilterMode = ClipboardFilterMode.ALL
            updateClipboardUi()
        }
        tvFilterPhones?.setOnClickListener {
            currentFilterMode = ClipboardFilterMode.PHONE_NUMBERS
            updateClipboardUi()
        }
        tvFilterPinned?.setOnClickListener {
            currentFilterMode = ClipboardFilterMode.PINNED
            updateClipboardUi()
        }

        btnClipSearch?.setOnClickListener {
            playFeedback(isSpecial = true)
            openMainAppTab(MainActivity.TAB_CLIPBOARD)
        }

        btnClipClear?.setOnClickListener {
            playFeedback(isSpecial = true)
            if (!clearConfirmPending) {
                clearConfirmPending = true
                btnClipClear?.text = "Confirm?"
                clearResetJob?.cancel()
                clearResetJob = serviceScope.launch {
                    delay(2500L)
                    clearConfirmPending = false
                    btnClipClear?.text = "Clear"
                }
            } else {
                clearResetJob?.cancel()
                clearConfirmPending = false
                btnClipClear?.text = "Clear"
                clipboardMonitor.onHistoryCleared(clearSystemClipboard = true)
                cachedEntries = emptyList()
                updateClipboardUi()
                serviceScope.launch {
                    repository.clearAll(includePinned = true)
                }
            }
        }

        btnClipBack?.setOnClickListener {
            playFeedback(isSpecial = true)
            switchPanel(PanelMode.KEYBOARD)
        }

        btnPasteAllEntries?.setOnClickListener {
            playFeedback(isSpecial = false)
            val filtered = repository.filterEntries(cachedEntries, "", currentFilterMode)
            if (filtered.isNotEmpty()) {
                val combined = filtered.joinToString("\n") { it.content }
                currentInputConnection?.commitText(combined, 1)
                serviceScope.launch {
                    filtered.forEach { repository.recordPaste(it.id) }
                }
                tvClipHint?.text = "Pasted all ${filtered.size} items • All entries remain saved"
            }
        }

        btnPickerBack?.setOnClickListener {
            playFeedback(isSpecial = true)
            closeSingleNumberPicker()
        }

        btnPickerPasteAll?.setOnClickListener {
            playFeedback(isSpecial = false)
            val bulk = activeBulkEntry
            val textToPaste = when {
                activeBulkNumbers.isNotEmpty() -> activeBulkNumbers.joinToString("\n")
                bulk != null -> bulk.content
                else -> ""
            }
            if (textToPaste.isNotEmpty()) {
                currentInputConnection?.commitText(textToPaste, 1)
                if (bulk != null) {
                    serviceScope.launch {
                        repository.recordPaste(bulk.id)
                    }
                }
            }
        }

        btnPickerAbc?.setOnClickListener {
            playFeedback(isSpecial = true)
            closeSingleNumberPicker()
            switchPanel(PanelMode.KEYBOARD)
        }
    }

    private fun setupPickerDigitStrip() {
        val container = pickerDigitsContainer ?: return
        container.removeAllViews()
        val buttons = listOf("0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫")
        buttons.forEach { digit ->
            val tv = TextView(this).apply {
                text = digit
                gravity = Gravity.CENTER
                textSize = 11f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    marginEnd = (2 * resources.displayMetrics.density).toInt()
                }
                setOnClickListener {
                    playFeedback(isSpecial = digit == "⌫")
                    pickerDigitFilter = if (digit == "⌫") {
                        if (pickerDigitFilter.isNotEmpty()) pickerDigitFilter.dropLast(1) else ""
                    } else {
                        pickerDigitFilter + digit
                    }
                    refreshSingleNumberPickerList()
                }
            }
            container.addView(tv)
        }
    }

    private fun openSingleNumberPicker(entry: ClipboardEntryEntity, numbers: List<String>) {
        activeBulkEntry = entry
        activeBulkNumbers = numbers
        pickerDigitFilter = ""
        clipboardListContainer?.visibility = View.GONE
        numberPickerContainer?.visibility = View.VISIBLE
        btnPickerPasteAll?.text = "Paste All (${numbers.size})"
        refreshSingleNumberPickerList()
    }

    private fun closeSingleNumberPicker() {
        numberPickerContainer?.visibility = View.GONE
        clipboardListContainer?.visibility = View.VISIBLE
        pickerDigitFilter = ""
    }

    private fun deleteSingleNumberFromPicker(item: IndexedPhoneNumber) {
        playFeedback(isSpecial = true)
        val bulk = activeBulkEntry ?: return
        serviceScope.launch {
            val remaining = repository.removeSingleNumberAtIndex(bulk.id, item.zeroBasedIndex)
            activeBulkNumbers = remaining
            activeBulkEntry = repository.findById(bulk.id)
            if (remaining.isEmpty()) {
                closeSingleNumberPicker()
            } else {
                btnPickerPasteAll?.text = "Paste All (${remaining.size})"
                refreshSingleNumberPickerList()
            }
        }
    }

    private fun refreshSingleNumberPickerList() {
        val indexed = activeBulkNumbers.mapIndexed { idx, num ->
            IndexedPhoneNumber(index = idx + 1, zeroBasedIndex = idx, number = num)
        }
        val shown = if (pickerDigitFilter.isEmpty()) {
            indexed
        } else {
            indexed.filter {
                it.number.contains(pickerDigitFilter, ignoreCase = true) ||
                    PhoneNumberDetector.extractDigits(it.number).contains(pickerDigitFilter)
            }
        }
        tvPickerFilterLabel?.text = if (pickerDigitFilter.isEmpty()) "Filter:" else "$pickerDigitFilter:"
        tvPickerTitle?.text = if (pickerDigitFilter.isEmpty()) {
            PhoneNumberDetector.formatContactSummary(activeBulkNumbers)
        } else {
            "${shown.size}/${activeBulkNumbers.size}"
        }
        singleNumberAdapter?.submitList(shown)
    }

    private fun setupEmojiPanel(root: View) {
        rvEmojis = root.findViewById(R.id.rv_emojis)
        tabSmileys = root.findViewById(R.id.tab_emoji_smileys)
        tabGestures = root.findViewById(R.id.tab_emoji_gestures)
        tabHearts = root.findViewById(R.id.tab_emoji_hearts)
        tabObjects = root.findViewById(R.id.tab_emoji_objects)
        btnEmojiAbc = root.findViewById(R.id.btn_emoji_abc)
        btnEmojiBackspace = root.findViewById(R.id.btn_emoji_backspace)

        emojiAdapter = EmojiAdapter { emoji ->
            playFeedback(isSpecial = false)
            currentInputConnection?.commitText(emoji, 1)
        }

        rvEmojis?.apply {
            layoutManager = GridLayoutManager(this@SmartKeyImeService, 7)
            adapter = emojiAdapter
        }

        tabSmileys?.setOnClickListener { selectEmojiCategory(EmojiCategory.SMILEYS) }
        tabGestures?.setOnClickListener { selectEmojiCategory(EmojiCategory.GESTURES) }
        tabHearts?.setOnClickListener { selectEmojiCategory(EmojiCategory.HEARTS) }
        tabObjects?.setOnClickListener { selectEmojiCategory(EmojiCategory.OBJECTS) }

        btnEmojiAbc?.setOnClickListener {
            playFeedback(isSpecial = true)
            switchPanel(PanelMode.KEYBOARD)
        }
        btnEmojiBackspace?.setOnClickListener {
            playFeedback(isSpecial = true)
            performBackspace()
        }

        selectEmojiCategory(EmojiCategory.SMILEYS)
    }

    private fun selectEmojiCategory(category: EmojiCategory) {
        currentEmojiCategory = category
        emojiAdapter?.submitList(category.emojis)
        styleEmojiTabs(preferences.config.value)
    }

    private fun switchPanel(mode: PanelMode) {
        currentPanel = mode
        clearResetJob?.cancel()
        clearConfirmPending = false
        btnClipClear?.text = "Clear"
        keyboardView?.visibility = if (mode == PanelMode.KEYBOARD) View.VISIBLE else View.GONE
        clipboardPanelRoot?.visibility = if (mode == PanelMode.CLIPBOARD) View.VISIBLE else View.GONE
        emojiPanelRoot?.visibility = if (mode == PanelMode.EMOJI) View.VISIBLE else View.GONE
        applyToolbarButtonHighlights(preferences.config.value)

        tickerJob?.cancel()
        if (mode == PanelMode.CLIPBOARD) {
            closeSingleNumberPicker()
            tickerJob = serviceScope.launch {
                while (isActive) {
                    repository.purgeExpired()
                    clipboardAdapter?.updateNowMillis(System.currentTimeMillis())
                    delay(30_000L)
                }
            }
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        applyAuthLockState(authRepository.authState.value)
        if (!authRepository.isKeyboardAuthorized.value) {
            return
        }

        val inputClass = (info?.inputType ?: 0) and InputType.TYPE_MASK_CLASS
        currentLayer = if (inputClass == InputType.TYPE_CLASS_NUMBER || inputClass == InputType.TYPE_CLASS_PHONE) {
            KeyboardLayer.SYMBOLS_1
        } else {
            KeyboardLayer.LETTERS
        }
        switchPanel(PanelMode.KEYBOARD)
        updateShiftForCursor(info)
        refreshKeyboardView()

        serviceScope.launch {
            authRepository.verifyOrRefreshIfOnline(force = false)
            if (!authRepository.isKeyboardAuthorized.value) {
                return@launch
            }
            clipboardMonitor.captureCurrentClipboard(forceRefresh = false)
            repository.purgeExpired()
            cachedEntries = repository.getActiveEntries()
            updateClipboardUi()
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        tickerJob?.cancel()
    }

    private fun handleKeyPress(key: KeySpec) {
        val ic = currentInputConnection ?: return
        when (key.actionType) {
            KeyActionType.TEXT -> {
                commitTextWithAutoCap(key.outputText)
            }

            KeyActionType.SPACE -> {
                val now = System.currentTimeMillis()
                val cfg = preferences.config.value
                if (cfg.doubleSpacePeriod && (now - lastSpaceTapTime) < 350L) {
                    val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
                    if (before.endsWith(" ") && before.length >= 2 && before[before.length - 2].isLetterOrDigit()) {
                        ic.deleteSurroundingText(1, 0)
                        ic.commitText(". ", 1)
                        lastSpaceTapTime = 0L
                        updateShiftForCursor(currentInputEditorInfo)
                        refreshKeyboardView()
                        return
                    }
                }
                lastSpaceTapTime = now
                ic.commitText(" ", 1)
                updateShiftForCursor(currentInputEditorInfo)
                refreshKeyboardView()
            }

            KeyActionType.SHIFT -> {
                val now = System.currentTimeMillis()
                shiftState = when (shiftState) {
                    ShiftState.OFF -> {
                        lastShiftTapTime = now
                        ShiftState.SINGLE_CAP
                    }
                    ShiftState.SINGLE_CAP -> {
                        if (now - lastShiftTapTime < 380L) {
                            ShiftState.CAPS_LOCK
                        } else {
                            ShiftState.OFF
                        }
                    }
                    ShiftState.CAPS_LOCK -> ShiftState.OFF
                }
                refreshKeyboardView()
            }

            KeyActionType.BACKSPACE -> {
                performBackspace()
                updateShiftForCursor(currentInputEditorInfo)
                refreshKeyboardView()
            }

            KeyActionType.ENTER -> {
                handleEnterKey()
            }

            KeyActionType.SWITCH_SYMBOLS_1 -> {
                currentLayer = KeyboardLayer.SYMBOLS_1
                refreshKeyboardView()
            }

            KeyActionType.SWITCH_SYMBOLS_2 -> {
                currentLayer = KeyboardLayer.SYMBOLS_2
                refreshKeyboardView()
            }

            KeyActionType.SWITCH_LETTERS -> {
                currentLayer = KeyboardLayer.LETTERS
                refreshKeyboardView()
            }

            KeyActionType.OPEN_EMOJI -> {
                switchPanel(PanelMode.EMOJI)
            }
        }
    }

    private fun commitTextWithAutoCap(text: String) {
        val ic = currentInputConnection ?: return
        ic.commitText(text, 1)
        if (shiftState == ShiftState.SINGLE_CAP) {
            shiftState = ShiftState.OFF
        }
        if (text == "." || text == "!" || text == "?") {
            // Wait until space or next char for sentence cap
        } else {
            updateShiftForCursor(currentInputEditorInfo)
        }
        refreshKeyboardView()
    }

    private fun performBackspace() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            ic.deleteSurroundingText(1, 0)
        }
    }

    private fun moveCursorBy(delta: Int) {
        val ic = currentInputConnection ?: return
        val keyCode = if (delta < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        val steps = kotlin.math.abs(delta).coerceAtMost(5)
        repeat(steps) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }

    private fun handleEnterKey() {
        val ic = currentInputConnection ?: return
        val editorInfo = currentInputEditorInfo
        val imeOptions = editorInfo?.imeOptions ?: 0
        val imeAction = imeOptions and EditorInfo.IME_MASK_ACTION
        val noEnterAction = (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0

        if (!noEnterAction && imeAction != EditorInfo.IME_ACTION_NONE && imeAction != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(imeAction)
        } else {
            ic.commitText("\n", 1)
            updateShiftForCursor(editorInfo)
            refreshKeyboardView()
        }
    }

    private fun updateShiftForCursor(editorInfo: EditorInfo?) {
        if (shiftState == ShiftState.CAPS_LOCK) return
        val cfg = preferences.config.value
        if (!cfg.autoCapitalize) {
            shiftState = ShiftState.OFF
            return
        }
        val ic = currentInputConnection ?: return
        val inputType = editorInfo?.inputType ?: 0
        if (inputType == 0) {
            shiftState = ShiftState.OFF
            return
        }
        val capsMode = ic.getCursorCapsMode(inputType)
        shiftState = if (capsMode != 0) ShiftState.SINGLE_CAP else ShiftState.OFF
    }

    private fun resolveEnterLabel(): String {
        val editorInfo = currentInputEditorInfo ?: return "↵"
        val imeOptions = editorInfo.imeOptions
        val noEnterAction = (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (noEnterAction) return "↵"
        return when (imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> "Search"
            EditorInfo.IME_ACTION_SEND -> "Send"
            EditorInfo.IME_ACTION_NEXT -> "Next"
            EditorInfo.IME_ACTION_GO -> "Go"
            EditorInfo.IME_ACTION_DONE -> "Done"
            else -> "↵"
        }
    }

    private fun refreshKeyboardView() {
        keyboardView?.updateState(
            newConfig = preferences.config.value,
            layer = currentLayer,
            shiftState = shiftState,
            enterLabel = resolveEnterLabel()
        )
    }

    private fun applyThemeAndConfig(cfg: KeyboardConfig) {
        val colors = cfg.resolveColors()
        val density = resources.displayMetrics.density

        rootView?.setBackgroundColor(colors.backgroundColor)
        toolbarView?.setBackgroundColor(colors.toolbarColor)

        ivClipboardToolbarIcon?.setColorFilter(colors.keyTextColor)
        tvClipboardToolbarLabel?.setTextColor(colors.keyTextColor)
        tvClipboardBadge?.setTextColor(colors.accentTextColor)
        tvClipboardBadge?.background = GradientDrawable().apply {
            setColor(colors.accentColor)
            cornerRadius = 9f * density
        }

        btnEmojiToolbar?.setColorFilter(colors.keyTextColor)
        btnThemeToolbar?.setColorFilter(colors.keyTextColor)
        btnSettingsToolbar?.setColorFilter(colors.keyTextColor)
        btnHideToolbar?.setColorFilter(colors.keyTextColor)

        tvClipHint?.setTextColor(colors.secondaryTextColor)
        tvClipEmpty?.setTextColor(colors.secondaryTextColor)
        btnPasteAllEntries?.setTextColor(colors.accentTextColor)
        btnPasteAllEntries?.background = GradientDrawable().apply {
            setColor(colors.accentColor)
            cornerRadius = 8f * density
        }
        btnClipSearch?.setTextColor(colors.accentColor)
        btnClipClear?.setTextColor(Color.parseColor("#F87171"))
        btnClipBack?.setTextColor(colors.keyTextColor)
        btnClipBack?.background = GradientDrawable().apply {
            setColor(colors.specialKeyColor)
            cornerRadius = 8f * density
        }

        btnPickerBack?.setTextColor(colors.keyTextColor)
        btnPickerBack?.background = GradientDrawable().apply {
            setColor(colors.specialKeyColor)
            cornerRadius = 8f * density
        }
        tvPickerTitle?.setTextColor(colors.keyTextColor)
        tvPickerFilterLabel?.setTextColor(colors.secondaryTextColor)
        btnPickerPasteAll?.setTextColor(colors.accentTextColor)
        btnPickerPasteAll?.background = GradientDrawable().apply {
            setColor(colors.accentColor)
            cornerRadius = 8f * density
        }
        btnPickerAbc?.setTextColor(colors.keyTextColor)
        btnPickerAbc?.background = GradientDrawable().apply {
            setColor(colors.specialKeyColor)
            cornerRadius = 8f * density
        }
        pickerDigitsContainer?.let { container ->
            for (i in 0 until container.childCount) {
                val child = container.getChildAt(i) as? TextView ?: continue
                child.setTextColor(colors.keyTextColor)
                child.background = GradientDrawable().apply {
                    setColor(colors.keyColor)
                    cornerRadius = 6f * density
                }
            }
        }

        clipboardAdapter?.updateTheme(colors)
        singleNumberAdapter?.updateTheme(colors)
        styleClipboardFilterChips(cfg)
        styleEmojiTabs(cfg)
        applyToolbarButtonHighlights(cfg)
        refreshKeyboardView()
    }

    private fun applyToolbarButtonHighlights(cfg: KeyboardConfig) {
        val colors = cfg.resolveColors()
        val density = resources.displayMetrics.density

        btnToolbarClipboard?.background = GradientDrawable().apply {
            setColor(if (currentPanel == PanelMode.CLIPBOARD) colors.keyPressedColor else colors.keyColor)
            cornerRadius = 10f * density
            if (currentPanel == PanelMode.CLIPBOARD) {
                setStroke((1.5f * density).toInt(), colors.accentColor)
            }
        }
        btnEmojiToolbar?.setColorFilter(
            if (currentPanel == PanelMode.EMOJI) colors.accentColor else colors.keyTextColor
        )
    }

    private fun styleClipboardFilterChips(cfg: KeyboardConfig) {
        val colors = cfg.resolveColors()
        val density = resources.displayMetrics.density
        val mapping = listOf(
            tvFilterAll to ClipboardFilterMode.ALL,
            tvFilterPhones to ClipboardFilterMode.PHONE_NUMBERS,
            tvFilterPinned to ClipboardFilterMode.PINNED
        )
        mapping.forEach { (tv, mode) ->
            val selected = currentFilterMode == mode
            tv?.setTextColor(if (selected) colors.accentTextColor else colors.keyTextColor)
            tv?.background = GradientDrawable().apply {
                setColor(if (selected) colors.accentColor else colors.keyColor)
                cornerRadius = 14f * density
            }
        }
    }

    private fun styleEmojiTabs(cfg: KeyboardConfig) {
        val colors = cfg.resolveColors()
        val density = resources.displayMetrics.density
        val mapping = listOf(
            tabSmileys to EmojiCategory.SMILEYS,
            tabGestures to EmojiCategory.GESTURES,
            tabHearts to EmojiCategory.HEARTS,
            tabObjects to EmojiCategory.OBJECTS
        )
        mapping.forEach { (tv, cat) ->
            val selected = currentEmojiCategory == cat
            tv?.setTextColor(if (selected) colors.accentTextColor else colors.keyTextColor)
            tv?.background = GradientDrawable().apply {
                setColor(if (selected) colors.accentColor else colors.keyColor)
                cornerRadius = 8f * density
            }
        }

        btnEmojiAbc?.setTextColor(colors.keyTextColor)
        btnEmojiAbc?.background = GradientDrawable().apply {
            setColor(colors.specialKeyColor)
            cornerRadius = 8f * density
        }
        btnEmojiBackspace?.setTextColor(colors.keyTextColor)
        btnEmojiBackspace?.background = GradientDrawable().apply {
            setColor(colors.specialKeyColor)
            cornerRadius = 8f * density
        }
    }

    private fun updateClipboardUi() {
        tvClipboardBadge?.text = cachedEntries.size.toString()
        val filtered = repository.filterEntries(cachedEntries, "", currentFilterMode)
        clipboardAdapter?.updateNowMillis(System.currentTimeMillis())
        clipboardAdapter?.submitList(filtered)
        tvClipEmpty?.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        btnPasteAllEntries?.visibility = if (filtered.size >= 2) View.VISIBLE else View.GONE
        btnPasteAllEntries?.text = "Paste All (${filtered.size})"
        tvClipHint?.text = if (filtered.size >= 2) {
            "Tap Paste for 1 item • Paste All (${filtered.size}) • Swipe or 🗑 to delete"
        } else {
            "Paste keeps item saved (${ClipboardRepository.RETENTION_HOURS}h retention) • Swipe or 🗑 to delete"
        }
        styleClipboardFilterChips(preferences.config.value)
    }

    private fun playFeedback(isSpecial: Boolean) {
        val cfg = preferences.config.value
        if (cfg.soundEnabled) {
            val effect = if (isSpecial) AudioManager.FX_KEYPRESS_RETURN else AudioManager.FX_KEYPRESS_STANDARD
            audioManager?.playSoundEffect(effect, cfg.soundVolume.coerceIn(0.05f, 1.0f))
        }
        if (cfg.vibrationEnabled) {
            val duration = cfg.vibrationDurationMs.toLong().coerceIn(8L, 80L)
            runCatching {
                vibrator?.vibrate(
                    VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            }
        }
    }

    private fun openMainAppTab(tab: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_OPEN_TAB, tab)
        }
        startActivity(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
