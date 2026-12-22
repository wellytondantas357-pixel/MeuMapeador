package com.exemplo.mapeador

import android.app.Activity
import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.IBinder
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import rikka.shizuku.Shizuku
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private var injector: IInjector? = null
    private var toques = 0
    private lateinit var status: TextView

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(packageName, InjectorService::class.java.name))
            .daemon(false)
            .processNameSuffix("injector")
            .version(1)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            injector = IInjector.Stub.asInterface(binder)
            status.text = "Conectado. Toque em Testar."
        }

        override fun onServiceDisconnected(name: ComponentName) {
            injector = null
            status.text = "Desconectado."
        }
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, result ->
        if (result == PackageManager.PERMISSION_GRANTED) bind() else status.text = "Permissão negada."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = TextView(this).apply { textSize = 18f; text = "Não conectado." }
        val alvo = Button(this).apply {
            text = "ALVO: 0"
            setOnClickListener { toques++; text = "ALVO: $toques" }
        }
        val conectar = Button(this).apply {
            text = "Conectar Shizuku"
            setOnClickListener { connect() }
        }
        val testar = Button(this).apply {
            text = "Testar (toca no alvo em 2 s)"
            setOnClickListener { test(alvo) }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
            addView(status)
            addView(conectar)
            addView(testar)
            addView(alvo, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 400))
        })
        Shizuku.addRequestPermissionResultListener(permissionListener)
    }

    private fun connect() {
        when {
            !Shizuku.pingBinder() -> status.text = "Abra o app Shizuku e inicie o serviço."
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> bind()
            else -> Shizuku.requestPermission(1)
        }
    }

    private fun bind() {
        status.text = "Conectando..."
        Shizuku.bindUserService(args, connection)
    }

    private fun test(alvo: Button) {
        val service = injector ?: run { status.text = "Conecte primeiro."; return }
        alvo.postDelayed({
            val pos = IntArray(2)
            alvo.getLocationOnScreen(pos)
            val x = pos[0] + alvo.width / 2f
            val y = pos[1] + alvo.height / 2f
            thread {
                val result = runCatching { service.tap(x, y) }
                runOnUiThread { status.text = "Resultado: ${result.getOrElse { it.message }}" }
            }
        }, 2000)
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        if (injector != null) Shizuku.unbindUserService(args, connection, true)
        super.onDestroy()
    }
}
