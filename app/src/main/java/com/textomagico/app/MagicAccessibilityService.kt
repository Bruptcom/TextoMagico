package com.textomagico.app

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

class MagicAccessibilityService : AccessibilityService() {

    private lateinit var windowManager: WindowManager
    private var bubbleView: View? = null
    private var popupView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    private var activeNode: AccessibilityNodeInfo? = null
    private var lastCapturedText: String = ""
    private var isPopupShowing = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private var shouldKeepListening = false
    private var accumulatedSpeech = StringBuilder()

    private val serviceScope = CoroutineScope(Dispatchers.Main + Job())

    override fun onServiceConnected() {
        super.onServiceConnected()
        System.setProperty("java.net.preferIPv4Stack", "true")
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        if (Settings.canDrawOverlays(this)) {
            showFloatingBubble()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (bubbleView == null && Settings.canDrawOverlays(this)) {
            showFloatingBubble()
        }

        val source = event.source ?: return
        if (source.isEditable) {
            activeNode = source
            val currentText = source.text?.toString() ?: ""
            if (currentText.isNotBlank()) {
                lastCapturedText = currentText
            }
        }
    }

    private fun getStatusBarHeight(): Int {
        val resourceId = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resourceId > 0) resources.getDimensionPixelSize(resourceId) else 0
    }

    private fun findTextAtPoint(targetX: Int, targetY: Int): String {
        val root = rootInActiveWindow ?: return ""
        val matches = mutableListOf<Pair<Int, String>>()

        fun traverse(node: AccessibilityNodeInfo?) {
            if (node == null) return
            val rect = Rect()
            node.getBoundsInScreen(rect)

            if (rect.contains(targetX, targetY)) {
                val txt = (node.text ?: node.contentDescription)?.toString()?.trim() ?: ""
                if (txt.isNotBlank()) {
                    val area = rect.width() * rect.height()
                    matches.add(Pair(area, txt))
                }
            }
            for (i in 0 until node.childCount) {
                traverse(node.getChild(i))
            }
        }

        traverse(root)
        return matches.minByOrNull { it.first }?.second ?: ""
    }

