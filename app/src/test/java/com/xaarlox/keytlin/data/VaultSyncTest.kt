package com.xaarlox.keytlin.data

import com.xaarlox.keytlin.domain.models.VaultEntry
import com.xaarlox.keytlin.testutil.FakeSyncServer
import com.xaarlox.keytlin.testutil.TestDevice
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Synchronization between two devices through one (fake) server.
 * Each device is a real DefaultVaultRepository; only storage and HTTP are replaced
 */
class VaultSyncTest {

    private val server = FakeSyncServer()
    private val phone = TestDevice(server)
    private val tablet = TestDevice(server)

    @Test
    fun firstSync_registersVaultAndUploadsOnlyCiphertext() = runTest {
        phone.repository.createVault(PASSWORD)
        phone.repository.saveEntry(entry("github", "GitHub"))

        assertEquals(SyncResult.SYNCED, phone.repository.sync())

        val info = phone.repository.getSyncInfo()
        assertNotNull(info.syncCode)
        assertFalse(info.hasPendingChanges)
        val blob = String(server.blobOf(info.syncCode!!)!!, Charsets.ISO_8859_1)
        assertFalse(blob.contains("GitHub"))
        assertFalse(blob.contains("password-github"))
    }

    @Test
    fun secondDevice_restoresBySyncCode_andOpensWithSameMasterPassword() = runTest {
        phone.repository.createVault(PASSWORD)
        phone.repository.saveEntry(entry("github", "GitHub"))
        phone.repository.sync()
        val code = phone.repository.getSyncInfo().syncCode!!

        // Users may type the code with spaces or in upper case
        assertEquals(
            RestoreResult.SUCCESS,
            tablet.repository.restoreFromSyncCode("  ${code.uppercase()} ")
        )

        assertFalse(tablet.repository.isUnlocked.first())
        assertFalse(tablet.repository.unlock("wrong"))
        assertTrue(tablet.repository.unlock(PASSWORD))
        assertEquals(setOf("GitHub"), titles(tablet))
    }

    @Test
    fun restoreFromSyncCode_reportsUnknownAndEmptyCodes() = runTest {
        assertEquals(RestoreResult.NOT_FOUND, tablet.repository.restoreFromSyncCode("not-a-code"))
        assertEquals(
            RestoreResult.NOT_FOUND,
            tablet.repository.restoreFromSyncCode("00000000-0000-4000-8000-000000000000")
        )
        assertEquals(
            RestoreResult.EMPTY_VAULT,
            tablet.repository.restoreFromSyncCode(server.register())
        )
    }

    @Test
    fun editsOnBothDevices_areMergedEverywhere() = runTest {
        pairDevices()

        phone.repository.saveEntry(entry("mail", "Mail"))
        tablet.repository.saveEntry(entry("bank", "Bank"))
        tablet.repository.deleteEntry("github")

        assertEquals(SyncResult.SYNCED, phone.repository.sync())
        assertEquals(SyncResult.SYNCED, tablet.repository.sync())
        assertEquals(SyncResult.SYNCED, phone.repository.sync())

        assertEquals(setOf("Mail", "Bank"), titles(phone))
        assertEquals(setOf("Mail", "Bank"), titles(tablet))
    }

    @Test
    fun syncWithoutChanges_doesNotUploadAgain() = runTest {
        pairDevices()
        val uploads = server.uploadCount

        assertEquals(SyncResult.SYNCED, phone.repository.sync())
        assertEquals(SyncResult.SYNCED, tablet.repository.sync())

        assertEquals(uploads, server.uploadCount)
        assertFalse(phone.repository.getSyncInfo().hasPendingChanges)
    }

    @Test
    fun conflictingUpload_isRetriedAfterMerging() = runTest {
        pairDevices()
        tablet.repository.saveEntry(entry("bank", "Bank"))

        // The phone uploads between the tablet's download and upload → the server answers 409
        server.beforeNextUpload = {
            phone.repository.saveEntry(entry("mail", "Mail"))
            assertEquals(SyncResult.SYNCED, phone.repository.sync())
        }
        assertEquals(SyncResult.SYNCED, tablet.repository.sync())
        assertEquals(SyncResult.SYNCED, phone.repository.sync())

        assertEquals(setOf("GitHub", "Mail", "Bank"), titles(tablet))
        assertEquals(setOf("GitHub", "Mail", "Bank"), titles(phone))
    }

    @Test
    fun masterPasswordChangedOnOtherDevice_isAdoptedAfterAskingForIt() = runTest {
        pairDevices()
        tablet.repository.saveEntry(entry("bank", "Bank")) // not yet synced

        assertEquals(
            ChangePasswordResult.SUCCESS,
            phone.repository.changeMasterPassword(PASSWORD, NEW_PASSWORD)
        )

        assertEquals(SyncResult.PASSWORD_CHANGED, tablet.repository.sync())
        assertEquals(SyncResult.WRONG_PASSWORD, tablet.repository.syncWithNewPassword(PASSWORD))
        assertEquals(SyncResult.SYNCED, tablet.repository.syncWithNewPassword(NEW_PASSWORD))

        tablet.repository.lock()
        assertFalse(tablet.repository.unlock(PASSWORD))
        assertTrue(tablet.repository.unlock(NEW_PASSWORD))
        assertEquals(SyncResult.SYNCED, phone.repository.sync())
        assertEquals(setOf("GitHub", "Bank"), titles(phone))
    }

    @Test
    fun vaultDeletedFromServer_unbindsDevice_andNextSyncGetsNewCode() = runTest {
        pairDevices()
        val oldCode = phone.repository.getSyncInfo().syncCode!!
        server.deleteOnServer(oldCode)

        assertEquals(SyncResult.VAULT_NOT_ON_SERVER, phone.repository.sync())
        assertNull(phone.repository.getSyncInfo().syncCode)

        assertEquals(SyncResult.SYNCED, phone.repository.sync())
        assertNotEquals(oldCode, phone.repository.getSyncInfo().syncCode)
    }

    @Test
    fun syncOffline_keepsChangesPending() = runTest {
        pairDevices()
        phone.repository.saveEntry(entry("mail", "Mail"))
        server.offline = true

        assertEquals(SyncResult.NETWORK_ERROR, phone.repository.sync())
        assertTrue(phone.repository.getSyncInfo().hasPendingChanges)

        server.offline = false
        assertEquals(SyncResult.SYNCED, phone.repository.sync())
        assertEquals(SyncResult.SYNCED, tablet.repository.sync())
        assertEquals(setOf("GitHub", "Mail"), titles(tablet))
    }

    /** Phone creates a vault with one entry and syncs; tablet restores it and unlocks */
    private suspend fun pairDevices() {
        phone.repository.createVault(PASSWORD)
        phone.repository.saveEntry(entry("github", "GitHub"))
        assertEquals(SyncResult.SYNCED, phone.repository.sync())
        val code = phone.repository.getSyncInfo().syncCode!!
        assertEquals(RestoreResult.SUCCESS, tablet.repository.restoreFromSyncCode(code))
        assertTrue(tablet.repository.unlock(PASSWORD))
    }

    private suspend fun titles(device: TestDevice): Set<String> =
        device.repository.observeEntries().first().map { it.title }.toSet()

    private fun entry(id: String, title: String) = VaultEntry(
        id = id,
        title = title,
        username = "user-$id",
        password = "password-$id",
        createdAt = 1_000,
        modifiedAt = 1_000
    )

    private companion object {
        const val PASSWORD = "correct horse battery staple"
        const val NEW_PASSWORD = "a brand new master password"
    }
}