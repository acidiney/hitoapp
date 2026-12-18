package app.hito.kit.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountPlaybackStorageTests {
    private val legacyDeviceKey: String = "app.hito.device"
    private val legacyLeaseClientKey: String = "app.hito.lease-client"
    private val legacyLeaseKey: String = "app.hito.lease"

    @Test
    fun deviceSurvivesRelaunchAndLeaseClientRotatesWithPreviousCleanup() {
        val store = InMemoryKeyValueStore()
        val account = "https://music.example|account-1"
        val first = AccountPlaybackStorage(store = store, account = account)
        val device = first.device
        val firstRotation = first.rotateLeaseClient()
        val firstClient = first.leaseClient!!

        assertTrue(AccountPlaybackStorage.isValidUuid(device))
        assertNull(firstRotation.previousClient)
        assertNull(firstRotation.previousLease)
        assertEquals(firstClient, firstRotation.client)
        assertTrue(firstClient.startsWith("android-"))
        assertTrue(AccountPlaybackStorage.isValidUuid(firstClient.removePrefix("android-")))

        first.lease = "lease-1"
        val relaunched = AccountPlaybackStorage(store = store, account = account)
        val rotation = relaunched.rotateLeaseClient()

        assertEquals(device, relaunched.device)
        assertEquals(firstClient, rotation.previousClient)
        assertEquals("lease-1", rotation.previousLease)
        assertNull(relaunched.lease)
        val relaunchedClient = relaunched.leaseClient!!
        assertEquals(relaunchedClient, rotation.client)
        assertNotEquals(firstClient, relaunchedClient)
        assertTrue(AccountPlaybackStorage.isValidUuid(relaunchedClient.removePrefix("android-")))
    }

    @Test
    fun sameOriginDifferentUsersAndSameUserDifferentOriginsHaveSeparateState() {
        val store = InMemoryKeyValueStore()
        val first = AccountPlaybackStorage(store = store, account = "https://music.example|account-1")
        val otherUser = AccountPlaybackStorage(store = store, account = "https://music.example|account-2")
        val otherServer = AccountPlaybackStorage(store = store, account = "https://other.example|account-1")

        first.rotateLeaseClient()
        first.lease = "lease-account-1"
        otherUser.rotateLeaseClient()
        otherUser.lease = "lease-account-2"
        otherServer.rotateLeaseClient()
        otherServer.lease = "lease-other-server"

        assertEquals(3, setOf(first.device, otherUser.device, otherServer.device).size)
        val clients = listOfNotNull(first.leaseClient, otherUser.leaseClient, otherServer.leaseClient)
        assertEquals(3, clients.size)
        assertEquals(3, clients.toSet().size)
        assertTrue(clients.all { it.startsWith("android-") && AccountPlaybackStorage.isValidUuid(it.removePrefix("android-")) })
        assertEquals("lease-account-1", first.lease)
        assertEquals("lease-account-2", otherUser.lease)
        assertEquals("lease-other-server", otherServer.lease)
    }

    @Test
    fun legacyGlobalIdentityAndLeasesAreDiscardedWithoutCleanupOwnership() {
        val store = InMemoryKeyValueStore()
        store.putString(legacyDeviceKey, "legacy-device")
        store.putString(legacyLeaseClientKey, "legacy-client")
        store.putString(legacyLeaseKey, "legacy-lease")

        val storage = AccountPlaybackStorage(store = store, account = "https://music.example|account-1")
        val rotation = storage.rotateLeaseClient()

        assertNull(store.getString(legacyDeviceKey))
        assertNull(store.getString(legacyLeaseClientKey))
        assertNull(store.getString(legacyLeaseKey))
        assertNotEquals("legacy-device", storage.device)
        assertNull(rotation.previousClient)
        assertNull(rotation.previousLease)
    }

    @Test
    fun clearingDeletedAccountStorageLeavesOtherAccountAndCreatesNewDeviceOnReuse() {
        val store = InMemoryKeyValueStore()
        val deleted = AccountPlaybackStorage(store = store, account = "https://music.example|account-1")
        val other = AccountPlaybackStorage(store = store, account = "https://music.example|account-2")
        val deletedDevice = deleted.device
        val otherDevice = other.device
        deleted.rotateLeaseClient()
        deleted.lease = "deleted-lease"
        other.rotateLeaseClient()
        other.lease = "other-lease"

        deleted.clearAfterStopping()
        val reused = AccountPlaybackStorage(store = store, account = "https://music.example|account-1")

        assertNull(deleted.lease)
        assertNull(deleted.leaseClient)
        assertNotEquals(deletedDevice, reused.device)
        assertEquals(otherDevice, other.device)
        assertEquals("other-lease", other.lease)
        assertNotNull(other.leaseClient)
        assertTrue(other.leaseClient!!.startsWith("android-"))
    }
}
