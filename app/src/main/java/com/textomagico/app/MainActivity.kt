package com.textomagico.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val prefs = getSharedPreferences("TextoMagicoPrefs", Context.MODE_PRIVATE)
        val rgAiProvider = findViewById<RadioGroup>(R.id.rgAiProvider)
        val rbGemini = findViewById<RadioButton>(R.id.rbGemini)
        val rbGroq = findViewById<RadioButton>(R.id.rbGroq)
        val edtApiKey = findViewById<EditText>(R.id.edtApiKey)
        val edtGroqApiKey = findViewById<EditText>(R.id.edtGroqApiKey)
        val btnSaveKey = findViewById<Button>(R.id.btnSaveKey)
        val btnPermOverlay = findViewById<Button>(R.id.btnPermOverlay)
        val btnPermAccessibility = findViewById<Button>(R.id.btnPermAccessibility)
        val switchAutoOpen = findViewById<Switch>(R.id.switchAutoOpen)

        val savedProvider = prefs.getString("ai_provider", "gemini")
        if (savedProvider == "groq") {
            rbGroq.isChecked = true
        } else {
            rbGemini.isChecked = true
        }

        edtApiKey.setText(prefs.getString("gemini_api_key", ""))
        edtGroqApiKey.setText(prefs.getString("groq_api_key", ""))
        switchAutoOpen.isChecked = prefs.getBoolean("auto_open_15s", false)

        btnSaveKey.setOnClickListener {
            val geminiKey = edtApiKey.text.toString().trim()
            val groqKey = edtGroqApiKey.text.toString().trim()
            val selectedProvider = if (rgAiProvider.checkedRadioButtonId == R.id.rbGroq) "groq" else "gemini"

            prefs.edit()
                .putString("ai_provider", selectedProvider)
                .putString("gemini_api_key", geminiKey)
                .putString("groq_api_key", groqKey)
                .putBoolean("auto_open_15s", switchAutoOpen.isChecked)
                .apply()

            val nomeIa = if (selectedProvider == "groq") "Groq" else "Google Gemini"
            Toast.makeText(this, "Salvo! IA principal: $nomeIa", Toast.LENGTH_SHORT).show()
        }

        switchAutoOpen.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean("auto_open_15s", isChecked).apply()
        }

        btnPermOverlay.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } else {
                Toast.makeText(this, "Permissão de balão já está ativa!", Toast.LENGTH_SHORT).show()
            }
        }

        btnPermAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        findViewById<Button>(R.id.btnPermMic).setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
            } else {
                Toast.makeText(this, "Microfone já está ativo!", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
