package com.exemplo.mapeador

import android.os.IBinder
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import kotlin.system.exitProcess

/** Roda num processo separado, com o privilégio de shell dado pelo Shizuku. */
class InjectorService : IInjector.Stub() {

    private val inputManager: Any by lazy {
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, "input") as IBinder
        Class.forName("android.hardware.input.IInputManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)!!
    }

    override fun tap(x: Float, y: Float): Boolean {
        val downTime = SystemClock.uptimeMillis()
        val down = send(downTime, MotionEvent.ACTION_DOWN, x, y)
        SystemClock.sleep(50)
        val up = send(downTime, MotionEvent.ACTION_UP, x, y)
        return down && up
    }

    private fun send(downTime: Long, action: Int, x: Float, y: Float): Boolean {
        val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        val inject = inputManager.javaClass.getMethod(
            "injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType
        )
        val ok = inject.invoke(inputManager, event, 0) as Boolean // 0 = assíncrono
        event.recycle()
        return ok
    }

    override fun destroy() {
        exitProcess(0)
    }
}
