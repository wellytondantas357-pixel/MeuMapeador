package com.exemplo.mapeador

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import rikka.shizuku.Shizuku

class MainActivity : Activity() {

    private lateinit var status: TextView

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, result ->
        status.text = if (result == PackageManager.PERMISSION_GRANTED)
            "Shizuku liberado. Toque em Iniciar." else "Permissão negada."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = TextView(this).apply {
            textSize = 18f
            text = "Botão ▶ abre o editor. Segure-o para fechar.\n" +
                "No editor: toque numa tecla e aperte no teclado; arraste para mover; segure para apagar."
        }
        val iniciar = Button(this).apply {
            text = "Iniciar"
            setOnClickListener { start() }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
            addView(status)
            addView(iniciar)
        })
        Shizuku.addRequestPermissionResultListener(permissionListener)
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        }
    }

    private fun start() {
        when {
            !Shizuku.pingBinder() -> status.text = "Abra o app Shizuku e inicie o serviço."
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED ->
                Shizuku.requestPermission(1)
            !Settings.canDrawOverlays(this) -> startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
            else -> {
                startForegroundService(Intent(this, OverlayService::class.java))
                status.text = "Pronto. Abra o jogo e toque no botão ▶."
            }
        }
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        super.onDestroy()
    }
}
