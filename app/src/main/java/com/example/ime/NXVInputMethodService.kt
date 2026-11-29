package com.example.ime

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.MainActivity
import com.example.NXVApplication
import com.example.data.entity.ClipboardItem
import com.example.data.entity.SavedCredential
import com.example.data.preferences.KeyboardSettings
import com.example.keyboard.KeyboardMode
import com.example.keyboard.ShiftState
import com.example.language.avro.AvroPhoneticEngine
import com.example.suggestion.SuggestionEngine
import com.example.suggestion.SuggestionItem
import com.example.downloader.tiktok.TikTokDownloadManager
import com.example.sticker.StickerItem
import com.example.sticker.StickerManager
import com.example.ui.keyboard.AutoSavePromptData
import com.example.ui.keyboard.KeyboardRootView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

class NXVInputMethodService : InputMethodService(),
    LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val inputConnectionManager = InputConnectionManager()
    private val avroEngine = AvroPhoneticEngine()
    private lateinit var suggestionEngine: SuggestionEngine
    private lateinit var feedbackManager: FeedbackManager
    private lateinit var stickerManager: StickerManager
    private var currentEditorInfo: EditorInfo? = null

    // Observable states
    private var currentMode by mutableStateOf(KeyboardMode.ENGLISH)
    private var shiftState by mutableStateOf(ShiftState.LOWERCASE)
    private var enterActionLabel by mutableStateOf("↵")
    private val isKeyboardVisibleState = MutableStateFlow(true)

    // Shift double-tap detection
    private var lastShiftTapTime = 0L
    private val DOUBLE_TAP_TIMEOUT_MS = 380L

    private val suggestionsState = MutableStateFlow<List<SuggestionItem>>(emptyList())
    private val clipboardItemsState = MutableStateFlow<List<ClipboardItem>>(emptyList())
    private val savedCredentialsState = MutableStateFlow<List<SavedCredential>>(emptyList())
    private val currentSettingsState = MutableStateFlow(KeyboardSettings())

    private var autoSavePromptState by mutableStateOf<AutoSavePromptData?>(null)

    // Password & account detection tracking
    private var currentPackageName: String = ""
    private var currentAppName: String = ""
    private var lastObservedUsername: String = ""
    private var currentPasswordBuffer = StringBuilder()
    private var isCurrentFieldPassword: Boolean = false
    private var isLatinOnlyField: Boolean = false
    private var learningAllowed: Boolean = true
    private var appliedLanguage: String? = null
    private var pendingLanguageWrites = 0
    private var lastLoggedText = ""
    private var lastSyncedClipText: String? = null
    private var hideJob: Job? = null
    private var suggestionJob: Job? = null

    // Avro composing buffer
    private val avroRawBuffer = StringBuilder()

    // Spacebar cursor navigation state
    private var accumulatedCursorDrag = 0f
    private val cursorStepPx = 28f

    // Context tracking for bigram predictions
    private var lastCommittedWord: String? = null

    private var clipboardManager: ClipboardManager? = null
    private val clipChangedListener = ClipboardManager.OnPrimaryClipChangedListener {
        syncSystemClipboard(force = true)
    }

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)

        feedbackManager = FeedbackManager(this)
        stickerManager = StickerManager.getInstance(this)
        val app = application as? NXVApplication ?: NXVApplication.instance
        suggestionEngine = SuggestionEngine(app.repository, this)

        // Initialize ClipboardManager listener to capture copied text fragments
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        try {
            clipboardManager?.addPrimaryClipChangedListener(clipChangedListener)
        } catch (_: Exception) {}
        syncSystemClipboard()

        // Observe Settings
        serviceScope.launch {
            app.preferences.settingsFlow.collectLatest { settings ->
                currentSettingsState.value = settings
                // Only touch the keyboard mode when the language really changed.
                // Other emissions (open counter, theme, vibration...) must not reset panels/field modes.
                if (pendingLanguageWrites == 0 && settings.currentLanguage != appliedLanguage) {
                    updateModeForLanguage(settings.currentLanguage)
                }
            }
        }

        // Observe Clipboard
        serviceScope.launch {
            app.repository.clipboardItems.collectLatest { items ->
                clipboardItemsState.value = items
            }
        }

        // Observe Credentials
        serviceScope.launch {
            app.repository.savedCredentials.collectLatest { creds ->
                savedCredentialsState.value = creds
            }
        }
    }

    override fun onInitializeInterface() {
        super.onInitializeInterface()
        window?.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeViewModelStoreOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
        }
    }

    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return true
    }

    override fun onEvaluateFullscreenMode(): Boolean {
        return false
    }

    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean {
        return true
    }

    private fun cancelPendingHide() {
        hideJob?.cancel()
        hideJob = null
        isHiding = false
        isKeyboardVisibleState.value = true
    }

    override fun onWindowShown() {
        super.onWindowShown()
        cancelPendingHide()
        syncSystemClipboard()
        if (!lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        }
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        // Increment keyboard open count
        serviceScope.launch {
            val app = application as? NXVApplication ?: NXVApplication.instance
            app.preferences.incrementKeyboardOpenCount()
        }
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        }
    }

    private var isHiding = false

    override fun hideWindow() {
        if (isHiding) {
            super.hideWindow()
            return
        }
        isHiding = true
        hideJob = serviceScope.launch {
            isKeyboardVisibleState.value = false
            delay(300L) // Let slide-down exit animation complete
            isHiding = false
            super.hideWindow()
        }
    }

    private var inputComposeView: ComposeView? = null

    override fun onCreateInputView(): View {
        if (!lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.CREATED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        }
        if (!lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        }
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        window?.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeViewModelStoreOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
        }

        val composeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(this@NXVInputMethodService))
            setViewTreeLifecycleOwner(this@NXVInputMethodService)
            setViewTreeViewModelStoreOwner(this@NXVInputMethodService)
            setViewTreeSavedStateRegistryOwner(this@NXVInputMethodService)
            setContent {
                val settings by currentSettingsState.collectAsState()
                val suggestions by suggestionsState.collectAsState()
                val clipboardItems by clipboardItemsState.collectAsState()
                val savedCredentials by savedCredentialsState.collectAsState()
                val isKeyboardVisible by isKeyboardVisibleState.collectAsState()

                AnimatedVisibility(
                    visible = isKeyboardVisible,
                    enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
                ) {
                    KeyboardRootView(
                    settings = settings,
                    currentMode = currentMode,
                    shiftState = shiftState,
                    suggestions = suggestions,
                    clipboardItems = clipboardItems,
                    savedCredentials = savedCredentials,
                    autoSavePrompt = autoSavePromptState,
                    enterLabel = enterActionLabel,
                    feedbackManager = feedbackManager,
                    onCharTyped = { char -> handleCharTyped(char) },
                    onDelete = { handleDelete() },
                    onSpace = { handleSpace() },
                    onSpaceDrag = { delta -> handleSpaceDrag(delta) },
                    onEnter = { handleEnter() },
                    onShiftToggle = { handleShiftToggle() },
                    onModeSwitch = { mode ->
                        commitAvroBuffer()
                        if (mode == KeyboardMode.CLIPBOARD) {
                            syncSystemClipboard()
                        }
                        currentMode = mode
                    },
                    onLanguageCycle = { cycleLanguage() },
                    onLanguageSelected = { lang -> selectLanguage(lang) },
                    onSuggestionClicked = { item -> handleSuggestionClicked(item) },
                    onPasteClipboard = { text, returnToKeyboard -> handlePaste(text, returnToKeyboard) },
                    onTogglePinClipboard = { item ->
                        serviceScope.launch {
                            val app = application as? NXVApplication ?: NXVApplication.instance
                            app.repository.togglePinClipboardItem(item)
                        }
                    },
                    onDeleteClipboard = { id ->
                        serviceScope.launch {
                            val app = application as? NXVApplication ?: NXVApplication.instance
                            app.repository.deleteClipboardItem(id)
                        }
                    },
                    onClearClipboard = {
                        serviceScope.launch {
                            val app = application as? NXVApplication ?: NXVApplication.instance
                            app.repository.clearClipboard()
                        }
                    },
                    onSyncClipboard = { syncSystemClipboard() },
                    onStickerSelected = { sticker ->
                        commitAvroBuffer()
                        stickerManager.sendSticker(sticker, currentInputConnection, currentEditorInfo)
                    },
                    onSaveCredential = { service, user, pass ->
                        serviceScope.launch {
                            val app = application as? NXVApplication ?: NXVApplication.instance
                            app.repository.saveCredential(
                                serviceName = service,
                                username = user,
                                password = pass,
                                packageName = currentPackageName
                            )
                        }
                    },
                    onDeleteCredential = { id ->
                        serviceScope.launch {
                            val app = application as? NXVApplication ?: NXVApplication.instance
                            app.repository.deleteCredential(id)
                        }
                    },
                    onTogglePinCredential = { cred ->
                        serviceScope.launch {
                            val app = application as? NXVApplication ?: NXVApplication.instance
                            app.repository.togglePinCredential(cred)
                        }
                    },
                    onMoveCursorUp = { isSelecting -> commitAvroBuffer(); inputConnectionManager.moveCursorUp(isSelecting) },
                    onMoveCursorDown = { isSelecting -> commitAvroBuffer(); inputConnectionManager.moveCursorDown(isSelecting) },
                    onMoveCursorLeft = { isSelecting -> commitAvroBuffer(); inputConnectionManager.moveCursorLeft(isSelecting) },
                    onMoveCursorRight = { isSelecting -> commitAvroBuffer(); inputConnectionManager.moveCursorRight(isSelecting) },
                    onMoveToStartOfLine = { isSelecting -> commitAvroBuffer(); inputConnectionManager.moveToStartOfLine(isSelecting) },
                    onMoveToEndOfLine = { isSelecting -> commitAvroBuffer(); inputConnectionManager.moveToEndOfLine(isSelecting) },
                    onSelectAll = { commitAvroBuffer(); inputConnectionManager.selectAll() },
                    onCopyText = { commitAvroBuffer(); inputConnectionManager.copyText() },
                    onPasteText = { commitAvroBuffer(); inputConnectionManager.pasteText() },
                    onCutText = { commitAvroBuffer(); inputConnectionManager.cutText() },
                    onUndoText = { commitAvroBuffer(); inputConnectionManager.undo() },
                    onRedoText = { commitAvroBuffer(); inputConnectionManager.redo() },
                    onMoveCursorWordLeft = { isSelecting -> commitAvroBuffer(); inputConnectionManager.moveCursorWordLeft(isSelecting) },
                    onMoveCursorWordRight = { isSelecting -> commitAvroBuffer(); inputConnectionManager.moveCursorWordRight(isSelecting) },
                    onOpenSettings = {
                        val intent = Intent(this@NXVInputMethodService, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        startActivity(intent)
                    },
                    onOpenThemes = {
                        val intent = Intent(this@NXVInputMethodService, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                            putExtra("NAVIGATE_TO", "THEME_LIBRARY")
                        }
                        startActivity(intent)
                    },
                    onUpdateTheme = { theme ->
                        serviceScope.launch {
                            val app = application as? NXVApplication ?: NXVApplication.instance
                            app.preferences.updateTheme(theme)
                        }
                    },
                    onToggleVibration = { enabled ->
                        serviceScope.launch {
                            val app = application as? NXVApplication ?: NXVApplication.instance
                            app.preferences.updateVibrationEnabled(enabled)
                        }
                    },
                    onToggleSound = { enabled ->
                        serviceScope.launch {
                            val app = application as? NXVApplication ?: NXVApplication.instance
                            app.preferences.updateSoundEnabled(enabled)
                        }
                    },
                    onUpdateOneHanded = { mode ->
                        serviceScope.launch {
                            val app = application as? NXVApplication ?: NXVApplication.instance
                            app.preferences.updateOneHandedMode(mode)
                        }
                    },
                    onUpdateOneHandedHeightDp = { height ->
                        serviceScope.launch {
                            val app = application as? NXVApplication ?: NXVApplication.instance
                            app.preferences.updateOneHandedHeightDp(height)
                        }
                    },
                    onUpdateOneHandedTheme = { theme ->
                        serviceScope.launch {
                            val app = application as? NXVApplication ?: NXVApplication.instance
                            app.preferences.updateOneHandedTheme(theme)
                        }
                    },
                    onUpdateOneHandedRotateText = { rotate ->
                        serviceScope.launch {
                            val app = application as? NXVApplication ?: NXVApplication.instance
                            app.preferences.updateOneHandedRotateText(rotate)
                        }
                    },
                    onUpdateOneHandedArcScale = { scale ->
                        serviceScope.launch {
                            val app = application as? NXVApplication ?: NXVApplication.instance
                            app.preferences.updateOneHandedArcScale(scale)
                        }
                    },
                    onUpdateOneHandedShowSuggestions = { show ->
                        serviceScope.launch {
                            val app = application as? NXVApplication ?: NXVApplication.instance
                            app.preferences.updateOneHandedShowSuggestions(show)
                        }
                    },
                    onUpdateOneHandedKeyStyle = { style ->
                        serviceScope.launch {
                            val app = application as? NXVApplication ?: NXVApplication.instance
                            app.preferences.updateOneHandedKeyStyle(style)
                        }
                    },
                    onVoiceLiveInput = { text, isFinal ->
                        commitAvroBuffer()
                        if (text.isEmpty() && isFinal) {
                            inputConnectionManager.finishComposing()
                        } else if (isFinal) {
                            inputConnectionManager.finishComposing(text)
                            inputConnectionManager.commitText(" ")
                            refreshSuggestions()
                        } else {
                            inputConnectionManager.setComposing(text, text)
                        }
                    }
                )
                }
            }
        }

        inputComposeView = composeView
        attachLifecycleOwners(composeView)
        return composeView
    }

    private fun attachLifecycleOwners(view: View?) {
        window?.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeViewModelStoreOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
        }
        view?.let { v ->
            v.setViewTreeLifecycleOwner(this)
            v.setViewTreeViewModelStoreOwner(this)
            v.setViewTreeSavedStateRegistryOwner(this)
        }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        if (!lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.CREATED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        }
        if (!lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        }
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        currentEditorInfo = info
        attachLifecycleOwners(inputComposeView)
        if (!lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        cancelPendingHide()
        inputConnectionManager.update(currentInputConnection, info)
        avroRawBuffer.clear()
        lastCommittedWord = null
        accumulatedCursorDrag = 0f
        isLatinOnlyField = inputConnectionManager.isLatinOnlyField()
        learningAllowed = !inputConnectionManager.isPersonalizedLearningBlocked()

        // Extract package & app name
        val pkg = info?.packageName ?: ""
        if (pkg.isNotBlank() && pkg != currentPackageName) {
            currentPackageName = pkg
            lastObservedUsername = ""
            currentAppName = try {
                val pm = packageManager
                val appInfo = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(appInfo).toString()
            } catch (_: Exception) {
                pkg.substringAfterLast('.').replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
        }

        isCurrentFieldPassword = inputConnectionManager.isPasswordField()
        currentPasswordBuffer.clear()
        if (isCurrentFieldPassword) {
            shiftState = ShiftState.LOWERCASE
        } else {
            val capsFlags = (info?.inputType ?: 0) and InputType.TYPE_MASK_FLAGS
            val isCapCharacters = (capsFlags and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) != 0
            val isCapSentences = (capsFlags and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) != 0
            val isCapWords = (capsFlags and InputType.TYPE_TEXT_FLAG_CAP_WORDS) != 0
            val settings = currentSettingsState.value

            if (isCapCharacters) {
                shiftState = ShiftState.CAPS_LOCK
            } else if (settings.autoCapitalization && (isCapSentences || isCapWords)) {
                shiftState = ShiftState.SHIFT_ONCE
            } else {
                shiftState = ShiftState.LOWERCASE
            }
        }

        enterActionLabel = inputConnectionManager.getEnterActionLabel()

        // Adapt layout to input field
        updateModeForLanguage(currentSettingsState.value.currentLanguage)

        // Safe clipboard capture
        syncSystemClipboard()

        // Refresh suggestions
        refreshSuggestions()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        if (canLogTypedText()) {
            val fullText = inputConnectionManager.getTextBeforeCursor(500).trim()
            logTypedText(fullText)
        }
        commitAvroBuffer()
        checkAndOfferPasswordSave()
        inputConnectionManager.clearComposing()
        avroRawBuffer.clear()
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            clipboardManager?.removePrimaryClipChangedListener(clipChangedListener)
        } catch (_: Exception) {}
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
        serviceScope.cancel()
    }

    private fun canLogTypedText(): Boolean =
        learningAllowed && !isCurrentFieldPassword && currentSettingsState.value.typingLogEnabled

    private fun logTypedText(text: String) {
        if (text.length < 8 || text == lastLoggedText) return
        lastLoggedText = text
        val appName = currentAppName
        serviceScope.launch {
            val app = application as? NXVApplication ?: NXVApplication.instance
            app.repository.recordLongText(text, appName)
        }
    }

    /**
     * Field-aware mode: number/phone fields get NUMBERS, password/email/URL fields are forced to the
     * Latin layout (no Avro/Bangla conversion), everything else follows the chosen language.
     */
    private fun updateModeForLanguage(lang: String) {
        appliedLanguage = lang
        currentMode = when {
            inputConnectionManager.isNumberOnlyField() -> KeyboardMode.NUMBERS
            isLatinOnlyField -> KeyboardMode.ENGLISH
            else -> when (lang.lowercase()) {
                "bangla" -> {
                    if (shiftState == ShiftState.SHIFT_ONCE) {
                        shiftState = ShiftState.LOWERCASE
                    }
                    KeyboardMode.BANGLA
                }
                "avro" -> KeyboardMode.AVRO
                else -> KeyboardMode.ENGLISH
            }
        }
    }

    fun handleSpaceDrag(dragAmountX: Float) {
        commitAvroBuffer()
        accumulatedCursorDrag += dragAmountX
        val steps = (accumulatedCursorDrag / cursorStepPx).toInt()
        if (steps != 0) {
            inputConnectionManager.moveCursor(steps)
            accumulatedCursorDrag -= steps * cursorStepPx
        }
    }

    private fun handleCharTyped(char: String) {
        val isLetter = char.length == 1 && char[0].isLetter()
        val effectiveChar = if (isLetter) {
            if (shiftState.isUppercase) char.uppercase() else char.lowercase()
        } else {
            char
        }

        if (isCurrentFieldPassword) {
            currentPasswordBuffer.append(effectiveChar)
        } else {
            // Track username only from fields that really are email/username fields (BUG-05)
            if (inputConnectionManager.isEmailOrAccountField()) {
                val fieldText = (inputConnectionManager.getTextBeforeCursor(100) + effectiveChar).trim()
                if (fieldText.contains("@") || fieldText.length >= 3) {
                    lastObservedUsername = fieldText
                }
            }
            // Track letter typing analytics (never in blocked/private fields)
            if (learningAllowed) {
                serviceScope.launch {
                    val app = application as? NXVApplication ?: NXVApplication.instance
                    app.repository.recordLetterTyped(effectiveChar)
                }
            }
        }

        if (currentMode == KeyboardMode.AVRO) {
            val isNonAscii = effectiveChar.any { it.code >= 128 } // emoji, Bangla punctuation, etc.
            val isPunctuationOrSymbol = isNonAscii ||
                effectiveChar in listOf(",", ";", ":", "!", "?", "\"", "'", "\n", "\t")
            if (effectiveChar == "." || effectiveChar == "|") {
                // '|' is always danda; '.' becomes danda only right after a Bangla word (not digits / decimals / URLs)
                val raw = avroRawBuffer.toString()
                val isDanda = effectiveChar == "|" || (raw.any { it.isLetter() } && raw.none { it.isDigit() })
                commitAvroBuffer()
                inputConnectionManager.commitText(if (isDanda) "।" else ".")
                refreshSuggestions()
            } else if (isPunctuationOrSymbol) {
                commitAvroBuffer()
                inputConnectionManager.commitText(effectiveChar)
                refreshSuggestions()
            } else {
                avroRawBuffer.append(effectiveChar)
                val converted = avroEngine.convertWord(avroRawBuffer.toString())
                inputConnectionManager.setComposing(converted, avroRawBuffer.toString())
                refreshSuggestions()
            }
        } else {
            inputConnectionManager.commitText(effectiveChar)
            refreshSuggestions()
        }

        // Single tap shift returns to LOWERCASE only after typing an alphabetic letter.
        // Numbers, symbols, punctuation and emoji do NOT change shift state.
        // CAPS_LOCK and MANUAL_UPPERCASE remain active until explicitly toggled off.
        // Bangla vowel signs / marks are not "letters" for Char.isLetter(), so count the whole Bangla block
        val isBanglaSign = char.isNotEmpty() && char.all { it.code in 0x0980..0x09FF } && !char[0].isDigit()
        if ((isLetter || isBanglaSign) && shiftState == ShiftState.SHIFT_ONCE) {
            shiftState = ShiftState.LOWERCASE
            lastShiftTapTime = 0L
        }
    }

    private fun handleDelete() {
        if (isCurrentFieldPassword && currentPasswordBuffer.isNotEmpty()) {
            currentPasswordBuffer.deleteCharAt(currentPasswordBuffer.length - 1)
        }

        if (currentMode == KeyboardMode.AVRO && avroRawBuffer.isNotEmpty()) {
            avroRawBuffer.deleteCharAt(avroRawBuffer.length - 1)
            if (avroRawBuffer.isEmpty()) {
                inputConnectionManager.clearComposing()
            } else {
                val converted = avroEngine.convertWord(avroRawBuffer.toString())
                inputConnectionManager.setComposing(converted, avroRawBuffer.toString())
            }
            refreshSuggestions()
        } else {
            inputConnectionManager.handleDelete()
            refreshSuggestions()
        }
    }

    private fun handleSpace() {
        accumulatedCursorDrag = 0f
        if (currentMode == KeyboardMode.AVRO && avroRawBuffer.isNotEmpty()) {
            val raw = avroRawBuffer.toString()
            val converted = avroEngine.convertWord(raw)
            inputConnectionManager.finishComposing(converted)
            avroRawBuffer.clear()
            if (learningAllowed) {
                learnWord(converted, "bn")
                suggestionEngine.nextWordPredictor.recordBigram(lastCommittedWord, converted)
                lastCommittedWord = converted
            }
        } else if (learningAllowed) {
            val currentWord = inputConnectionManager.getCurrentWordBeforeCursor()
            if (currentWord.isNotEmpty()) {
                val locale = if (currentMode == KeyboardMode.ENGLISH) "en" else "bn"
                learnWord(currentWord, locale)
                suggestionEngine.nextWordPredictor.recordBigram(lastCommittedWord, currentWord)
                lastCommittedWord = currentWord
            }
        }

        inputConnectionManager.commitText(" ")
        refreshSuggestions()
    }

    private fun handleEnter() {
        if (currentMode == KeyboardMode.AVRO && avroRawBuffer.isNotEmpty()) {
            val raw = avroRawBuffer.toString()
            val converted = avroEngine.convertWord(raw)
            inputConnectionManager.finishComposing(converted)
            avroRawBuffer.clear()
            if (learningAllowed) {
                learnWord(converted, "bn")
                suggestionEngine.nextWordPredictor.recordBigram(lastCommittedWord, converted)
                lastCommittedWord = converted
            }
        }
        if (canLogTypedText()) {
            logTypedText(inputConnectionManager.getTextBeforeCursor(400).trim())
        }
        checkAndOfferPasswordSave()
        inputConnectionManager.handleEnter()
        refreshSuggestions()
    }

    private fun checkAndOfferPasswordSave() {
        if (isCurrentFieldPassword && currentPasswordBuffer.length >= 3) {
            val passToSave = currentPasswordBuffer.toString()
            val serviceName = currentAppName.ifBlank { "Account" }
            val username = lastObservedUsername
            val pkg = currentPackageName

            autoSavePromptState = AutoSavePromptData(
                serviceName = serviceName,
                username = username,
                password = passToSave,
                onConfirmSave = {
                    serviceScope.launch {
                        val app = application as? NXVApplication ?: NXVApplication.instance
                        app.repository.saveCredential(
                            serviceName = serviceName,
                            username = username,
                            password = passToSave,
                            packageName = pkg
                        )
                    }
                    autoSavePromptState = null
                },
                onDismiss = {
                    autoSavePromptState = null
                }
            )
            currentPasswordBuffer.clear()
        }
    }

    fun handleShiftToggle() {
        val now = System.currentTimeMillis()
        shiftState = when (shiftState) {
            ShiftState.LOWERCASE -> {
                lastShiftTapTime = now
                ShiftState.SHIFT_ONCE
            }
            ShiftState.SHIFT_ONCE -> {
                if (now - lastShiftTapTime <= DOUBLE_TAP_TIMEOUT_MS) {
                    // Double tap within timeout enables CAPS LOCK
                    lastShiftTapTime = 0L
                    ShiftState.CAPS_LOCK
                } else {
                    // Tapped after delay cancels Shift, returns to LOWERCASE
                    lastShiftTapTime = 0L
                    ShiftState.LOWERCASE
                }
            }
            ShiftState.CAPS_LOCK, ShiftState.MANUAL_UPPERCASE -> {
                // Tapping Shift again disables Caps Lock / Manual Uppercase
                lastShiftTapTime = 0L
                ShiftState.LOWERCASE
            }
        }
    }

    fun setManualUppercase(enable: Boolean) {
        shiftState = if (enable) ShiftState.MANUAL_UPPERCASE else ShiftState.LOWERCASE
    }

    // Exposed helpers for testing
    internal fun getCurrentShiftState(): ShiftState = shiftState
    internal fun setCurrentShiftState(state: ShiftState) { shiftState = state }
    internal fun setLastShiftTapTimeForTest(time: Long) { lastShiftTapTime = time }

    private fun handleSuggestionClicked(item: SuggestionItem) {
        val replacement = item.replacementText

        if (item.isAutofill || isCurrentFieldPassword) {
            // Vault autofill: commit exactly the secret - no trailing space, no learning, no bigrams, no save prompt.
            commitAvroBuffer()
            inputConnectionManager.commitText(replacement)
            currentPasswordBuffer.clear()
            refreshSuggestions()
            return
        }

        inputConnectionManager.replaceCurrentWord(replacement)
        if (currentSettingsState.value.autoSpacing) {
            inputConnectionManager.commitText(" ")
        }
        avroRawBuffer.clear()

        if (learningAllowed) {
            val locale = if (currentMode == KeyboardMode.ENGLISH) "en" else "bn"
            learnWord(replacement, locale)
            suggestionEngine.nextWordPredictor.recordBigram(lastCommittedWord, replacement)
            lastCommittedWord = replacement
        }
        refreshSuggestions()
    }

    private fun handlePaste(text: String, returnToKeyboard: Boolean = true) {
        commitAvroBuffer()
        TikTokDownloadManager.getInstance(this).onClipboardUpdated(text)
        inputConnectionManager.commitText(text)
        if (returnToKeyboard) {
            updateModeForLanguage(currentSettingsState.value.currentLanguage)
        }
    }

    private fun commitAvroBuffer() {
        if (avroRawBuffer.isNotEmpty()) {
            val converted = avroEngine.convertWord(avroRawBuffer.toString())
            inputConnectionManager.finishComposing(converted)
            avroRawBuffer.clear()
        }
    }

    private fun cycleLanguage() {
        commitAvroBuffer()
        val settings = currentSettingsState.value
        // Maintain consistent natural toggle order: English -> Bangla -> Avro -> English
        val orderedAll = listOf("english", "bangla", "avro")
        val active = orderedAll.filter { settings.activeLanguages.contains(it) }.ifEmpty { orderedAll }

        val currentIndex = active.indexOf((appliedLanguage ?: settings.currentLanguage).lowercase())
        val nextIndex = if (currentIndex == -1 || currentIndex >= active.size - 1) 0 else currentIndex + 1
        val nextLang = active[nextIndex]
        selectLanguage(nextLang)
    }

    private fun selectLanguage(lang: String) {
        commitAvroBuffer()
        updateModeForLanguage(lang) // synchronous, so a fast second tap cycles from the right language
        pendingLanguageWrites++
        serviceScope.launch {
            try {
                val app = application as? NXVApplication ?: NXVApplication.instance
                app.preferences.updateCurrentLanguage(lang)
            } finally {
                pendingLanguageWrites--
            }
            refreshSuggestions()
        }
    }

    private fun refreshSuggestions() {
        suggestionJob?.cancel()

        // Read everything that touches the InputConnection / UI state on the main thread first.
        val settings = currentSettingsState.value
        val isPass = inputConnectionManager.isPasswordField()
        val pkg = currentPackageName
        val appName = currentAppName
        val mode = currentMode
        val query = if (mode == KeyboardMode.AVRO && avroRawBuffer.isNotEmpty()) {
            avroRawBuffer.toString()
        } else {
            inputConnectionManager.getCurrentWordBeforeCursor()
        }
        val contextText = if (isPass || !settings.suggestionsEnabled) "" else inputConnectionManager.getTextBeforeCursor(120)
        val lang = when (mode) {
            KeyboardMode.AVRO -> "avro"
            KeyboardMode.BANGLA -> "bangla"
            else -> "english"
        }

        suggestionJob = serviceScope.launch {
            if (isPass) {
                // Password fields: no text prediction, only explicit 1-tap vault autofill.
                val app = application as? NXVApplication ?: NXVApplication.instance
                val matchingCreds = app.repository.getCredentialsForPackageOrQuery(
                    packageName = pkg,
                    query = appName
                )
                suggestionsState.value = matchingCreds.take(2).map { cred ->
                    val label = if (cred.username.isNotBlank()) {
                        "Fill: ${cred.username}"
                    } else {
                        "Fill ${cred.serviceName}"
                    }
                    SuggestionItem(
                        displayText = label,
                        replacementText = cred.password,
                        isPrimary = true,
                        isAutofill = true
                    )
                }
                return@launch
            }

            if (!settings.suggestionsEnabled || !learningAllowed && inputConnectionManager.isNumberOnlyField()) {
                suggestionsState.value = emptyList()
                return@launch
            }

            val list = withContext(Dispatchers.Default) {
                suggestionEngine.getSuggestions(
                    currentWord = query,
                    mode = lang,
                    contextTextBeforeCursor = contextText,
                    isPasswordField = false,
                    autoCorrectEnabled = settings.autoCorrection
                )
            }
            suggestionsState.value = list
        }
    }

    private fun learnWord(word: String, locale: String) {
        if (!learningAllowed || isCurrentFieldPassword) return
        serviceScope.launch {
            val app = application as? NXVApplication ?: NXVApplication.instance
            app.repository.learnWord(word, locale)
            app.repository.recordWordTyped(word, locale)
        }
    }

    /**
     * Mirrors the system clipboard into history.
     * - Only runs when the clip actually changed (so deleted/cleared items do not come back).
     * - Skips sensitive clips, URI/non-text clips and anything copied while in a password field.
     * - [force] is true only for a real "primary clip changed" callback.
     */
    internal fun syncSystemClipboard(force: Boolean = false) {
        try {
            val cm = clipboardManager ?: getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            if (!cm.hasPrimaryClip()) return
            val clipData = cm.primaryClip ?: return

            val isSensitive = clipData.description?.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true
            val texts = ArrayList<String>()
            for (i in 0 until clipData.itemCount) {
                val item = clipData.getItemAt(i) ?: continue
                val text = item.text?.toString() // plain text only: never coerce a content:// URI into text
                if (!text.isNullOrBlank()) texts.add(text)
            }
            val signature = texts.joinToString("\u0000")
            if (signature.isEmpty()) return
            if (!force && signature == lastSyncedClipText) return
            lastSyncedClipText = signature

            if (isSensitive || isCurrentFieldPassword) return

            texts.forEach { text ->
                TikTokDownloadManager.getInstance(this).onClipboardUpdated(text)
                serviceScope.launch {
                    val app = application as? NXVApplication ?: NXVApplication.instance
                    app.repository.addClipboardItem(text)
                }
            }
        } catch (_: Exception) {}
    }
}
