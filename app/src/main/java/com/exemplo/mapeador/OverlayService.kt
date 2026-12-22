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
import android.widget.Toast
import rikka.shizuku.Shizuku
import kotlin.math.abs

/** Botão flutuante e editor desenhados por cima do jogo. */
class OverlayService : Service() {

    private class Item(var code: Int, val isStick: Boolean)

    /** Botão de visão do editor: círculo central, sensibilidade e área de mira. */
    private class Vision(
        val widget: FrameLayout, val area: View,
        var sensX: Float, var sensY: Float, var code: Int
    )

    private lateinit var windows: WindowManager
    private val main = Handler(Looper.getMainLooper())
    private var injector: IInjector? = null
    private var bubble: TextView? = null
    private var editor: FrameLayout? = null
    private var waiting: ((Int) -> Unit)? = null // quem espera uma tecla
    private var cancelWait: (() -> Unit)? = null
    private var menu: LinearLayout? = null
    private var vision: Vision? = null

    private var game = "" // cada jogo tem o próprio mapa
    private val mapKey get() = if (game.isEmpty()) "atual" else "atual_$game"

    private fun savedMap() = prefs.getString(mapKey, null) ?: prefs.getString("atual", "")!!

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val next = intent?.getStringExtra("jogo") ?: return START_NOT_STICKY
        if (editor != null) {
            toast("Feche o editor para trocar de jogo")
        } else {
            game = next
            injector?.play(savedMap())
        }
        return START_NOT_STICKY
    }

    private val prefs by lazy { getSharedPreferences("mapa", MODE_PRIVATE) }
    private val dp by lazy { resources.displayMetrics.density }

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(packageName, InjectorService::class.java.name))
            .daemon(false)
            .processNameSuffix("injector")
            .version(3)
    }

    private val keyListener = object : IKeyListener.Stub() {
        override fun onKey(code: Int) {
            main.post {
                waiting?.invoke(code)
                waiting = null
                cancelWait = null
            }
        }

        override fun onStatus(text: String) {
            main.post { Toast.makeText(this@OverlayService, text, Toast.LENGTH_SHORT).show() }
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            injector = IInjector.Stub.asInterface(binder).also {
                it.setListener(keyListener)
                it.play(savedMap())
            }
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
        val view = label("▶", Color.argb(190, 123, 47, 247))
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

    private fun px(value: Int) = (value * dp).toInt()

    private fun box(fill: Int, border: Int, radius: Int = 10) = GradientDrawable().apply {
        setColor(fill)
        setStroke(px(1), border)
        cornerRadius = px(radius).toFloat()
    }

    private fun chip(text: String, run: () -> Unit) = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = 14f
        gravity = Gravity.CENTER
        setPadding(px(14), px(10), px(14), px(10))
        background = box(PANEL, ACCENT)
        setOnClickListener { run() }
    }

    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = box(PANEL, ACCENT, 14)
        setPadding(px(8), px(8), px(8), px(8))
    }

    private fun waitFor(prompt: TextView, show: (Int) -> String, current: Int, set: (Int) -> Unit) {
        cancelWait?.invoke()
        prompt.text = "..."
        cancelWait = { prompt.text = show(current) }
        waiting = { code -> set(code); prompt.text = show(code) }
    }

    private fun closeMenu(root: FrameLayout) {
        menu?.let { root.removeView(it) }
        menu = null
    }

    private fun openMenu(root: FrameLayout, options: List<Pair<String, () -> Unit>>) {
        closeMenu(root)
        val list = column()
        options.forEach { (text, run) ->
            list.addView(chip(text) { closeMenu(root); run() }, LinearLayout.LayoutParams(px(200), -2))
        }
        root.addView(list, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = px(64)
        })
        menu = list
    }

    private fun openEditor() {
        injector?.stop()
        bubble?.let { windows.removeView(it) }
        bubble = null

        val root = FrameLayout(this).apply { setBackgroundColor(Color.argb(90, 0, 0, 0)) }
        val bar = LinearLayout(this).apply {
            background = box(PANEL, ACCENT, 16)
            setPadding(px(6), px(6), px(6), px(6))
        }
        fun action(text: String, run: () -> Unit) = bar.addView(
            chip(text, run), LinearLayout.LayoutParams(-2, -2).apply { setMargins(px(3), 0, px(3), 0) }
        )
        action("⏏ SAIR") { closeEditor(root, save = false) }
        action("＋ ADICIONAR") {
            openMenu(root, listOf(
                "Tecla" to { addKey(root, 0, root.width / 2f, root.height / 2f) },
                "WASD" to {
                    if ((0 until root.childCount).none { (root.getChildAt(it).tag as? Item)?.isStick == true }) {
                        addStick(root, root.width / 4f, root.height * 0.65f)
                    }
                },
                "Visão (mouse)" to {
                    if (vision == null) addVision(root, root.width * 0.7f, root.height / 2f, 1f, 1f, 56)
                }
            ))
        }
        action("✔ SALVAR") { closeEditor(root, save = true) }
        action("☰ BACKUP") {
            openMenu(root, listOf(
                "Guardar cópia" to {
                    prefs.edit().putString("backup_$game", collect(root).serialize()).apply()
                    toast("Cópia guardada")
                },
                "Restaurar cópia" to {
                    val copy = prefs.getString("backup_$game", null)
                    if (copy == null) toast("Nenhuma cópia guardada")
                    else load(root, Mapping.parse(copy))
                }
            ))
        }
        root.addView(bar, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        windows.addView(root, params(-1, -1))
        editor = root
        root.post { load(root, Mapping.parse(savedMap())) }
    }

    /** Desenha um mapa no editor, substituindo o que estiver lá. */
    private fun load(root: FrameLayout, map: Mapping) {
        for (i in root.childCount - 1 downTo 0) {
            if (root.getChildAt(i).tag is Item) root.removeViewAt(i)
        }
        removeVision(root)
        val origin = IntArray(2).also { root.getLocationOnScreen(it) }
        map.keys.forEach { addKey(root, it.code, it.x - origin[0], it.y - origin[1]) }
        map.stick?.let { addStick(root, it.x - origin[0], it.y - origin[1]) }
        map.view?.let {
            addVision(root, it.x - origin[0], it.y - origin[1], it.sensX, it.sensY, it.code)
        }
    }

    private fun range(root: View) = minOf(root.width, root.height) * 0.35f

    private fun removeVision(root: FrameLayout) {
        vision?.let { root.removeView(it.widget); root.removeView(it.area) }
        vision = null
        waiting = null
        cancelWait = null
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addVision(root: FrameLayout, x: Float, y: Float, sx: Float, sy: Float, code: Int) {
        val range = range(root).toInt()
        val area = View(this).apply {
            background = GradientDrawable().apply {
                setStroke(px(2), ACCENT, px(8).toFloat(), px(6).toFloat())
                cornerRadius = px(8).toFloat()
            }
        }
        val widget = FrameLayout(this)
        val state = Vision(widget, area, sx, sy, code)

        fun at(view: View, left: Int, top: Int, width: Int, height: Int) =
            widget.addView(view, FrameLayout.LayoutParams(px(width), px(height)).apply {
                leftMargin = px(left)
                topMargin = px(top)
            })

        fun side(left: Int, name: String, get: () -> Float, set: (Float) -> Unit) {
            val value = TextView(this).apply {
                setTextColor(Color.WHITE)
                textSize = 15f
                gravity = Gravity.CENTER
                background = box(PANEL, ACCENT, 6)
            }
            // mostrado em passos inteiros: 10 equivale a 1,0 de multiplicador
            fun level() = Math.round(get() * 10)
            fun show() { value.text = "$name ${level()}" }
            fun arrow(text: String, top: Int, step: Int) {
                val button = chip(text) {}
                button.setPadding(0, 0, 0, 0)
                fun change(amount: Int) {
                    set((level() + amount).coerceIn(1, 200) / 10f)
                    show()
                }
                button.setOnClickListener { change(step) }
                button.setOnLongClickListener { change(step * 10); true }
                at(button, left, top, 84, 36)
            }
            show()
            arrow("︿", 42, 1)
            at(value, left, 82, 84, 36)
            arrow("﹀", 122, -1)
        }
        side(0, "X", { state.sensX }, { state.sensX = it })
        side(172, "Y", { state.sensY }, { state.sensY = it })

        val close = label("✕", PANEL).apply { setOnClickListener { removeVision(root) } }
        at(close, 84, 0, 36, 36)
        val gear = label("⚙", PANEL).apply {
            setOnClickListener {
                val title = chip("Tecla da mira: ${Mapping.name(state.code)}") {}
                title.setOnClickListener {
                    waitFor(title, { "Tecla da mira: ${Mapping.name(it)}" }, state.code) { state.code = it }
                }
                closeMenu(root)
                val list = column()
                list.addView(title)
                list.addView(chip("Fechar") { closeMenu(root) })
                root.addView(list, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
                menu = list
            }
        }
        at(gear, 136, 0, 36, 36)

        val center = label("VISÃO", Color.argb(235, 76, 29, 149)).apply { textSize = 15f }
        at(center, 88, 60, 80, 80)

        root.addView(area, 0, FrameLayout.LayoutParams(range * 2, range * 2))
        root.addView(widget, FrameLayout.LayoutParams(px(256), px(160)))
        // o centro do círculo é o ponto da mira
        fun move(cx: Float, cy: Float) {
            widget.x = cx - px(128)
            widget.y = cy - px(100)
            area.x = cx - range
            area.y = cy - range
        }
        move(x, y)
        drag(center,
            onMove = { dx, dy -> move(widget.x + px(128) + dx, widget.y + px(100) + dy) },
            onTap = {},
            onLong = {})
        vision = state
    }

    private fun addKey(root: FrameLayout, code: Int, x: Float, y: Float) {
        val view = label(Mapping.name(code), Color.argb(215, 109, 40, 217))
        place(root, view, Item(code, false), px(52), x, y)
    }

    private fun addStick(root: FrameLayout, x: Float, y: Float) {
        val view = label("W\nA  S  D", Color.argb(170, 91, 33, 182))
        place(root, view, Item(0, true), px(140), x, y)
    }

    private fun place(root: FrameLayout, view: TextView, item: Item, size: Int, x: Float, y: Float) {
        view.tag = item
        root.addView(view, FrameLayout.LayoutParams(size, size))
        view.x = x - size / 2
        view.y = y - size / 2
        drag(view,
            onMove = { dx, dy -> view.x += dx; view.y += dy },
            onTap = {
                if (!item.isStick) waitFor(view, Mapping::name, item.code) { item.code = it }
            },
            onLong = {
                waiting = null
                cancelWait = null
                root.removeView(view)
            })
    }

    private fun center(view: View): Pair<Float, Float> {
        val pos = IntArray(2).also { view.getLocationOnScreen(it) }
        return pos[0] + view.width / 2f to pos[1] + view.height / 2f
    }

    private fun collect(root: FrameLayout): Mapping {
        val keys = mutableListOf<Mapping.Key>()
        var stick: Mapping.Stick? = null
        for (i in 0 until root.childCount) {
            val view = root.getChildAt(i)
            val item = view.tag as? Item ?: continue
            val (x, y) = center(view)
            if (item.isStick) stick = Mapping.Stick(x, y, view.width / 2f)
            else if (item.code != 0) keys.add(Mapping.Key(item.code, x, y))
        }
        val aim = vision?.let {
            val origin = IntArray(2).also { o -> root.getLocationOnScreen(o) }
            val x = origin[0] + it.widget.x + px(128)
            val y = origin[1] + it.widget.y + px(100)
            Mapping.View(x, y, it.sensX, it.sensY, it.code, range(root))
        }
        return Mapping(keys, stick, aim)
    }

    private fun closeEditor(root: FrameLayout, save: Boolean) {
        if (save) prefs.edit().putString(mapKey, collect(root).serialize()).apply()
        removeVision(root)
        menu = null
        windows.removeView(root)
        editor = null
        showBubble()
        injector?.play(savedMap())
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        bubble?.let { windows.removeView(it) }
        editor?.let { windows.removeView(it) }
        if (Shizuku.pingBinder()) Shizuku.unbindUserService(args, connection, true)
        super.onDestroy()
    }

    private companion object {
        val PANEL = Color.argb(240, 18, 14, 30)
        val ACCENT = Color.rgb(150, 90, 255)
    }
}
