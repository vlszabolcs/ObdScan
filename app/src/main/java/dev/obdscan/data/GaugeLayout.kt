package dev.obdscan.data

/** Order of the Gauges grid: the user's saved arrangement first, newly selected sensors after. */
object GaugeLayout {
    fun arrange(selected: List<Int>, saved: List<Int>): List<Int> =
        saved.filter { it in selected } + selected.filterNot { it in saved }

    fun move(list: List<Int>, from: Int, to: Int): List<Int> {
        if (from == to || from !in list.indices || to !in list.indices) return list
        return list.toMutableList().apply { add(to, removeAt(from)) }
    }
}
