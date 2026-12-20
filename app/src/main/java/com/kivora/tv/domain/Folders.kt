package com.kivora.tv.domain

import com.kivora.tv.data.db.CategoryEntity

/** Folder (category) favourites and ordering. Stored by name so they survive playlist refreshes. */
object Folders {
    fun key(c: CategoryEntity) = "${c.kind.name}|${c.name}"
    fun parse(s: String): List<String> = s.split('\n').filter { it.isNotEmpty() }
    fun join(l: List<String>) = l.joinToString("\n")

    fun sort(list: List<CategoryEntity>, mode: String, order: List<String>): List<CategoryEntity> = when (mode) {
        "az" -> list.sortedBy { it.name.lowercase() }
        "custom" -> {
            val pos = order.withIndex().associate { it.value to it.index }
            list.sortedWith(compareBy({ pos[key(it)] ?: Int.MAX_VALUE }, { it.sortIdx }, { it.name }))
        }
        else -> list
    }

    /** Moves [c] one slot up or down inside [visible] and returns the new full custom order. */
    fun move(visible: List<CategoryEntity>, c: CategoryEntity, delta: Int): List<String> {
        val keys = visible.map(::key).toMutableList()
        val i = keys.indexOf(key(c)); val j = i + delta
        if (i < 0 || j !in keys.indices) return keys
        keys.add(j, keys.removeAt(i))
        return keys
    }
}
