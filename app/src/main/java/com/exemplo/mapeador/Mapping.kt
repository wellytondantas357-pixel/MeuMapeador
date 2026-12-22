package com.exemplo.mapeador

/** Posições e teclas, salvas como texto simples. */
data class Mapping(val keys: List<Key>, val stick: Stick?, val view: View? = null) {
    /** Mira com o mouse. code é a tecla que prende e solta o mouse. */
    data class View(
        val x: Float, val y: Float, val sensX: Float, val sensY: Float,
        val code: Int, val range: Float
    )

    data class Key(val code: Int, val x: Float, val y: Float)
    data class Stick(val x: Float, val y: Float, val radius: Float, val codes: List<Int> = WASD)

    fun serialize(): String = buildString {
        keys.forEach { appendLine("T,${it.code},${it.x},${it.y}") }
        stick?.let { appendLine("J,${it.x},${it.y},${it.radius}") }
        view?.let { appendLine("V,${it.x},${it.y},${it.sensX},${it.sensY},${it.code},${it.range}") }
    }

    companion object {
        val WASD = listOf(17, 30, 31, 32) // códigos do Linux: W A S D

        fun parse(text: String): Mapping {
            val keys = mutableListOf<Key>()
            var stick: Stick? = null
            var view: View? = null
            text.lines().map { it.split(",") }.forEach { p ->
                when (p[0]) {
                    "T" -> keys.add(Key(p[1].toInt(), p[2].toFloat(), p[3].toFloat()))
                    "J" -> stick = Stick(p[1].toFloat(), p[2].toFloat(), p[3].toFloat())
                    "V" -> view = View(
                        p[1].toFloat(), p[2].toFloat(), p[3].toFloat(), p[4].toFloat(),
                        p[5].toInt(), p[6].toFloat()
                    )
                }
            }
            return Mapping(keys, stick, view)
        }

        fun name(code: Int): String = when (code) {
            0 -> "?"
            in 2..11 -> "1234567890"[code - 2].toString()
            in 16..25 -> "QWERTYUIOP"[code - 16].toString()
            in 30..38 -> "ASDFGHJKL"[code - 30].toString()
            in 44..50 -> "ZXCVBNM"[code - 44].toString()
            1 -> "ESC"
            272 -> "M.ESQ"
            273 -> "M.DIR"
            274 -> "M.MEIO"
            15 -> "TAB"
            28 -> "ENTER"
            29, 97 -> "CTRL"
            42, 54 -> "SHIFT"
            56, 100 -> "ALT"
            57 -> "ESPAÇO"
            103 -> "↑"
            105 -> "←"
            106 -> "→"
            108 -> "↓"
            else -> "#$code"
        }
    }
}
