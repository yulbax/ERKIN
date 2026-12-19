package io.github.yulbax.erkin.qr

class QrMatrix(val size: Int, private val dark: BooleanArray) {
    init {
        require(dark.size == size * size)
    }

    operator fun get(x: Int, y: Int): Boolean = x in 0 until size && y in 0 until size && dark[y * size + x]
}
