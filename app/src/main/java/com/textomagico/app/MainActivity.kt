package com.textomagico.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val prefs = getSharedPreferences("TextoMagicoPrefs", Context.MODE_PRIVATE)
        val edtApiKey = findViewById<EditText>(R.id.edtApiKey)
        val btnSaveKey = findViewById<Button>(R.id.btnSaveKey)
        val btnPermOverlay = findViewById<Button>(R.id.btnPermOverlay)
        val btnPermAccessibility = findViewById<Button>(R.id.btnPermAccessibility)
        val switchAutoOpen = findViewById<Switch>(R.id.switchAutoOpen)

        edtApiKey.setText(prefs.getString("gemini_api_key", ""))
        switchAutoOpen.isChecked = prefs.getBoolean("auto_open_15s", true)

        btnSaveKey.setOnClickListener {
            val key = edtApiKey.text.toString().trim()
            prefs.edit()
                .putString("gemini_api_key", key)
                .putBoolean("auto_open_15s", switchAutoOpen.isChecked)
                .apply()
            Toast.makeText(this, "Configuração salva com sucesso!", Toast.LENGTH_SHORT).show()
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
