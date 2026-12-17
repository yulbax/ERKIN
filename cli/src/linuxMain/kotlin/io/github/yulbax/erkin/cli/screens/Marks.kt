package io.github.yulbax.erkin.cli.screens

internal class Marks {
    var ids: Set<Long> = emptySet()
        private set

    val active: Boolean get() = ids.isNotEmpty()

    fun allOf(of: List<Long>): Boolean = of.isNotEmpty() && ids.containsAll(of)

    fun toggle(of: List<Long>) {
        ids = if (allOf(of)) ids - of.toSet() else ids + of
    }

    fun clear() {
        ids = emptySet()
    }

    fun forget(of: Collection<Long>) {
        ids = ids - of.toSet()
    }

    fun retain(existing: Set<Long>) {
        if (!existing.containsAll(ids)) ids = ids.intersect(existing)
    }
}
