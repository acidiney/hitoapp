import Foundation

public struct AudioRequest: Equatable, Sendable {
    public let leaseId: String
    public let recordingId: String
    public let sourceId: String
    public let sourceLabel: String
    public let url: URL
    public let headers: [String: String]

    public func sessionCookie(for assetURL: URL, api: HitoAPI) -> HTTPCookie? {
        guard UUID(uuidString: leaseId) != nil,
              api.address.isSameServer(as: assetURL),
              api.address.isSameServer(as: url),
              assetURL.user == nil, assetURL.password == nil, assetURL.fragment == nil,
              url.user == nil, url.password == nil, url.fragment == nil,
              url.path == api.address.url(["api", "v1", "playback", "leases", leaseId, "audio"]).path,
              assetURL.path == api.address.url(["api", "v1", "playback", "leases", leaseId, "audio"]).path,
              headers == api.authorization else { return nil }
        let token = api.token
        guard !token.isEmpty else { return nil }
        let port = String(assetURL.port ?? (assetURL.scheme == "https" ? 443 : 80))
        var properties: [HTTPCookiePropertyKey: Any] = [
            .name: "hito_session",
            .value: token,
            .path: assetURL.path,
            .version: "1",
            .port: port,
            .originURL: api.address.origin,
            .discard: "TRUE",
            HTTPCookiePropertyKey("HttpOnly"): "TRUE",
        ]
        if assetURL.scheme == "https" { properties[.secure] = "TRUE" }
        return HTTPCookie(properties: properties)
    }
}

public struct PlaybackSource: Equatable, Identifiable, Sendable {
    public let id: String
    public let label: String
    public let provider: String
    public let ready: Bool
    public let bestGuess: Bool

    public var missingFile: Bool { provider == "local" && !ready }
}

public struct Playback: Sendable {
    public enum Problem: Error, Equatable {
        case noReadySource
        case notFound(String, retryable: Bool)
    }

    public enum Finding: Equatable, Sendable {
        case found
        case notFound(String)
    }

    struct Resolve: Encodable {
        let requestId: UUID

        enum CodingKeys: String, CodingKey { case requestId = "request_id" }
    }

    struct Resolution: Decodable { let outcome: String }

    public func find(_ recording: String, request: UUID) async throws -> Finding {
        try await lookup(recording, request: request).finding
    }

    func lookup(_ recording: String, request: UUID) async throws -> (finding: Finding, retryable: Bool) {
        let resolution: Resolution
        do {
            resolution = try await api.post(["api", "v1", "recordings", recording, "sources", "resolve"], body: Resolve(requestId: request), as: Resolution.self)
        } catch HitoAPI.Problem.refused(404) {
            return (.notFound("No service knows this track"), false)
        }
        switch resolution.outcome {
        case "ready": return (.found, false)
        case "provider_unavailable": return (.notFound("The music service didn't answer"), true)
        case "protected_choice": return (.notFound("You chose a source for this track. Change it in Source."), false)
        case "cancelled": return (.notFound("The search was cancelled"), false)
        default: return (.notFound("No source found"), true)
        }
    }

    public func find(_ recordings: [String], isolation: isolated (any Actor)? = #isolation, each: (String, Finding) -> Void) async throws -> Int {
        var found = 0
        for recording in recordings {
            try Task.checkCancellation()
            let finding = try await find(recording, request: UUID())
            if finding == .found { found += 1 }
            each(recording, finding)
        }
        return found
    }

    struct Source: Decodable {
        let id: String
        let label: String
        let provider: String?
        let providerLabel: String?
        let ready: Bool
        let matchKind: String?

        enum CodingKeys: String, CodingKey {
            case id, label, ready, provider
            case providerLabel = "provider_label"
            case matchKind = "match_kind"
        }
    }

    struct Begin: Encodable {
        let recordingId: String
        let sourceId: String
        let client: String?
        let requestId: String?

        enum CodingKeys: String, CodingKey {
            case recordingId = "recording_id"
            case sourceId = "source_id"
            case client
            case requestId = "request_id"
        }
    }

    struct Lease: Decodable { let id: String }

    let api: HitoAPI

    let client: String?

    public init(api: HitoAPI, client: String? = nil) {
        self.api = api
        self.client = client
    }

    public func releaseLeft(by client: String) async {
        _ = try? await api.delete(["api", "v1", "playback", "leases"], query: [URLQueryItem(name: "client", value: client)], as: Nothing.self)
    }

    private func begin(_ body: Begin) async throws -> Lease {
        let path = ["api", "v1", "playback", "leases"]
        do {
            return try await api.post(path, body: body, as: Lease.self)
        } catch HitoAPI.Problem.noAnswer where body.requestId != nil {
            return try await api.post(path, body: body, as: Lease.self)
        }
    }

