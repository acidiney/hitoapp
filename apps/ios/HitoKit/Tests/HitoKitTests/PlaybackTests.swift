import Foundation
import Testing
@testable import HitoKit

@Suite struct PlaybackTests {
    let address = try! ServerAddressInput(parsing: "http://192.168.1.20:8080").candidates[0]
    let sources = #"[{"id":"s0","recording_id":"r1","provider":"youtube","label":"YouTube","ready":false,"can_prepare":true,"match_kind":"best_guess"},{"id":"s1","recording_id":"r1","provider":"local","label":"Local file","ready":true,"can_prepare":false,"match_kind":"verified"},{"id":"s2","recording_id":"r1","provider":"youtube","label":"YouTube","provider_label":"YouTube","ready":true,"can_prepare":false,"match_kind":"best_guess"}]"#
    let lease = #"{"id":"6f0b7c1e-0000-4000-8000-000000000001","expires_at":1900000000}"#

    func playback(_ fake: FakeServer) -> Playback {
        Playback(api: HitoAPI(address: address, token: "session-token-1", session: fake.session))
    }

    @Test func theFirstReadySourceInTheListenersOrderIsLeased() async throws {
        let fake = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, sources),
            "POST /api/v1/playback/leases": .json(200, lease),
        ])
        let audio = try await playback(fake).prepare("r1")
        #expect(audio.sourceId == "s1")
        #expect(audio.sourceLabel == "Local file")
        #expect(audio.url.absoluteString == "http://192.168.1.20:8080/api/v1/playback/leases/6f0b7c1e-0000-4000-8000-000000000001/audio")
        #expect(audio.headers == ["Authorization": "Bearer session-token-1"])
        let begin = try #require(fake.requests.last)
        #expect(begin.header("x-hito-request") == "1")
        #expect(begin.json == ["recording_id": "r1", "source_id": "s1"])
    }

    @Test func aTaggedPlayerNamesItsRunAndEachLeaseRequest() async throws {
        let fake = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, sources),
            "POST /api/v1/playback/leases": .json(200, lease),
        ])
        let tagged = Playback(api: HitoAPI(address: address, token: "session-token-1", session: fake.session), client: "ios-run-2")
        _ = try await tagged.prepare("r1")
        let begin = try #require(fake.requests.last?.json)
        #expect(begin["client"] == "ios-run-2")
        #expect(UUID(uuidString: begin["request_id"] ?? "") != nil)
    }

    @Test func aLostAnswerIsAskedAgainWithTheSameRequestOnce() async throws {
        let fake = FakeServer(
            routes: ["GET /api/v1/recordings/r1/playback-sources": .json(200, sources)],
            failures: ["http://192.168.1.20:8080/api/v1/playback/leases": URLError(.networkConnectionLost)]
        )
        let tagged = Playback(api: HitoAPI(address: address, token: "session-token-1", session: fake.session), client: "ios-run-2")
        await #expect(throws: (any Error).self) { try await tagged.prepare("r1") }
        let begins = fake.requests.filter { $0.line == "POST http://192.168.1.20:8080/api/v1/playback/leases" }.compactMap { $0.json?["request_id"] }
        #expect(begins.count == 2)
        #expect(Set(begins).count == 1)
    }

    @Test func theLeasesAnEarlierRunLeftAreReturnedByItsTag() async throws {
        let fake = FakeServer(routes: ["DELETE /api/v1/playback/leases": .text(204, "")])
        await playback(fake).releaseLeft(by: "ios-run-1")
        let release = try #require(fake.requests.last)
        #expect(release.line == "DELETE /api/v1/playback/leases")
        #expect(release.query == "client=ios-run-1")
        #expect(release.header("x-hito-request") == "1")
    }

    @Test func aServerThatDoesNotNameTheMatchKindStillPlays() async throws {
        let older = #"[{"id":"s1","recording_id":"r1","label":"Local file","ready":true,"can_prepare":false}]"#
        let fake = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, older),
            "POST /api/v1/playback/leases": .json(200, lease),
        ])
        #expect(try await playback(fake).prepare("r1").sourceId == "s1")
        #expect(try await playback(fake).sources("r1").map(\.label) == ["Local file"])
    }

    @Test func aLeaseIsReleasedWhenTheTrackIsDone() async throws {
        let fake = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, sources),
            "POST /api/v1/playback/leases": .json(200, lease),
            "DELETE /api/v1/playback/leases/6f0b7c1e-0000-4000-8000-000000000001": .text(204, ""),
        ])
        let audio = try await playback(fake).prepare("r1")
        #expect(audio.leaseId == "6f0b7c1e-0000-4000-8000-000000000001")
        await playback(fake).release(audio.leaseId)
        let release = try #require(fake.requests.last)
        #expect(release.line == "DELETE /api/v1/playback/leases/6f0b7c1e-0000-4000-8000-000000000001")
        #expect(release.header("x-hito-request") == "1")
    }

    @Test func afterASourceFailsTheNextReadyOneIsTried() async throws {
        let fake = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, sources),
            "POST /api/v1/playback/leases": .json(200, lease),
        ])
        let audio = try await playback(fake).prepare("r1", skipping: ["s1"])
        #expect(audio.sourceId == "s2")
        #expect(audio.sourceLabel == "YouTube")
    }

    @Test func aTrackWithNoReadySourceSaysSo() async {
        let fake = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, sources),
        ])
        await #expect(throws: Playback.Problem.noReadySource) {
            try await playback(fake).prepare("r1", skipping: ["s1", "s2"])
        }
        #expect(!fake.requests.contains { $0.line == "POST /api/v1/playback/leases" })
    }

    @Test func aRefusedLeaseMovesOnToTheNextSource() async throws {
        for status in [404, 409] {
            let fake = FakeServer(routes: [
                "GET /api/v1/recordings/r1/playback-sources": .json(200, sources),
                "POST /api/v1/playback/leases": .json(status, #"{"error":"Source is not available"}"#),
            ])
            await #expect(throws: Playback.Problem.noReadySource) {
                try await playback(fake).prepare("r1")
            }
            #expect(fake.requests.filter { $0.line == "POST /api/v1/playback/leases" }.compactMap { $0.json?["source_id"] } == ["s1", "s2"])
        }
    }

    @Test func disabledFallbackStopsAfterTheFirstRefusedReadySource() async {
        let fake = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, sources),
            "POST /api/v1/playback/leases": .json(404, #"{"error":"Source is not available"}"#),
        ])
        await #expect(throws: Playback.Problem.noReadySource) {
            try await playback(fake).acquire("r1", allowingSourceFallback: false)
        }
        #expect(fake.requests.filter { $0.line == "POST /api/v1/playback/leases" }.compactMap { $0.json?["source_id"] } == ["s1"])
        #expect(!fake.requests.contains { $0.line == "POST /api/v1/recordings/r1/sources/resolve" })
    }

    @Test func failedLeaseAttemptsCountAgainstTheSixSourceLimit() async {
        let manySources = (0..<8).map { index in
            #"{"id":"s\#(index)","recording_id":"r1","provider":"service","label":"Service","ready":true,"can_prepare":false}"#
        }.joined(separator: ",")
        let fake = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, "[\(manySources)]"),
            "POST /api/v1/playback/leases": .json(502, #"{"error":"Temporarily unavailable"}"#),
        ])
        await #expect(throws: HitoAPI.Problem.unexpected(502)) {
            try await playback(fake).prepare("r1")
        }
        #expect(fake.requests.filter { $0.line == "POST /api/v1/playback/leases" }.count == SourceFallback.attempts)
    }

    @Test func inconclusiveLeaseFailuresPropagateInsteadOfBecomingNoSource() async {
        func failure(_ answer: FakeServer.Answer) async -> HitoAPI.Problem? {
            let fake = FakeServer(routes: [
                "GET /api/v1/recordings/r1/playback-sources": .json(200, sources),
                "POST /api/v1/playback/leases": answer,
            ])
            do {
                _ = try await playback(fake).acquire("r1")
                return nil
            } catch {
                return error as? HitoAPI.Problem
            }
        }

        #expect(await failure(.json(429, #"{"error":"Too many requests"}"#)) == .refused(429))
        #expect(await failure(.json(403, #"{"error":"Forbidden"}"#)) == .refused(403))
        #expect(await failure(.json(401, #"{"error":"Sign in again"}"#)) == .signedOut)
        #expect(await failure(.json(423, #"{"error":"Locked"}"#)) == .locked)
        #expect(await failure(.json(409, #"{"code":"plugin_credentials_required","message":"Connect again"}"#)) == .credentialsRequired)
    }

    @Test func aBusyPlaybackProviderIsNotMistakenForAnUnavailableSource() async {
        let fake = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, sources),
            "POST /api/v1/playback/leases": .json(409, #"{"code":"provider_busy","message":"Try again shortly"}"#),
        ])
        await #expect(throws: HitoAPI.Problem.providerBusy) {
            try await playback(fake).acquire("r1")
        }
        #expect(fake.requests.filter { $0.line == "POST /api/v1/playback/leases" }.count == 1)
        #expect(!fake.requests.contains { $0.line == "POST /api/v1/recordings/r1/sources/resolve" })
    }

    @Test func aBadGatewayLeaseMayFallThroughToAnotherReadySourceButNeverMeansNoSource() async throws {
        let nextWorks = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, sources),
            "POST /api/v1/playback/leases": .sequence([
                .json(502, #"{"error":"Provider gateway failed"}"#),
                .json(200, lease),
            ]),
        ])
        #expect(try await playback(nextWorks).prepare("r1").sourceId == "s2")

        let allFail = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, sources),
            "POST /api/v1/playback/leases": .json(502, #"{"error":"Provider gateway failed"}"#),
        ])
        await #expect(throws: HitoAPI.Problem.unexpected(502)) {
            try await playback(allFail).prepare("r1")
        }
        #expect(allFail.requests.filter { $0.line == "POST /api/v1/playback/leases" }.count == 2)

        let fallbackDisabled = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, sources),
            "POST /api/v1/playback/leases": .json(502, #"{"error":"Provider gateway failed"}"#),
        ])
        await #expect(throws: HitoAPI.Problem.unexpected(502)) {
            try await playback(fallbackDisabled).acquire("r1", allowingSourceFallback: false)
        }
        #expect(fallbackDisabled.requests.filter { $0.line == "POST /api/v1/playback/leases" }.count == 1)
    }

    @Test func inconclusivePlaybackSourcesAndResolutionFailuresPropagate() async {
        let listing = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(503, #"{"error":"Unavailable"}"#),
        ])
        await #expect(throws: HitoAPI.Problem.unexpected(503)) {
            try await playback(listing).acquire("r1")
        }

        let none = #"[{"id":"s0","recording_id":"r1","provider":"youtube","label":"YouTube","ready":false,"can_prepare":true}]"#
        let resolution = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, none),
            "POST /api/v1/recordings/r1/sources/resolve": .json(503, #"{"error":"Unavailable"}"#),
        ])
        await #expect(throws: HitoAPI.Problem.unexpected(503)) {
            try await playback(resolution).acquire("r1")
        }
    }

    @Test func disabledFallbackStillResolvesWhenNoSourceIsReady() async {
        let none = #"[{"id":"s0","recording_id":"r1","provider":"youtube","label":"YouTube","ready":false,"can_prepare":true}]"#
        let fake = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, none),
            "POST /api/v1/recordings/r1/sources/resolve": .json(200, #"{"outcome":"ready","sources":[]}"#),
        ])
        await #expect(throws: Playback.Problem.noReadySource) {
            try await playback(fake).acquire("r1", allowingSourceFallback: false)
        }
        #expect(fake.requests.contains { $0.line == "POST /api/v1/recordings/r1/sources/resolve" })
        #expect(!fake.requests.contains { $0.line == "POST /api/v1/playback/leases" })
    }

    @Test func aResolutionOutageDoesNotMarkTheUpcomingTrackUnplayable() async {
        let none = #"[{"id":"s0","recording_id":"r1","provider":"youtube","label":"YouTube","ready":false,"can_prepare":true}]"#
        let fake = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, none),
            "POST /api/v1/recordings/r1/sources/resolve": .json(503, #"{"error":"Unavailable"}"#),
        ])
        var upcoming = Lookahead()
        do {
            _ = try await playback(fake).acquire("r1")
        } catch {
            #expect(upcoming.missed("r1", Lookahead.Miss(error)) == 2)
        }
        #expect(upcoming.target(["r1", "r2"]) == "r1")
        #expect(upcoming.passing(["r1", "r2"], on: .ended) == 0)
    }

    @Test func locatingATrackThatAlreadyHasASourceDoesNotSearchOrTakeALease() async throws {
        let fake = FakeServer(routes: ["GET /api/v1/recordings/r1/playback-sources": .json(200, sources)])
        try await playback(fake).locate("r1")
        #expect(fake.requests.map(\.line) == ["GET /api/v1/recordings/r1/playback-sources"])
    }

    @Test func locatingATrackWithoutASourceSearchesWithoutTakingALease() async throws {
        let none = #"[{"id":"s0","recording_id":"r1","provider":"youtube","label":"YouTube","ready":false,"can_prepare":true}]"#
        let found = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, none),
            "POST /api/v1/recordings/r1/sources/resolve": .json(200, #"{"outcome":"ready","sources":[]}"#),
        ])
        try await playback(found).locate("r1")
        #expect(found.requests.map(\.line) == ["GET /api/v1/recordings/r1/playback-sources", "POST /api/v1/recordings/r1/sources/resolve"])

        let missing = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, none),
            "POST /api/v1/recordings/r1/sources/resolve": .json(200, #"{"outcome":"provider_unavailable","sources":[]}"#),
        ])
        await #expect(throws: Playback.Problem.notFound("The music service didn't answer", retryable: true)) {
            try await playback(missing).locate("r1")
        }
    }

    @Test func aSourceToAvoidIsUsedAgainOnlyWhenNothingElsePlays() async throws {
        let both = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, sources),
            "POST /api/v1/playback/leases": .json(200, lease),
        ])
        #expect(try await playback(both).acquire("r1", avoiding: ["s1"], allowingSourceFallback: true).sourceId == "s2")

        let one = #"[{"id":"s1","recording_id":"r1","provider":"local","label":"Local file","ready":true,"can_prepare":false}]"#
        let only = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, one),
            "POST /api/v1/recordings/r1/sources/resolve": .json(200, #"{"outcome":"not_found","sources":[]}"#),
            "POST /api/v1/playback/leases": .json(200, lease),
        ])
        #expect(try await playback(only).acquire("r1", avoiding: ["s1"], allowingSourceFallback: true).sourceId == "s1")
        #expect(try await playback(only).acquire("r1", avoiding: ["s1"], allowingSourceFallback: false).sourceId == "s1")
    }

    @Test func renewingAnExistingLeasePropagatesServerOutages() async {
        let audio = AudioRequest(leaseId: "6f0b7c1e-0000-4000-8000-000000000001", recordingId: "r1", sourceId: "s2", sourceLabel: "YouTube", url: address.url(["api", "v1", "playback", "leases", "6f0b7c1e-0000-4000-8000-000000000001", "audio"]), headers: [:])
        let fake = FakeServer(routes: [
            "GET /api/v1/playback/leases/6f0b7c1e-0000-4000-8000-000000000001": .json(503, #"{"error":"Unavailable"}"#),
        ])
        await #expect(throws: HitoAPI.Problem.unexpected(503)) {
            try await playback(fake).renew(audio)
        }
    }

    @Test func theSourcesForATrackAreListedInTheListenersOrder() async throws {
        let fake = FakeServer(routes: ["GET /api/v1/recordings/r1/playback-sources": .json(200, sources)])
        let listed = try await playback(fake).sources("r1")
        #expect(listed == [
            PlaybackSource(id: "s0", label: "YouTube", provider: "youtube", ready: false, bestGuess: true),
            PlaybackSource(id: "s1", label: "Local file", provider: "local", ready: true, bestGuess: false),
            PlaybackSource(id: "s2", label: "YouTube, second match", provider: "youtube", ready: true, bestGuess: true),
        ])
    }

    @Test func aLocalSourceThatIsNotReadyHasNoFile() async throws {
        let missing = #"[{"id":"s1","recording_id":"r1","provider":"local","label":"Local file","ready":false,"can_prepare":false,"match_kind":"verified"}]"#
        let fake = FakeServer(routes: ["GET /api/v1/recordings/r1/playback-sources": .json(200, missing)])
        let listed = try await playback(fake).sources("r1")
        #expect(listed.map(\.missingFile) == [true])
    }

    @Test func aThirdMatchFromTheSameProviderIsNamedSo() async throws {
        let three = #"[{"id":"a","recording_id":"r1","provider":"youtube","label":"YouTube","ready":true,"can_prepare":false,"match_kind":"verified"},{"id":"b","recording_id":"r1","provider":"youtube","label":"YouTube","ready":true,"can_prepare":false,"match_kind":"verified"},{"id":"c","recording_id":"r1","provider":"youtube","label":"YouTube","ready":false,"can_prepare":false,"match_kind":"verified"}]"#
        let fake = FakeServer(routes: ["GET /api/v1/recordings/r1/playback-sources": .json(200, three)])
        let listed = try await playback(fake).sources("r1")
        #expect(listed.map(\.label) == ["YouTube", "YouTube, second match", "YouTube, third match"])
    }

    @Test func aChosenSourceIsLeasedEvenWhenAnotherComesFirst() async throws {
        let fake = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, sources),
            "POST /api/v1/playback/leases": .json(200, lease),
        ])
        let audio = try await playback(fake).prepare("r1", source: "s2")
        #expect(audio.sourceId == "s2")
        #expect(fake.requests.last?.json == ["recording_id": "r1", "source_id": "s2"])
    }

    @Test func findingASourceSaysWhatHappened() async throws {
        let request = UUID(uuidString: "7B0A62C1-58E4-4D2B-9C59-7C1D1B0D3A11")!
        func answer(_ outcome: String) -> String {
            #"{"request_id":"7B0A62C1-58E4-4D2B-9C59-7C1D1B0D3A11","resolution_id":"8B0A62C1-58E4-4D2B-9C59-7C1D1B0D3A11","recording_id":"r1","outcome":"\#(outcome)","sources":[]}"#
        }
        let ready = FakeServer(routes: ["POST /api/v1/recordings/r1/sources/resolve": .json(200, answer("ready"))])
        #expect(try await playback(ready).find("r1", request: request) == .found)
        #expect((ready.requests.first?.json?["request_id"])?.uppercased() == request.uuidString)
        let none = FakeServer(routes: ["POST /api/v1/recordings/r1/sources/resolve": .json(200, answer("no_suitable_source"))])
        #expect(try await playback(none).find("r1", request: request) == .notFound("No source found"))
        let down = FakeServer(routes: ["POST /api/v1/recordings/r1/sources/resolve": .json(200, answer("provider_unavailable"))])
        #expect(try await playback(down).find("r1", request: request) == .notFound("The music service didn't answer"))
        let local = FakeServer(routes: ["POST /api/v1/recordings/r1/sources/resolve": .json(404, #"{"error":"Resource not found"}"#)])
        #expect(try await playback(local).find("r1", request: request) == .notFound("No service knows this track"))
    }

    @Test func findingManyTracksReportsEachOneWithItsOwnRequest() async throws {
        let server = FakeServer(routes: [
            "POST /api/v1/recordings/r1/sources/resolve": .json(200, #"{"outcome":"ready","sources":[]}"#),
            "POST /api/v1/recordings/r2/sources/resolve": .json(404, #"{"error":"Resource not found"}"#),
        ])
        var seen: [String: Playback.Finding] = [:]
        let found = try await playback(server).find(["r1", "r2"]) { seen[$0] = $1 }
        #expect(found == 1)
        #expect(seen == ["r1": .found, "r2": .notFound("No service knows this track")])
        let requests = server.requests.compactMap { $0.json?["request_id"] }
        #expect(requests.count == 2)
        #expect(Set(requests).count == 2)
    }
    @Test func aTrackWithNoReadySourceIsLookedUpThenPlayed() async throws {
        let none = #"[{"id":"s0","recording_id":"r1","provider":"youtube","label":"YouTube","ready":false,"can_prepare":true}]"#
        let fake = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .sequence([.json(200, none), .json(200, sources)]),
            "POST /api/v1/recordings/r1/sources/resolve": .json(200, #"{"outcome":"ready","sources":[]}"#),
            "POST /api/v1/playback/leases": .json(200, lease),
        ])
        let audio = try await playback(fake).acquire("r1")
        #expect(audio.sourceId == "s1")
        #expect(fake.requests.map(\.line) == [
            "GET /api/v1/recordings/r1/playback-sources",
            "POST /api/v1/recordings/r1/sources/resolve",
            "GET /api/v1/recordings/r1/playback-sources",
            "POST /api/v1/playback/leases",
        ])
    }

    @Test func aTrackNoServiceCanFindSaysWhy() async {
        let none = #"[{"id":"s0","recording_id":"r1","provider":"youtube","label":"YouTube","ready":false,"can_prepare":true}]"#
        let fake = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, none),
            "POST /api/v1/recordings/r1/sources/resolve": .json(200, #"{"outcome":"no_suitable_source","sources":[]}"#),
        ])
        await #expect(throws: Playback.Problem.notFound("No source found", retryable: true)) {
            try await playback(fake).acquire("r1")
        }
    }
    @Test func onlyMissesThatMayPassAreRetried() async {
        let none = #"[{"id":"s0","recording_id":"r1","provider":"youtube","label":"YouTube","ready":false,"can_prepare":true}]"#
        func miss(_ answer: FakeServer.Answer) async -> Playback.Problem? {
            let fake = FakeServer(routes: [
                "GET /api/v1/recordings/r1/playback-sources": .json(200, none),
                "POST /api/v1/recordings/r1/sources/resolve": answer,
            ])
            do {
                _ = try await playback(fake).acquire("r1")
                return nil
            } catch {
                return error as? Playback.Problem
            }
        }
        #expect(await miss(.json(200, #"{"outcome":"provider_unavailable","sources":[]}"#)) == .notFound("The music service didn't answer", retryable: true))
        #expect(await miss(.json(200, #"{"outcome":"protected_choice","sources":[]}"#)) == .notFound("You chose a source for this track. Change it in Source.", retryable: false))
        #expect(await miss(.json(200, #"{"outcome":"cancelled","sources":[]}"#)) == .notFound("The search was cancelled", retryable: false))
        #expect(await miss(.json(404, #"{"error":"Resource not found"}"#)) == .notFound("No service knows this track", retryable: false))
    }

    @Test func aLeaseTheServerStillHoldsIsReusedForARebuild() async throws {
        let fake = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, sources),
            "POST /api/v1/playback/leases": .json(200, lease),
            "GET /api/v1/playback/leases/6f0b7c1e-0000-4000-8000-000000000001": .json(200, lease),
        ])
        let audio = try await playback(fake).prepare("r1", source: "s2")
        let renewed = try await playback(fake).renew(audio)
        #expect(renewed == audio)
        #expect(fake.requests.filter { $0.line == "POST /api/v1/playback/leases" }.count == 1)
    }

    @Test func anExpiredLeaseIsReplacedOnTheSameSource() async throws {
        let fresh = #"{"id":"6f0b7c1e-0000-4000-8000-000000000002","expires_at":1900000000}"#
        let fake = FakeServer(routes: [
            "GET /api/v1/recordings/r1/playback-sources": .json(200, sources),
            "POST /api/v1/playback/leases": .sequence([.json(200, lease), .json(200, fresh)]),
            "GET /api/v1/playback/leases/6f0b7c1e-0000-4000-8000-000000000001": .json(404, #"{"error":"Resource not found"}"#),
        ])
        let audio = try await playback(fake).prepare("r1", source: "s2")
        let renewed = try await playback(fake).renew(audio)
        #expect(renewed.leaseId == "6f0b7c1e-0000-4000-8000-000000000002")
        #expect(renewed.sourceId == "s2")
        #expect(renewed.recordingId == "r1")
        #expect(renewed.url.absoluteString.hasSuffix("/api/v1/playback/leases/6f0b7c1e-0000-4000-8000-000000000002/audio"))
        #expect(fake.requests.last?.json == ["recording_id": "r1", "source_id": "s2"])
    }

    @Test func anUnreachableServerIsReportedWhenALeaseIsChecked() async throws {
        let audio = AudioRequest(leaseId: "6f0b7c1e-0000-4000-8000-000000000001", recordingId: "r1", sourceId: "s2", sourceLabel: "YouTube", url: address.url(["api", "v1", "playback", "leases", "6f0b7c1e-0000-4000-8000-000000000001", "audio"]), headers: [:])
        let fake = FakeServer(routes: [:], failures: ["http://192.168.1.20:8080": URLError(.cannotConnectToHost)])
        await #expect(throws: HitoAPI.Problem.noAnswer) { try await playback(fake).renew(audio) }
    }

    @Test func playbackCookieIsBoundToTheServerOriginAndLeasePath() throws {
        let address = try ServerAddressInput(parsing: "https://music.example:9443").candidates[0]
        let lease = "6f0b7c1e-0000-4000-8000-000000000001"
        let url = address.url(["api", "v1", "playback", "leases", lease, "audio"])
        let audio = AudioRequest(leaseId: lease, recordingId: "r1", sourceId: "s1", sourceLabel: "Service", url: url, headers: ["Authorization": "Bearer session-secret"])
        let api = HitoAPI(address: address, token: "session-secret")

        let cookie = try #require(audio.sessionCookie(for: url, api: api))
        #expect(cookie.name == "hito_session")
        #expect(cookie.value == "session-secret")
        #expect(cookie.domain == "music.example")
        #expect(cookie.path == "/api/v1/playback/leases/\(lease)/audio")
        #expect(cookie.isSecure)
        #expect(cookie.isSessionOnly)
        #expect(cookie.portList == [9443])

        let wrongHost = ServerAddress(origin: URL(string: "https://other.example:9443")!)
        let wrongPort = ServerAddress(origin: URL(string: "https://music.example:9444")!)
        #expect(audio.sessionCookie(for: wrongHost.url(["api", "v1", "playback", "leases", lease, "audio"]), api: api) == nil)
        #expect(audio.sessionCookie(for: wrongPort.url(["api", "v1", "playback", "leases", lease, "audio"]), api: api) == nil)
    }

    @Test func playbackCookieRejectsAUrlOutsideTheExactLeasePathOrWithoutMatchingAuthorization() throws {
        let address = try ServerAddressInput(parsing: "http://music.example:8080").candidates[0]
        let lease = "6f0b7c1e-0000-4000-8000-000000000001"
        let url = address.url(["api", "v1", "playback", "leases", lease, "audio", "other"])
        let wrongPath = AudioRequest(leaseId: lease, recordingId: "r1", sourceId: "s1", sourceLabel: "Service", url: url, headers: ["Authorization": "Bearer session-secret"])
        let api = HitoAPI(address: address, token: "session-secret")
        #expect(wrongPath.sessionCookie(for: url, api: api) == nil)

        let validURL = address.url(["api", "v1", "playback", "leases", lease, "audio"])
        let wrongAuthorization = AudioRequest(leaseId: lease, recordingId: "r1", sourceId: "s1", sourceLabel: "Service", url: validURL, headers: ["Authorization": "Bearer another-secret"])
        #expect(wrongAuthorization.sessionCookie(for: validURL, api: api) == nil)
    }
}
