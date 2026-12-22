package com.exemplo.mapeador

/** Posições e teclas, salvas como texto simples. */
data class Mapping(val keys: List<Key>, val stick: Stick?) {
    data class Key(val code: Int, val x: Float, val y: Float)
    data class Stick(val x: Float, val y: Float, val radius: Float, val codes: List<Int> = WASD)

    fun serialize(): String = buildString {
        keys.forEach { appendLine("T,${it.code},${it.x},${it.y}") }
        stick?.let { appendLine("J,${it.x},${it.y},${it.radius}") }
    }

    companion object {
        val WASD = listOf(17, 30, 31, 32) // códigos do Linux: W A S D

        fun parse(text: String): Mapping {
            val keys = mutableListOf<Key>()
            var stick: Stick? = null
            text.lines().map { it.split(",") }.forEach { p ->
                when (p[0]) {
                    "T" -> keys.add(Key(p[1].toInt(), p[2].toFloat(), p[3].toFloat()))
                    "J" -> stick = Stick(p[1].toFloat(), p[2].toFloat(), p[3].toFloat())
                }
            }
            return Mapping(keys, stick)
        }

        fun name(code: Int): String = when (code) {
            0 -> "?"
            in 2..11 -> "1234567890"[code - 2].toString()
            in 16..25 -> "QWERTYUIOP"[code - 16].toString()
            in 30..38 -> "ASDFGHJKL"[code - 30].toString()
            in 44..50 -> "ZXCVBNM"[code - 44].toString()
            1 -> "ESC"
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