    public func sources(_ recordingId: String) async throws -> [PlaybackSource] {
        var seen: [String: Int] = [:]
        return try await listed(recordingId).map { source in
            let name = source.providerLabel ?? source.label
            let count = seen[source.provider ?? source.label, default: 0] + 1
            seen[source.provider ?? source.label] = count
            let ordinals = [2: "second", 3: "third", 4: "fourth", 5: "fifth"]
            let ordinal = ordinals[count].map { "\($0) match" } ?? "match \(count)"
            let label = count == 1 ? name : "\(name), \(ordinal)"
            return PlaybackSource(id: source.id, label: label, provider: source.provider ?? "", ready: source.ready, bestGuess: source.matchKind == "best_guess")
        }
    }

    public func prepare(_ recordingId: String, source chosen: String) async throws -> AudioRequest {
        var attempted = Set<String>()
        return try await prepare(recordingId, allowingSourceFallback: true, attempted: &attempted) { $0.id == chosen }
    }

    public func renew(_ audio: AudioRequest) async throws -> AudioRequest {
        do {
            _ = try await api.get(["api", "v1", "playback", "leases", audio.leaseId], as: Lease.self)
            return audio
        } catch HitoAPI.Problem.refused(404) {
            return try await prepare(audio.recordingId, source: audio.sourceId)
        }
    }

    public func release(_ leaseId: String) async {
        _ = try? await api.delete(["api", "v1", "playback", "leases", leaseId], as: Nothing.self)
    }

    private func listed(_ recordingId: String) async throws -> [Source] {
        try await api.get(["api", "v1", "recordings", recordingId, "playback-sources"], as: [Source].self)
    }

    public func acquire(_ recordingId: String, skipping tried: Set<String> = [], allowingSourceFallback: Bool = true) async throws -> AudioRequest {
        var attempted = tried
        do {
            return try await prepare(recordingId, allowingSourceFallback: allowingSourceFallback, attempted: &attempted)
        } catch Problem.noReadySource {
            guard SourceFallback.allows(tried: attempted.count, enabled: allowingSourceFallback) else { throw Problem.noReadySource }
            let lookup = try await lookup(recordingId, request: UUID())
            if case let .notFound(reason) = lookup.finding {
                throw Problem.notFound(reason, retryable: lookup.retryable)
            }
            return try await prepare(recordingId, allowingSourceFallback: allowingSourceFallback, attempted: &attempted)
        }
    }

    public func acquire(_ recordingId: String, avoiding failed: Set<String>, allowingSourceFallback: Bool) async throws -> AudioRequest {
        guard !failed.isEmpty else { return try await acquire(recordingId, allowingSourceFallback: allowingSourceFallback) }
        do {
            return try await acquire(recordingId, skipping: failed, allowingSourceFallback: allowingSourceFallback)
        } catch is Problem {
            return try await acquire(recordingId, allowingSourceFallback: allowingSourceFallback)
        }
    }

    public func locate(_ recordingId: String) async throws {
        if try await listed(recordingId).contains(where: \.ready) { return }
        let lookup = try await lookup(recordingId, request: UUID())
        if case let .notFound(reason) = lookup.finding {
            throw Problem.notFound(reason, retryable: lookup.retryable)
        }
    }

    public func prepare(_ recordingId: String, skipping tried: Set<String> = [], allowingSourceFallback: Bool = true) async throws -> AudioRequest {
        var attempted = tried
        return try await prepare(recordingId, allowingSourceFallback: allowingSourceFallback, attempted: &attempted)
    }

    private func prepare(_ recordingId: String, allowingSourceFallback: Bool, attempted: inout Set<String>, where include: (Source) -> Bool = { _ in true }) async throws -> AudioRequest {
        let sources = try await listed(recordingId)
        var inconclusive: HitoAPI.Problem?
        for source in sources where source.ready && include(source) {
            guard SourceFallback.allows(tried: attempted.count, enabled: allowingSourceFallback) else { break }
            if attempted.contains(source.id) { continue }
            try Task.checkCancellation()
            attempted.insert(source.id)
            let lease: Lease
            do {
                lease = try await begin(Begin(recordingId: recordingId, sourceId: source.id, client: client, requestId: client.map { _ in UUID().uuidString.lowercased() }))
            } catch HitoAPI.Problem.refused(404), HitoAPI.Problem.refused(409) {
                guard allowingSourceFallback else { throw Problem.noReadySource }
                continue
            } catch HitoAPI.Problem.unexpected(502) where allowingSourceFallback {
                inconclusive = .unexpected(502)
                continue
            }
            return AudioRequest(
                leaseId: lease.id,
                recordingId: recordingId,
                sourceId: source.id,
                sourceLabel: source.providerLabel ?? source.label,
                url: api.address.url(["api", "v1", "playback", "leases", lease.id, "audio"]),
                headers: api.authorization
            )
        }
        if let inconclusive { throw inconclusive }
        throw Problem.noReadySource
    }
}
