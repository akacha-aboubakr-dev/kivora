package com.kivora.tv

import com.kivora.tv.data.db.CategoryEntity
import com.kivora.tv.data.db.Kind
import com.kivora.tv.domain.Folders
import org.junit.Assert.assertEquals
import org.junit.Test

class FoldersTest {
    private fun c(name: String, idx: Int) = CategoryEntity(id = idx.toLong(), playlistId = 1, kind = Kind.LIVE, name = name, sortIdx = idx)
    private val list = listOf(c("Sport", 0), c("France", 1), c("Cinéma", 2))

    @Test fun providerKeepsOrder() = assertEquals(listOf("Sport", "France", "Cinéma"), Folders.sort(list, "provider", emptyList()).map { it.name })
    @Test fun alphabetical() = assertEquals(listOf("Cinéma", "France", "Sport"), Folders.sort(list, "az", emptyList()).map { it.name })
    @Test fun customOrderWinsAndUnknownGoLast() {
        val order = listOf(Folders.key(list[2]), Folders.key(list[0]))
        assertEquals(listOf("Cinéma", "Sport", "France"), Folders.sort(list, "custom", order).map { it.name })
    }
    @Test fun roundTrip() = assertEquals(listOf("a|b", "c|d"), Folders.parse(Folders.join(listOf("a|b", "c|d"))))
}
