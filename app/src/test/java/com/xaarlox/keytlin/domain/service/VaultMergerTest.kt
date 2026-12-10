package com.xaarlox.keytlin.domain.service

import com.xaarlox.keytlin.domain.models.Vault
import com.xaarlox.keytlin.domain.models.VaultEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultMergerTest {

    private val merger = VaultMerger()

    @Test
    fun entriesPresentOnOneSide_areAllKept() {
        val local = Vault(listOf(entry("a", at = 1)))
        val remote = Vault(listOf(entry("b", at = 1)))

        val merged = merger.merge(local, remote)

        assertEquals(setOf("a", "b"), merged.entries.map { it.id }.toSet())
    }

    @Test
    fun sameEntry_laterModificationWins() {
        val older = entry("a", title = "old", at = 100)
        val newer = entry("a", title = "new", at = 200)

        assertEquals("new", merger.merge(Vault(listOf(older)), Vault(listOf(newer))).single().title)
        assertEquals("new", merger.merge(Vault(listOf(newer)), Vault(listOf(older))).single().title)
    }

    @Test
    fun laterDeletion_winsOverEarlierEdit() {
        val edited = entry("a", at = 100)
        val deleted = edited.toTombstone(now = 200)

        val merged = merger.merge(Vault(listOf(edited)), Vault(listOf(deleted)))

        assertTrue(merged.single().isDeleted)
        assertTrue(merged.activeEntries.isEmpty())
    }

    @Test
    fun laterEdit_winsOverEarlierDeletion() {
        val deleted = entry("a", at = 100).toTombstone(now = 100)
        val edited = entry("a", title = "edited after delete", at = 200)

        val merged = merger.merge(Vault(listOf(deleted)), Vault(listOf(edited)))

        assertEquals("edited after delete", merged.activeEntries.single().title)
    }

    @Test
    fun sameTimestamp_deletionWinsOverEdit() {
        val edited = entry("a", at = 100)
        val deleted = edited.toTombstone(now = 100)

        assertTrue(merger.merge(Vault(listOf(edited)), Vault(listOf(deleted))).single().isDeleted)
        assertTrue(merger.merge(Vault(listOf(deleted)), Vault(listOf(edited))).single().isDeleted)
    }

    @Test
    fun merge_isIdempotent() {
        val local = Vault(listOf(entry("a", at = 300), entry("b", at = 100), entry("c", at = 50)))
        val remote = Vault(
            listOf(
                entry("a", title = "remote", at = 200),
                entry("b", at = 100).toTombstone(150),
                entry("d", at = 10)
            )
        )

        val once = merger.merge(local, remote)

        assertEquals(once.entries.toSet(), merger.merge(local, once).entries.toSet())
        assertEquals(once.entries.toSet(), merger.merge(once, remote).entries.toSet())
    }

    private fun Vault.single(): VaultEntry = entries.single()

    private fun entry(id: String, title: String = "title-$id", at: Long) = VaultEntry(
        id = id,
        title = title,
        username = "user",
        password = "pw",
        createdAt = 1,
        modifiedAt = at
    )
}