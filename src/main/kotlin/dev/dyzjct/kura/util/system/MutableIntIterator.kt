package dev.dyzjct.kura.util.system

interface MutableIntIterator : MutableIterator<Int> {
    override fun next(): Int = nextInt()
    fun nextInt(): Int
}