    private fun isPlaceholderText(node: AccessibilityNodeInfo?, raw: String): Boolean {
        val clean = raw.trim()
        if (clean.isEmpty()) return true
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && node?.isShowingHintText == true) {
            return true
        }
        val hint = node?.hintText?.toString()?.trim() ?: ""
        if (hint.isNotEmpty() && clean.equals(hint, ignoreCase = true)) return true
        val commonHints = listOf("mensagem", "digite uma mensagem", "escreva uma mensagem", "pergunte o que quiser", "pesquisar")
        return commonHints.contains(clean.lowercase())
    }

    private fun extractEditableText(): String {
        val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null) {
            activeNode = focused
            val txt = focused.text?.toString() ?: ""
            if (!isPlaceholderText(focused, txt)) {
                lastCapturedText = txt
                return txt
            } else {
                lastCapturedText = ""
                return ""
            }
        }
        val activeTxt = activeNode?.text?.toString() ?: ""
        if (!isPlaceholderText(activeNode, activeTxt)) {
            lastCapturedText = activeTxt
            return activeTxt
        }
        return ""
    }

    private fun showFloatingBubble() {
        if (bubbleView != null) return

        bubbleView = LayoutInflater.from(this).inflate(R.layout.floating_bubble, null)
        val rootFrame = bubbleView!!.findViewById<FrameLayout>(R.id.bubbleRoot)

        val metrics = DisplayMetrics()
        windowManager.defaultDisplay.getMetrics(metrics)
        val screenWidth = metrics.widthPixels
        val density = metrics.density

        bubbleParams = WindowManager.LayoutParams(
            (36 * density).toInt(),
            (54 * density).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = screenWidth - (36 * density).toInt()
            y = metrics.heightPixels / 3
        }

        rootFrame.setBackgroundResource(R.drawable.bg_bubble_half_right)

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false

        bubbleView!!.setOnTouchListener { _, event ->
            val params = bubbleParams ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    params.width = (54 * density).toInt()
                    rootFrame.setBackgroundResource(R.drawable.bg_bubble_circle)
                    windowManager.updateViewLayout(bubbleView, params)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 12 || abs(dy) > 12) isDragging = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    windowManager.updateViewLayout(bubbleView, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dropX = (params.x + (27 * density)).toInt()
                    val dropY = (params.y + (27 * density) + getStatusBarHeight()).toInt()

                    val marginZone = screenWidth * 0.18f
                    val droppedInCenter = dropX > marginZone && dropX < (screenWidth - marginZone)

                    snapToEdge(rootFrame, params, screenWidth, density)

                    if (droppedInCenter) {
                        val textUnderBubble = findTextAtPoint(dropX, dropY)
                        val textToUse = if (textUnderBubble.isNotBlank()) textUnderBubble else extractEditableText()
                        openPopupWindow(textToUse)
                    } else if (!isDragging) {
                        val textToUse = extractEditableText()
                        openPopupWindow(textToUse)
                    }
                    true
                }
                else -> false
            }
        }

        windowManager.addView(bubbleView, bubbleParams)
    }

    private fun snapToEdge(rootFrame: FrameLayout, params: WindowManager.LayoutParams, screenWidth: Int, density: Float) {
        val halfWidth = (36 * density).toInt()
        params.width = halfWidth
        if (params.x + (27 * density) < screenWidth / 2) {
            params.x = 0
            rootFrame.setBackgroundResource(R.drawable.bg_bubble_half_left)
        } else {
            params.x = screenWidth - halfWidth
            rootFrame.setBackgroundResource(R.drawable.bg_bubble_half_right)
        }
        windowManager.updateViewLayout(bubbleView, params)
    }

    private fun openPopupWindow(initialText: String) {
        if (isPopupShowing) return
        isPopupShowing = true

        popupView = LayoutInflater.from(this).inflate(R.layout.floating_popup, null)

        val metrics = DisplayMetrics()
        windowManager.defaultDisplay.getMetrics(metrics)
        val popupWidth = (metrics.widthPixels * 0.90).toInt()

        val popupParams = WindowManager.LayoutParams(
            popupWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        val edtPreview = popupView!!.findViewById<EditText>(R.id.edtPreviewText)
        val edtCustom = popupView!!.findViewById<EditText>(R.id.edtCustomPrompt)
        val txtStatus = popupView!!.findViewById<TextView>(R.id.txtStatus)

        edtPreview.setText(initialText)

        fun runAI(instruction: String, label: String) {
            val current = edtPreview.text.toString().trim()
            if (current.isBlank()) {
                Toast.makeText(this, "Digite ou puxe o balão sobre um texto", Toast.LENGTH_SHORT).show()
                return
            }
            val prefs = getSharedPreferences("TextoMagicoPrefs", Context.MODE_PRIVATE)
            val provider = prefs.getString("ai_provider", "gemini") ?: "gemini"
            val geminiKey = prefs.getString("gemini_api_key", "") ?: ""
            val groqKey = prefs.getString("groq_api_key", "") ?: ""
            val providerName = if (provider == "groq") "Groq" else "Gemini"

            txtStatus.text = "✨ $label com $providerName..."
            serviceScope.launch {
                val res = GeminiHelper.processTextWithProviders(provider, geminiKey, groqKey, current, instruction)
                res.onSuccess { newText ->
                    edtPreview.setText(newText)
                    txtStatus.text = "✅ Pronto! Revise ou insira"
                }.onFailure { err ->
                    txtStatus.text = "⚠️ ${err.message}"
                }
            }
        }

        popupView!!.findViewById<TextView>(R.id.btnCorrigir).setOnClickListener {
            runAI("Corrija ortografia, acentuação e gramática em português mantendo o sentido original.", "Corrigindo")
        }
        popupView!!.findViewById<TextView>(R.id.btnClareza).setOnClickListener {
            runAI("Reescreva o texto deixando-o mais claro, direto, educado e fácil de entender.", "Melhorando clareza")
        }
        popupView!!.findViewById<TextView>(R.id.btnSomar).setOnClickListener {
            val current = edtPreview.text.toString().trim()
            if (current.isBlank()) {
                Toast.makeText(this, "Digite ou puxe o balão sobre um orçamento", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val result = calculateBudgetLocally(current)
            edtPreview.setText(result)
            txtStatus.text = "✅ Total calculado na hora!"
        }
        popupView!!.findViewById<TextView>(R.id.btnEmoji).setOnClickListener {
            runAI("Corrija o texto e adicione emojis adequados e naturais para deixá-lo mais amigável.", "Adicionando emojis")
        }
        popupView!!.findViewById<TextView>(R.id.btnMelhorar).setOnClickListener {
            runAI("Aprimore a escrita deixando o texto mais profissional, persuasivo e bem estruturado.", "Aprimorando")
        }
        popupView!!.findViewById<TextView>(R.id.btnTraduzir).setOnClickListener {
            runAI("Se o texto estiver em português, traduza para inglês natural. Se estiver em outro idioma, traduza para português do Brasil.", "Traduzindo")
        }
        val btnMic = popupView!!.findViewById<TextView>(R.id.btnMicVoice)
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

        fun startContinuousListening() {
            if (!shouldKeepListening || !isPopupShowing) return
            shouldKeepListening = false
        speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 10000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 10000L)
            }

            speechRecognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListening = true
                    btnMic.text = "⏹️"
                    txtStatus.text = "🎙️ Gravando... toque em ⏹️ para parar"
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    isListening = false
                }
                override fun onError(error: Int) {
                    isListening = false
                    if (shouldKeepListening && isPopupShowing) {
                        mainHandler.postDelayed({ startContinuousListening() }, 150L)
                    } else {
                        btnMic.text = "🎙️"
                    }
                }
                override fun onResults(results: Bundle?) {
                    isListening = false
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim() ?: ""
                    if (spoken.isNotBlank()) {
                        if (accumulatedSpeech.isNotEmpty()) accumulatedSpeech.append(" ")
                        accumulatedSpeech.append(spoken)
                        edtPreview.setText(accumulatedSpeech.toString())
                    }
                    if (shouldKeepListening && isPopupShowing) {
                        mainHandler.postDelayed({ startContinuousListening() }, 100L)
                    } else {
                        btnMic.text = "🎙️"
                        val finalSpoken = accumulatedSpeech.toString().trim()
                        if (finalSpoken.isNotBlank()) {
                            runAI("Corrija ortografia, pontuação e acentuação desta transcrição de áudio mantendo exatamente o que foi dito.", "Polindo áudio")
                        } else {
                            txtStatus.text = "Revise o texto e escolha uma ação"
                        }
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim() ?: ""
                    if (partial.isNotBlank()) {
                        val previewNow = if (accumulatedSpeech.isEmpty()) partial else "${accumulatedSpeech} $partial"
                        edtPreview.setText(previewNow)
                    }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            speechRecognizer?.startListening(intent)
        }

        btnMic.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Abra o Texto Mágico e toque em Ativar Microfone", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                Toast.makeText(this, "Reconhecimento de voz indisponível neste aparelho", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            if (shouldKeepListening) {
                shouldKeepListening = false
                btnMic.text = "🎙️"
                txtStatus.text = "✨ Finalizando transcrição..."
                if (isListening) {
                    speechRecognizer?.stopListening()
                } else {
                    val finalSpoken = accumulatedSpeech.toString().trim()
                    if (finalSpoken.isNotBlank()) {
                        runAI("Corrija ortografia, pontuação e acentuação desta transcrição de áudio mantendo exatamente o que foi dito.", "Polindo áudio")
                    }
                }
            } else {
                var currentBox = edtPreview.text.toString().trim()
                if (isPlaceholderText(null, currentBox)) {
                    currentBox = ""
                    edtPreview.setText("")
                }
                accumulatedSpeech = StringBuilder(currentBox)
                shouldKeepListening = true
                btnMic.text = "⏹️"
                startContinuousListening()
            }
        }

        popupView!!.findViewById<TextView>(R.id.btnSendCustom).setOnClickListener {
            val custom = edtCustom.text.toString().trim()
            if (custom.isNotBlank()) {
                runAI(custom, "Aplicando pedido")
                edtCustom.setText("")
            }
        }

        popupView!!.findViewById<TextView>(R.id.btnClosePopup).setOnClickListener { closePopup() }
        popupView!!.findViewById<Button>(R.id.btnDescartar).setOnClickListener { closePopup() }

        popupView!!.findViewById<Button>(R.id.btnInserir).setOnClickListener {
            val finalText = edtPreview.text.toString()
            val savedTargetNode = activeNode
            closePopup()
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                insertOrCopyText(finalText, savedTargetNode)
                showMagicDustEffect()
            }, 130L)
        }

        windowManager.addView(popupView, popupParams)
    }

    private fun findEditableInTree(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (root == null) return null
        if (root.isEditable && root.isVisibleToUser) return root
        for (i in 0 until root.childCount) {
            val found = findEditableInTree(root.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private fun insertOrCopyText(text: String, savedNode: AccessibilityNodeInfo?) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Texto Mágico", text))

        val targetNode = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findEditableInTree(rootInActiveWindow)
            ?: savedNode

        var inserted = false
        if (targetNode != null) {
            targetNode.refresh()
            targetNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            targetNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)

            val args = Bundle()
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            inserted = targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

            if (!inserted) {
                val currentLen = targetNode.text?.length ?: 0
                if (currentLen > 0) {
                    val selArgs = Bundle()
                    selArgs.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    selArgs.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, currentLen)
                    targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
                }
                inserted = targetNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            }

            if (inserted) lastCapturedText = text
        }

        if (!inserted) {
            Toast.makeText(this, "Texto copiado! Cole onde desejar.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun calculateBudgetLocally(text: String): String {
        val lines = text.lines().toMutableList()
        while (lines.isNotEmpty() && lines.last().trim().isEmpty()) {
            lines.removeAt(lines.size - 1)
        }
        if (lines.isNotEmpty() && lines.last().trim().lowercase().startsWith("total")) {
            lines.removeAt(lines.size - 1)
            while (lines.isNotEmpty() && lines.last().trim().isEmpty()) {
                lines.removeAt(lines.size - 1)
            }
        }

        val cleanBody = lines.joinToString("\n")
        val pattern = "(?:R\\$\\s*)(\\d{1,3}(?:\\.\\d{3})*(?:,\\d{2})?|\\d+(?:[.,]\\d{2})?)"
        val regex = Regex(pattern, RegexOption.IGNORE_CASE)
        var sum = 0.0
        var count = 0

        for (match in regex.findAll(cleanBody)) {
            var rawNum = match.groupValues[1]
            rawNum = if (rawNum.contains(",")) {
                rawNum.replace(".", "").replace(",", ".")
            } else if (rawNum.count { it == '.' } > 1 || (rawNum.contains(".") && rawNum.substringAfterLast(".").length == 3)) {
                rawNum.replace(".", "")
            } else {
                rawNum
            }
            val value = rawNum.toDoubleOrNull()
            if (value != null) {
                sum += value
                count++
            }
        }

        if (count == 0) {
            return cleanBody
        }

        val formatted = String.format(java.util.Locale("pt", "BR"), "%,.2f", sum)
        return "$cleanBody\n\nTotal: R$ $formatted"
    }

    private fun showMagicDustEffect() {
        try {
            val sparkleParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            var addedView: View? = null
            val sparkleView = MagicSparkleView(this) {
                try {
                    if (addedView != null) {
                        windowManager.removeView(addedView)
                        addedView = null
                    }
                } catch (_: Exception) {}
            }
            addedView = sparkleView
            windowManager.addView(sparkleView, sparkleParams)
        } catch (_: Exception) {}
    }

    private fun closePopup() {
        shouldKeepListening = false
        speechRecognizer?.destroy()
        speechRecognizer = null
        isListening = false
        if (popupView != null) {
            windowManager.removeView(popupView)
            popupView = null
        }
        isPopupShowing = false
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        if (bubbleView != null) windowManager.removeView(bubbleView)
        closePopup()
    }
}
