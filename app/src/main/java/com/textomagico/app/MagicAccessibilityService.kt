package com.textomagico.app

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.PixelFormat
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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

    private val handler = Handler(Looper.getMainLooper())
    private var typingTimerRunnable: Runnable? = null
    private val serviceScope = CoroutineScope(Dispatchers.Main + Job())

    override fun onServiceConnected() {
        super.onServiceConnected()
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
        if (source.isEditable || event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
            val currentText = source.text?.toString() ?: ""
            if (currentText.isNotBlank() && !isPopupShowing) {
                activeNode = source
                lastCapturedText = currentText
                restartTypingTimer()
            }
        }
    }

    private fun restartTypingTimer() {
        typingTimerRunnable?.let { handler.removeCallbacks(it) }
        val prefs = getSharedPreferences("TextoMagicoPrefs", Context.MODE_PRIVATE)
        val autoOpen = prefs.getBoolean("auto_open_15s", true)
        if (!autoOpen) return

        typingTimerRunnable = Runnable {
            if (!isPopupShowing && lastCapturedText.length >= 4) {
                openPopupWindow(lastCapturedText)
            }
        }
        // Dispara em 1.5 segundo (1500ms) após parar de digitar
        handler.postDelayed(typingTimerRunnable!!, 1500L)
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

        // Começa recolhido como meia-lua na borda direita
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
                    // Expande para bola translúcida ao tocar
                    params.width = (54 * density).toInt()
                    rootFrame.setBackgroundResource(R.drawable.bg_bubble_circle)
                    windowManager.updateViewLayout(bubbleView, params)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) isDragging = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    windowManager.updateViewLayout(bubbleView, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!isDragging) {
                        snapToEdge(rootFrame, params, screenWidth, density)
                        val textToUse = activeNode?.text?.toString() ?: lastCapturedText
                        openPopupWindow(textToUse)
                    } else {
                        snapToEdge(rootFrame, params, screenWidth, density)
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
        val popupParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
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
                Toast.makeText(this, "Digite ou cole um texto primeiro", Toast.LENGTH_SHORT).show()
                return
            }
            val apiKey = getSharedPreferences("TextoMagicoPrefs", Context.MODE_PRIVATE)
                .getString("gemini_api_key", "") ?: ""

            txtStatus.text = "✨ $label com Gemini..."
            serviceScope.launch {
                val res = GeminiHelper.processText(apiKey, current, instruction)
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
            runAI("Este texto contém valores/itens de um orçamento. Identifique todos os valores monetários, some o total com precisão e devolva o texto organizado incluindo uma linha clara no final com o 'Total: R$ ...' formatado em reais.", "Somando orçamento")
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
            insertTextIntoActiveField(finalText)
            closePopup()
        }

        windowManager.addView(popupView, popupParams)
    }

    private fun insertTextIntoActiveField(text: String) {
        val node = activeNode ?: rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (node != null) {
            val args = Bundle()
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            lastCapturedText = text
        } else {
            Toast.makeText(this, "Não foi possível localizar o campo de texto", Toast.LENGTH_SHORT).show()
        }
    }

    private fun closePopup() {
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
