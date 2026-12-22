package com.exemplo.mapeador

import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.system.exitProcess

/** Roda com o privilégio de shell do Shizuku: lê o teclado e injeta os toques. */
class InjectorService : IInjector.Stub() {

    private class Point(var x: Float, var y: Float)

    private val inputManager: Any by lazy {
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, "input") as IBinder
        Class.forName("android.hardware.input.IInputManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)!!
    }
    private val inject by lazy {
        inputManager.javaClass.getMethod(
            "injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType
        )
    }

    private val pointers = LinkedHashMap<Int, Point>() // id do dedo -> posição
    private var downTime = 0L
    private var keys = listOf<Mapping.Key>()
    private var stick: Mapping.Stick? = null
    private val held = HashSet<Int>()
    private var view: Mapping.View? = null
    private var aiming = false
    private var mouseX = 0 // movimento acumulado até o fim do pacote
    private var mouseY = 0
    private val grabbed = HashMap<String, FileInputStream>()
    private var playing = false
    private var listener: IKeyListener? = null
    private val devices = ConcurrentHashMap.newKeySet<String>()

    init {
        // Procura teclados a cada 2 s, para pegar os conectados depois
        thread(isDaemon = true) {
            while (true) {
                File("/dev/input").list()?.filter { it.startsWith("event") }?.forEach { name ->
                    if (devices.add(name)) thread(isDaemon = true) { read(name) }
                }
                Thread.sleep(2000)
            }
        }
    }

