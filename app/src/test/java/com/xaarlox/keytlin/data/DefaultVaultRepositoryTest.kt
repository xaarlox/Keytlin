package com.xaarlox.keytlin.data

import com.xaarlox.keytlin.domain.models.VaultEntry
import com.xaarlox.keytlin.testutil.TestDevice
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Local vault lifecycle: create, unlock, edit, lock, master password, backup, deletion */
class DefaultVaultRepositoryTest {

    private val device = TestDevice()
    private val repository = device.repository

    @Test
    fun createVault_isUnlockedAndEmpty() = runTest {
        repository.createVault(PASSWORD)

        assertTrue(repository.hasVault())
        assertTrue(repository.isUnlocked.first())
        assertTrue(repository.observeEntries().first().isEmpty())
    }

    @Test
    fun unlock_withWrongPassword_staysLocked() = runTest {
        repository.createVault(PASSWORD)
        repository.lock()

        assertFalse(repository.unlock("wrong"))
        assertFalse(repository.isUnlocked.first())
    }

    @Test
    fun entries_surviveLockAndUnlock() = runTest {
        repository.createVault(PASSWORD)
        repository.saveEntry(GITHUB)
        repository.lock()

        assertTrue(repository.unlock(PASSWORD))

        assertEquals(listOf(GITHUB), repository.observeEntries().first())
    }

    @Test
    fun lock_hidesEntriesAndRejectsEdits() = runTest {
        repository.createVault(PASSWORD)
        repository.saveEntry(GITHUB)

        repository.lock()

        assertTrue(repository.observeEntries().first().isEmpty())
        assertNull(repository.getEntry(GITHUB.id))
        try {
            repository.saveEntry(GITHUB.copy(id = "2"))
            fail("Editing a locked vault must fail")
        } catch (expected: VaultLockedException) {
        }
    }

    @Test
    fun localStorage_holdsOnlyCiphertext() = runTest {
        repository.createVault(PASSWORD)
        repository.saveEntry(GITHUB)

        val onDisk = device.codec.encode(device.local.load()!!.encrypted)

        val text = String(onDisk, Charsets.ISO_8859_1)
        assertFalse(text.contains(GITHUB.password))
        assertFalse(text.contains(GITHUB.username))
    }

    @Test
    fun saveEntry_updatesExistingEntry_andDeleteEntryRemovesIt() = runTest {
        repository.createVault(PASSWORD)
        repository.saveEntry(GITHUB)

        repository.saveEntry(GITHUB.copy(password = "rotated"))
        assertEquals("rotated", repository.getEntry(GITHUB.id)?.password)

        repository.deleteEntry(GITHUB.id)
        assertTrue(repository.observeEntries().first().isEmpty())
    }

    @Test
    fun changeMasterPassword_onlyNewPasswordUnlocks() = runTest {
        repository.createVault(PASSWORD)
        repository.saveEntry(GITHUB)

        assertEquals(
            ChangePasswordResult.WRONG_PASSWORD,
            repository.changeMasterPassword("wrong", NEW_PASSWORD)
        )
        assertEquals(
            ChangePasswordResult.SUCCESS,
            repository.changeMasterPassword(PASSWORD, NEW_PASSWORD)
        )
        repository.lock()

        assertFalse(repository.unlock(PASSWORD))
        assertTrue(repository.unlock(NEW_PASSWORD))
        assertEquals(listOf(GITHUB), repository.observeEntries().first())
    }

    @Test
    fun changeMasterPassword_whenSyncedButOffline_isRefused() = runTest {
        // Changes from other devices are encrypted with the old key: re-keying without
        // merging them first would make them undecryptable
        repository.createVault(PASSWORD)
        repository.sync()
        device.server.offline = true

        assertEquals(
            ChangePasswordResult.SYNC_REQUIRED,
            repository.changeMasterPassword(PASSWORD, NEW_PASSWORD)
        )
        repository.lock()
        assertTrue(repository.unlock(PASSWORD))
    }

    @Test
    fun deleteAllData_requiresMasterPassword() = runTest {
        repository.createVault(PASSWORD)
        repository.saveEntry(GITHUB)

        assertEquals(
            DeleteResult.WRONG_PASSWORD,
            repository.deleteAllData("wrong", deleteFromServer = false)
        )
        assertTrue(repository.hasVault())

        assertEquals(
            DeleteResult.SUCCESS,
            repository.deleteAllData(PASSWORD, deleteFromServer = false)
        )
        assertFalse(repository.hasVault())
        assertFalse(repository.isUnlocked.first())
    }

    @Test
    fun exportedBackup_restoresOnAnotherDeviceWithMasterPassword() = runTest {
        repository.createVault(PASSWORD)
        repository.saveEntry(GITHUB)
        val backup = repository.exportBackup()!!

        val otherPhone = TestDevice().repository
        assertEquals(ImportResult.SUCCESS, otherPhone.importBackup(backup))

        assertFalse(otherPhone.isUnlocked.first()) // a backup is never opened without the password
        assertFalse(otherPhone.unlock("wrong"))
        assertTrue(otherPhone.unlock(PASSWORD))
        assertEquals(listOf(GITHUB), otherPhone.observeEntries().first())
    }

    @Test
    fun importBackup_rejectsForeignFile_andKeepsCurrentVault() = runTest {
        repository.createVault(PASSWORD)
        repository.saveEntry(GITHUB)

        assertEquals(
            ImportResult.INVALID_FILE,
            repository.importBackup("not a backup".toByteArray())
        )

        assertEquals(listOf(GITHUB), repository.observeEntries().first())
    }

    private companion object {
        const val PASSWORD = "correct horse battery staple"
        const val NEW_PASSWORD = "a brand new master password"

        val GITHUB = VaultEntry(
            id = "1",
            title = "GitHub",
            username = "octocat",
            password = "s3cret-Pa55",
            createdAt = 1_000,
            modifiedAt = 1_000
        )
    }
}