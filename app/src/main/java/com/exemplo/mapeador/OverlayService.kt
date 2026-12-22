package com.exemplo.mapeador

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import rikka.shizuku.Shizuku
import kotlin.math.abs

/** Botão flutuante e editor desenhados por cima do jogo. */
class OverlayService : Service() {

    private class Item(var code: Int, val isStick: Boolean)

    private lateinit var windows: WindowManager
    private val main = Handler(Looper.getMainLooper())
    private var injector: IInjector? = null
    private var bubble: TextView? = null
    private var editor: FrameLayout? = null
    private var waiting: TextView? = null // botão esperando uma tecla

    private val prefs by lazy { getSharedPreferences("mapa", MODE_PRIVATE) }
    private val dp by lazy { resources.displayMetrics.density }

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(packageName, InjectorService::class.java.name))
            .daemon(false)
            .processNameSuffix("injector")
            .version(2)
    }

    private val keyListener = object : IKeyListener.Stub() {
        override fun onKey(code: Int) {
            main.post {
                val view = waiting ?: return@post
                (view.tag as Item).code = code
                view.text = Mapping.name(code)
                waiting = null
            }
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            injector = IInjector.Stub.asInterface(binder).also { it.setListener(keyListener) }
            showBubble()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windows = getSystemService(WINDOW_SERVICE) as WindowManager
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("mapa", "Mapeador ativo", NotificationManager.IMPORTANCE_LOW)
        )
        startForeground(
            1, Notification.Builder(this, "mapa")
                .setContentTitle("Mapeador ativo")
                .setContentText("Segure o botão flutuante para fechar")
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .build()
        )
        Shizuku.bindUserService(args, connection)
    }

    private fun params(width: Int, height: Int) = WindowManager.LayoutParams(
        width, height,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= 28) {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun circle(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        setStroke((2 * dp).toInt(), Color.WHITE)
    }

    private fun label(text: String, color: Int) = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        background = circle(color)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun drag(view: View, onMove: (Float, Float) -> Unit, onTap: () -> Unit, onLong: () -> Unit) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var lastX = 0f
        var lastY = 0f
        var startX = 0f
        var startY = 0f
        var moved = false
        var longDone = false
        val long = Runnable { longDone = true; onLong() }
        view.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = e.rawX; startY = e.rawY
                    lastX = e.rawX; lastY = e.rawY
                    moved = false; longDone = false
                    main.postDelayed(long, 600)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.rawX - startX) > slop || abs(e.rawY - startY) > slop) {
                        moved = true
                        main.removeCallbacks(long)
                    }
                    if (moved) {
                        onMove(e.rawX - lastX, e.rawY - lastY)
                        lastX = e.rawX; lastY = e.rawY
                    }
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(long)
                    if (!moved && !longDone) onTap()
                }
                MotionEvent.ACTION_CANCEL -> main.removeCallbacks(long)
            }
            true
        }
    }

    private fun showBubble() {
        if (bubble != null) return
        val size = (48 * dp).toInt()
        val view = label("▶", Color.argb(170, 98, 0, 238))
        val p = params(size, size).apply { x = 0; y = (80 * dp).toInt() }
        drag(view,
            onMove = { dx, dy ->
                p.x += dx.toInt(); p.y += dy.toInt()
                windows.updateViewLayout(view, p)
            },
            onTap = { openEditor() },
            onLong = { stopSelf() })
        windows.addView(view, p)
        bubble = view
    }

    private fun openEditor() {
        injector?.stop()
        bubble?.let { windows.removeView(it) }
        bubble = null

        val root = FrameLayout(this).apply { setBackgroundColor(Color.argb(110, 0, 0, 0)) }
        val bar = LinearLayout(this)
        fun action(text: String, run: () -> Unit) =
            bar.addView(Button(this).apply { this.text = text; setOnClickListener { run() } })
        action("+ Tecla") { addKey(root, 0, root.width / 2f, root.height / 2f) }
        action("+ WASD") {
            if ((0 until root.childCount).none { (root.getChildAt(it).tag as? Item)?.isStick == true }) {
                addStick(root, root.width / 4f, root.height * 0.65f)
            }
        }
        action("Jogar") { closeEditor(root) }
        root.addView(bar, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        windows.addView(root, params(-1, -1))
        editor = root

        root.post {
            val origin = IntArray(2).also { root.getLocationOnScreen(it) }
            val saved = Mapping.parse(prefs.getString("atual", "")!!)
            saved.keys.forEach { addKey(root, it.code, it.x - origin[0], it.y - origin[1]) }
            saved.stick?.let { addStick(root, it.x - origin[0], it.y - origin[1]) }
        }
    }

    private fun addKey(root: FrameLayout, code: Int, x: Float, y: Float) {
        val view = label(Mapping.name(code), Color.argb(200, 98, 0, 238))
        place(root, view, Item(code, false), (56 * dp).toInt(), x, y)
    }

    private fun addStick(root: FrameLayout, x: Float, y: Float) {
        val view = label("W\nA  S  D", Color.argb(150, 3, 140, 130))
        place(root, view, Item(0, true), (140 * dp).toInt(), x, y)
    }

    private fun place(root: FrameLayout, view: TextView, item: Item, size: Int, x: Float, y: Float) {
        view.tag = item
        root.addView(view, FrameLayout.LayoutParams(size, size))
        view.x = x - size / 2
        view.y = y - size / 2
        drag(view,
            onMove = { dx, dy -> view.x += dx; view.y += dy },
            onTap = {
                if (!item.isStick) {
                    waiting?.let { it.text = Mapping.name((it.tag as Item).code) }
                    waiting = view
                    view.text = "..."
                }
            },
            onLong = {
                if (waiting == view) waiting = null
                root.removeView(view)
            })
    }

    private fun closeEditor(root: FrameLayout) {
        val keys = mutableListOf<Mapping.Key>()
        var stick: Mapping.Stick? = null
        for (i in 0 until root.childCount) {
            val view = root.getChildAt(i)
            val item = view.tag as? Item ?: continue
            val pos = IntArray(2).also { view.getLocationOnScreen(it) }
            val x = pos[0] + view.width / 2f
            val y = pos[1] + view.height / 2f
            if (item.isStick) stick = Mapping.Stick(x, y, view.width / 2f)
            else if (item.code != 0) keys.add(Mapping.Key(item.code, x, y))
        }
        val text = Mapping(keys, stick).serialize()
        prefs.edit().putString("atual", text).apply()
        waiting = null
        windows.removeView(root)
        editor = null
        showBubble()
        injector?.play(text)
    }

    override fun onDestroy() {
        bubble?.let { windows.removeView(it) }
        editor?.let { windows.removeView(it) }
        if (Shizuku.pingBinder()) Shizuku.unbindUserService(args, connection, true)
        super.onDestroy()
    }
}