    private fun read(name: String) {
        try {
            // struct input_event: timeval, tipo (u16), código (u16), valor (s32)
            val size = if (Process.is64Bit()) 24 else 16
            val bytes = ByteArray(size)
            val stream = FileInputStream("/dev/input/$name")
            DataInputStream(stream).use { input ->
                while (true) {
                    input.readFully(bytes)
                    val data = ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder())
                    val type = data.getShort(size - 8).toInt()
                    val code = data.getShort(size - 6).toInt()
                    val value = data.getInt(size - 4)
                    // teclado e botões do mouse (ignora volume, energia e repetição)
                    val isKey = (code in 1..255 && code !in 114..116) || code in 272..276
                    if (type == 1 && isKey && value != 2) onKey(code, value == 1)
                    if (type == 2 && code <= 1) onMouse(name, stream, code, value)
                    if (type == 0 && code == 0) flushMouse()
                }
            }
        } catch (e: Exception) {
            // desconectado, ou fechado para soltar o mouse
        }
        devices.remove(name)
    }

    @Synchronized
    private fun onKey(code: Int, down: Boolean) {
        if (!playing) {
            if (down) runCatching { listener?.onKey(code) }
            return
        }
        val v = view
        if (v != null && code == v.code) {
            if (down) setAiming(!aiming)
            return
        }
        // botões do mouse só viram toque com a mira ligada
        if (code >= 272 && !aiming && down) return
        if (down) held.add(code) else held.remove(code)

        keys.forEachIndexed { id, key ->
            if (key.code == code) {
                if (down) press(id, key.x, key.y) else release(id)
            }
        }

        val s = stick ?: return
        if (code !in s.codes) return
        var dx = 0f
        var dy = 0f
        if (s.codes[0] in held) dy -= 1f
        if (s.codes[1] in held) dx -= 1f
        if (s.codes[2] in held) dy += 1f
        if (s.codes[3] in held) dx += 1f
        if (dx == 0f && dy == 0f) {
            release(STICK_ID)
            return
        }
        if (STICK_ID !in pointers) press(STICK_ID, s.x, s.y)
        val length = kotlin.math.hypot(dx, dy)
        move(STICK_ID, s.x + dx / length * s.radius, s.y + dy / length * s.radius)
    }

    private fun setAiming(on: Boolean) {
        aiming = on
        mouseX = 0
        mouseY = 0
        if (!on) {
            release(AIM_ID)
            freeMouse()
        }
        runCatching { listener?.onStatus(if (on) "Mira ligada" else "Mouse solto") }
    }

    @Synchronized
    private fun onMouse(name: String, stream: FileInputStream, axis: Int, value: Int) {
        if (!playing || !aiming) return
        if (name !in grabbed) {
            grabbed[name] = stream
            if (!grab(stream)) {
                runCatching { listener?.onStatus("Não consegui prender o mouse") }
            }
        }
        if (axis == 0) mouseX += value else mouseY += value
    }

    @Synchronized
    private fun flushMouse() {
        val v = view ?: return
        if (!aiming || (mouseX == 0 && mouseY == 0)) return
        val dx = mouseX * v.sensX
        val dy = mouseY * v.sensY
        mouseX = 0
        mouseY = 0
        if (AIM_ID !in pointers) press(AIM_ID, v.x, v.y)
        var point = pointers[AIM_ID] ?: return
        // chegou na borda da área: levanta o dedo e recomeça do centro
        if (abs(point.x + dx - v.x) > v.range || abs(point.y + dy - v.y) > v.range) {
            release(AIM_ID)
            press(AIM_ID, v.x, v.y)
            point = pointers[AIM_ID] ?: return
        }
        move(AIM_ID, point.x + dx, point.y + dy)
    }

    /** EVIOCGRAB: o Android deixa de receber o mouse enquanto o arquivo estiver aberto. */
    private fun grab(stream: FileInputStream): Boolean = runCatching {
        val os = Class.forName("libcore.io.Libcore").getField("os").get(null)!!
        val method = os.javaClass.methods.first { it.name == "ioctlInt" }
        val args = mutableListOf<Any>(stream.fd, 0x40044590)
        if (method.parameterTypes.size == 3) {
            args.add(method.parameterTypes[2].getConstructor(Int::class.javaPrimitiveType).newInstance(1))
        }
        method.invoke(os, *args.toTypedArray())
    }.isSuccess

    private fun freeMouse() {
        grabbed.values.forEach { runCatching { it.close() } }
        grabbed.clear()
    }

    private fun press(id: Int, x: Float, y: Float) {
        if (id in pointers) return
        pointers[id] = Point(x, y)
        val index = pointers.keys.indexOf(id)
        if (pointers.size == 1) {
            downTime = SystemClock.uptimeMillis()
            send(MotionEvent.ACTION_DOWN)
        } else {
            send(MotionEvent.ACTION_POINTER_DOWN or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT))
        }
    }

    private fun move(id: Int, x: Float, y: Float) {
        val point = pointers[id] ?: return
        point.x = x
        point.y = y
        send(MotionEvent.ACTION_MOVE)
    }

    private fun release(id: Int) {
        if (id !in pointers) return
        val index = pointers.keys.indexOf(id)
        if (pointers.size == 1) send(MotionEvent.ACTION_UP)
        else send(MotionEvent.ACTION_POINTER_UP or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT))
        pointers.remove(id)
    }

    private fun send(action: Int): Boolean {
        val properties = pointers.keys.map { id ->
            MotionEvent.PointerProperties().apply {
                this.id = id
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }.toTypedArray()
        val coords = pointers.values.map { p ->
            MotionEvent.PointerCoords().apply {
                x = p.x
                y = p.y
                pressure = 1f
                size = 1f
            }
        }.toTypedArray()
        val event = MotionEvent.obtain(
            downTime, SystemClock.uptimeMillis(), action, pointers.size, properties, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0
        )
        val ok = inject.invoke(inputManager, event, 0) as Boolean // 0 = assíncrono
        event.recycle()
        return ok
    }

    @Synchronized
    override fun tap(x: Float, y: Float): Boolean {
        if (pointers.isNotEmpty()) return false
        pointers[0] = Point(x, y)
        downTime = SystemClock.uptimeMillis()
        val down = send(MotionEvent.ACTION_DOWN)
        SystemClock.sleep(50)
        val up = send(MotionEvent.ACTION_UP)
        pointers.clear()
        return down && up
    }

    @Synchronized
    override fun setListener(listener: IKeyListener?) {
        this.listener = listener
    }

    @Synchronized
    override fun play(mapping: String) {
        stop()
        val parsed = Mapping.parse(mapping)
        keys = parsed.keys
        stick = parsed.stick
        view = parsed.view
        playing = true
    }

    @Synchronized
    override fun stop() {
        pointers.keys.toList().reversed().forEach { release(it) }
        held.clear()
        aiming = false
        freeMouse()
        playing = false
    }

    override fun destroy() {
        stop()
        exitProcess(0)
    }

    private companion object {
        const val STICK_ID = 31
        const val AIM_ID = 30
    }
}
