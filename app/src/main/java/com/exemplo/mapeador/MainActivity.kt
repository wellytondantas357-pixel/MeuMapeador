package com.exemplo.mapeador

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var list: LinearLayout
    private val prefs by lazy { getSharedPreferences("jogos", MODE_PRIVATE) }
    private val dp by lazy { resources.displayMetrics.density }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }

    private fun px(value: Int) = (value * dp).toInt()

    private fun round(vararg colors: Int) = GradientDrawable(
        GradientDrawable.Orientation.LEFT_RIGHT,
        if (colors.size == 1) intArrayOf(colors[0], colors[0]) else colors
    ).apply { cornerRadius = px(16).toFloat() }

    private fun text(value: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
    }

    private fun button(value: String, run: () -> Unit) = text(value, 16f).apply {
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        setPadding(px(20), px(14), px(20), px(14))
        background = round(Color.rgb(123, 47, 247), Color.rgb(168, 85, 247))
        setOnClickListener { run() }
    }

    private fun spaced() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BACKGROUND
        window.navigationBarColor = BACKGROUND

        status = text("", 14f, SOFT).apply {
            setPadding(px(16), px(12), px(16), px(12))
            background = round(CARD)
            setOnClickListener { ready() }
        }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(24), px(24), px(24), px(24))
            addView(text("Meu Mapeador", 28f).apply { typeface = Typeface.DEFAULT_BOLD })
            addView(text("Teclado e mouse nos seus jogos", 14f, SOFT))
            addView(status, spaced())
            addView(button("＋  ADICIONAR JOGO") { pickGame() }, spaced())
            addView(list)
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(BACKGROUND)
            isFillViewport = true
            fitsSystemWindows = true
            addView(page)
        })
        Shizuku.addRequestPermissionResultListener(permissionListener)
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        status.text = when {
            !Shizuku.pingBinder() -> "○  Shizuku desligado. Abra o app Shizuku e inicie."
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED ->
                "○  Toque aqui para liberar o Shizuku."
            !Settings.canDrawOverlays(this) -> "○  Toque aqui para permitir sobrepor outros apps."
            else -> "●  Tudo pronto. Toque em um jogo."
        }
        showGames()
    }

    /** Pede o que faltar; devolve true quando dá para iniciar. */
    private fun ready(): Boolean {
        when {
            !Shizuku.pingBinder() -> toast("Abra o app Shizuku e inicie o serviço.")
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED ->
                Shizuku.requestPermission(1)
            !Settings.canDrawOverlays(this) -> startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
            else -> return true
        }
        return false
    }

    private fun games() = prefs.getStringSet("lista", emptySet())!!

    private fun save(games: Set<String>) {
        prefs.edit().putStringSet("lista", games).apply()
        showGames()
    }

    private fun showGames() {
        list.removeAllViews()
        val found = games().mapNotNull { pkg ->
            runCatching { pkg to packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
        }
        if (found.isEmpty()) {
            list.addView(text("Nenhum jogo ainda.", 14f, SOFT).apply {
                gravity = Gravity.CENTER
            }, spaced())
        }
        found.forEach { (pkg, info) ->
            val name = packageManager.getApplicationLabel(info).toString()
            val card = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(12), px(12), px(12), px(12))
                background = round(CARD)
                setOnClickListener { play(pkg) }
                setOnLongClickListener { remove(pkg, name); true }
            }
            card.addView(ImageView(this).apply {
                setImageDrawable(packageManager.getApplicationIcon(info))
            }, LinearLayout.LayoutParams(px(48), px(48)))
            card.addView(text(name, 17f).apply { setPadding(px(14), 0, px(8), 0) },
                LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(button("JOGAR") { play(pkg) })
            list.addView(card, spaced())
        }
        if (found.isNotEmpty()) {
            list.addView(text("Segure um jogo para remover.", 12f, SOFT).apply {
                gravity = Gravity.CENTER
            }, spaced())
        }
    }

    private fun pickGame() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { it.first != packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, apps.map { it.second })
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Escolha o jogo")
            .setAdapter(adapter) { _, index -> save(games() + apps[index].first) }
            .setNegativeButton("Cancelar", null)
            .show()
            .window?.setBackgroundDrawable(round(CARD))
    }

    private fun remove(pkg: String, name: String) {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Remover $name?")
            .setPositiveButton("Remover") { _, _ -> save(games() - pkg) }
            .setNegativeButton("Cancelar", null)
            .show()
            .window?.setBackgroundDrawable(round(CARD))
    }

    private fun play(pkg: String) {
        if (!ready()) return
        val game = packageManager.getLaunchIntentForPackage(pkg)
            ?: return toast("Não consegui abrir esse jogo.")
        startForegroundService(Intent(this, OverlayService::class.java).putExtra("jogo", pkg))
        startActivity(game)
    }

    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        super.onDestroy()
    }

    private companion object {
        val BACKGROUND = Color.rgb(20, 10, 38)
        val CARD = Color.rgb(45, 24, 80)
        val SOFT = Color.rgb(196, 170, 240)
    }
}
