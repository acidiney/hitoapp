import Foundation
import Testing
@testable import HitoKit

@Suite struct AccountPlaybackStorageTests {
    private let legacyDeviceKey = "app.hito.device"
    private let legacyLeaseClientKey = "app.hito.lease-client"
    private let legacyLeaseKey = "app.hito.lease"

    private func isolatedDefaults() -> (name: String, defaults: UserDefaults) {
        let name = "account-playback-\(UUID().uuidString)"
        return (name, UserDefaults(suiteName: name)!)
    }

    @Test func deviceSurvivesRelaunchAndLeaseClientRotatesWithPreviousCleanup() throws {
        let (suite, defaults) = isolatedDefaults()
        defer { defaults.removePersistentDomain(forName: suite) }
        let account = "https://music.example|account-1"
        let first = AccountPlaybackStorage(defaults: defaults, account: account)
        let device = first.device
        let firstRotation = first.rotateLeaseClient()
        let firstClient = try #require(first.leaseClient)

        #expect(UUID(uuidString: device) != nil)
        #expect(firstRotation.previousClient == nil)
        #expect(firstRotation.previousLease == nil)
        #expect(firstRotation.client == firstClient)
        #expect(firstClient.hasPrefix("ios-"))
        #expect(UUID(uuidString: String(firstClient.dropFirst(4))) != nil)

        first.lease = "lease-1"
        let relaunched = AccountPlaybackStorage(defaults: defaults, account: account)
        let rotation = relaunched.rotateLeaseClient()

        #expect(relaunched.device == device)
        #expect(rotation.previousClient == firstClient)
        #expect(rotation.previousLease == "lease-1")
        #expect(relaunched.lease == nil)
        let relaunchedClient = try #require(relaunched.leaseClient)
        #expect(rotation.client == relaunchedClient)
        #expect(relaunchedClient != firstClient)
        #expect(UUID(uuidString: String(relaunchedClient.dropFirst(4))) != nil)
    }

    @Test func sameOriginDifferentUsersAndSameUserDifferentOriginsHaveSeparateState() {
        let (suite, defaults) = isolatedDefaults()
        defer { defaults.removePersistentDomain(forName: suite) }
        let first = AccountPlaybackStorage(defaults: defaults, account: "https://music.example|account-1")
        let otherUser = AccountPlaybackStorage(defaults: defaults, account: "https://music.example|account-2")
        let otherServer = AccountPlaybackStorage(defaults: defaults, account: "https://other.example|account-1")

        _ = first.rotateLeaseClient()
        first.lease = "lease-account-1"
        _ = otherUser.rotateLeaseClient()
        otherUser.lease = "lease-account-2"
        _ = otherServer.rotateLeaseClient()
        otherServer.lease = "lease-other-server"

        #expect(Set([first.device, otherUser.device, otherServer.device]).count == 3)
        let clients = [first.leaseClient, otherUser.leaseClient, otherServer.leaseClient].compactMap { $0 }
        #expect(clients.count == 3)
        #expect(Set(clients).count == 3)
        #expect(clients.allSatisfy { $0.hasPrefix("ios-") && UUID(uuidString: String($0.dropFirst(4))) != nil })
        #expect(first.lease == "lease-account-1")
        #expect(otherUser.lease == "lease-account-2")
        #expect(otherServer.lease == "lease-other-server")
    }

    @Test func legacyGlobalIdentityAndLeasesAreDiscardedWithoutCleanupOwnership() {
        let (suite, defaults) = isolatedDefaults()
        defer { defaults.removePersistentDomain(forName: suite) }
        defaults.set("legacy-device", forKey: legacyDeviceKey)
        defaults.set("legacy-client", forKey: legacyLeaseClientKey)
        defaults.set("legacy-lease", forKey: legacyLeaseKey)

        let storage = AccountPlaybackStorage(defaults: defaults, account: "https://music.example|account-1")
        let rotation = storage.rotateLeaseClient()

        #expect(defaults.object(forKey: legacyDeviceKey) == nil)
        #expect(defaults.object(forKey: legacyLeaseClientKey) == nil)
        #expect(defaults.object(forKey: legacyLeaseKey) == nil)
        #expect(storage.device != "legacy-device")
        #expect(rotation.previousClient == nil)
        #expect(rotation.previousLease == nil)
    }

    @Test func clearingDeletedAccountStorageLeavesOtherAccountAndCreatesNewDeviceOnReuse() {
        let (suite, defaults) = isolatedDefaults()
        defer { defaults.removePersistentDomain(forName: suite) }
        let deleted = AccountPlaybackStorage(defaults: defaults, account: "https://music.example|account-1")
        let other = AccountPlaybackStorage(defaults: defaults, account: "https://music.example|account-2")
        let deletedDevice = deleted.device
        let otherDevice = other.device
        _ = deleted.rotateLeaseClient()
        deleted.lease = "deleted-lease"
        _ = other.rotateLeaseClient()
        other.lease = "other-lease"

        deleted.clearAfterStopping()
        let reused = AccountPlaybackStorage(defaults: defaults, account: "https://music.example|account-1")

        #expect(deleted.lease == nil)
        #expect(deleted.leaseClient == nil)
        #expect(reused.device != deletedDevice)
        #expect(other.device == otherDevice)
        #expect(other.lease == "other-lease")
        #expect(other.leaseClient?.hasPrefix("ios-") == true)
    }
}
