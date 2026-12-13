import Foundation

public struct AccountPlaybackStorage {
    public struct LeaseRotation: Equatable, Sendable {
        public let previousClient: String?
        public let previousLease: String?
        public let client: String
    }

    private let defaults: UserDefaults
    private let deviceKey: String
    private let leaseClientKey: String
    private let leaseKey: String

    public let device: String

    public var leaseClient: String? {
        defaults.string(forKey: leaseClientKey)
    }

    public var lease: String? {
        get { defaults.string(forKey: leaseKey) }
        nonmutating set {
            if let newValue {
                defaults.set(newValue, forKey: leaseKey)
            } else {
                defaults.removeObject(forKey: leaseKey)
            }
        }
    }

    public init(defaults: UserDefaults = .standard, account: String) {
        self.defaults = defaults
        let prefix = "app.hito.playback.v1.\(account)"
        deviceKey = "\(prefix).device"
        leaseClientKey = "\(prefix).lease-client"
        leaseKey = "\(prefix).lease"
        for key in ["app.hito.device", "app.hito.lease-client", "app.hito.lease"] {
            defaults.removeObject(forKey: key)
        }
        if let stored = defaults.string(forKey: deviceKey), UUID(uuidString: stored) != nil {
            device = stored
        } else {
            let created = UUID().uuidString.lowercased()
            defaults.set(created, forKey: deviceKey)
            device = created
        }
    }

    public func rotateLeaseClient() -> LeaseRotation {
        let previousClient = defaults.string(forKey: leaseClientKey)
        let previousLease = defaults.string(forKey: leaseKey)
        defaults.removeObject(forKey: leaseKey)
        let client = "ios-\(UUID().uuidString.lowercased())"
        defaults.set(client, forKey: leaseClientKey)
        return LeaseRotation(previousClient: previousClient, previousLease: previousLease, client: client)
    }

    public func clearAfterStopping() {
        defaults.removeObject(forKey: deviceKey)
        defaults.removeObject(forKey: leaseClientKey)
        defaults.removeObject(forKey: leaseKey)
    }
}
