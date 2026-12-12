import Foundation

public struct HitoAPI: Sendable {
    public enum Problem: Error, Equatable {
        case signedOut
        case locked
        case noAnswer
        case certificate
        case refused(Int)
        case unexpected(Int)
        case credentialsRequired
        case providerBusy

        public static let credentialsMessage = "This music service connection needs its credentials updated."
        public static let providerBusyMessage = "The music service is busy. Press play to try again."
    }

    public let address: ServerAddress
    let token: String
    let session: URLSession

    public init(address: ServerAddress, token: String, session: URLSession = .shared) {
        self.address = address
        self.token = token
        self.session = session
    }

    public var authorization: [String: String] { ["Authorization": "Bearer \(token)"] }

    public func request(_ path: [String], query: [URLQueryItem] = []) -> URLRequest {
        var components = URLComponents(url: address.url(path), resolvingAgainstBaseURL: false)!
        if !query.isEmpty { components.queryItems = query }
        var request = URLRequest(url: components.url!, timeoutInterval: 20)
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        return request
    }

    func get<Value: Decodable>(_ path: [String], query: [URLQueryItem] = [], as type: Value.Type) async throws -> Value {
        var request = request(path, query: query)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        return try await send(request, as: type)
    }

    func post<Body: Encodable, Value: Decodable>(_ path: [String], body: Body, as type: Value.Type) async throws -> Value {
        try await change("POST", path, body: body, as: type)
    }

    func getWithResponse<Value: Decodable>(_ path: [String], query: [URLQueryItem] = [], as type: Value.Type) async throws -> (Value, HTTPURLResponse) {
        var request = request(path, query: query)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        return try await exchange(request, as: type)
    }

    func put<Body: Encodable, Value: Decodable>(_ path: [String], body: Body, as type: Value.Type) async throws -> Value {
        try await change("PUT", path, body: body, as: type)
    }

    func delete<Value: Decodable>(_ path: [String], query: [URLQueryItem] = [], as type: Value.Type) async throws -> Value {
        var request = request(path, query: query)
        request.httpMethod = "DELETE"
        request.setValue("1", forHTTPHeaderField: "x-hito-request")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        return try await send(request, as: type)
    }

    func delete<Body: Encodable, Value: Decodable>(_ path: [String], body: Body, as type: Value.Type) async throws -> Value {
        try await change("DELETE", path, body: body, as: type)
    }

    func deleteNoContent<Body: Encodable>(_ path: [String], body: Body) async throws {
        var request = request(path)
        request.httpMethod = "DELETE"
        request.setValue("1", forHTTPHeaderField: "x-hito-request")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.httpBody = try JSONEncoder().encode(body)
        let (_, response) = try await exchange(request, as: Nothing.self)
        guard response.statusCode == 204 else { throw Problem.unexpected(response.statusCode) }
    }

    func upload<Value: Decodable>(_ path: [String], bytes: Data, as type: Value.Type) async throws -> Value {
        var request = request(path)
        request.httpMethod = "PUT"
        request.setValue("1", forHTTPHeaderField: "x-hito-request")
        request.setValue("application/octet-stream", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.httpBody = bytes
        return try await send(request, as: type)
    }

    struct Refusal: Error {
        let status: Int
        let reason: String?
    }

    struct Reason: Decodable {
        let error: String
    }

    struct Coded: Decodable {
        let code: String?
    }

    func postExplained<Body: Encodable, Value: Decodable>(_ path: [String], body: Body, as type: Value.Type) async throws -> Value {
        var request = request(path)
        request.httpMethod = "POST"
        request.setValue("1", forHTTPHeaderField: "x-hito-request")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.httpBody = try JSONEncoder().encode(body)
        return try await send(request, as: type, explained: true)
    }

    private func change<Body: Encodable, Value: Decodable>(_ method: String, _ path: [String], body: Body, as type: Value.Type) async throws -> Value {
        var request = request(path)
        request.httpMethod = method
        request.setValue("1", forHTTPHeaderField: "x-hito-request")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.httpBody = try JSONEncoder().encode(body)
        return try await send(request, as: type)
    }

    func answer<Body: Encodable>(_ method: String, _ path: [String], body: Body) async throws -> HTTPURLResponse {
        var request = request(path)
        request.httpMethod = method
        request.setValue("1", forHTTPHeaderField: "x-hito-request")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONEncoder().encode(body)
        do {
            return try await ServerConnection.load(request, with: session, staying: address).1
        } catch ServerConnection.Problem.certificate {
            throw Problem.certificate
        } catch is ServerConnection.Problem {
            throw Problem.noAnswer
        }
    }

    func head(_ path: [String], query: [URLQueryItem]) async throws -> HTTPURLResponse {
        var request = request(path, query: query)
        request.httpMethod = "HEAD"
        let response: HTTPURLResponse
        do {
            (_, response) = try await ServerConnection.load(request, with: session, staying: address)
        } catch ServerConnection.Problem.certificate {
            throw Problem.certificate
        } catch is ServerConnection.Problem {
            throw Problem.noAnswer
        }
        switch response.statusCode {
        case 401: throw Problem.signedOut
        case 423: throw Problem.locked
        default: return response
        }
    }

    private func send<Value: Decodable>(_ request: URLRequest, as type: Value.Type, explained: Bool = false) async throws -> Value {
        try await exchange(request, as: type, explained: explained).0
    }

    private func exchange<Value: Decodable>(_ request: URLRequest, as type: Value.Type, explained: Bool = false) async throws -> (Value, HTTPURLResponse) {
        let (data, response): (Data, HTTPURLResponse)
        do {
            (data, response) = try await ServerConnection.load(request, with: session, staying: address)
        } catch ServerConnection.Problem.certificate {
            throw Problem.certificate
        } catch is ServerConnection.Problem {
            throw Problem.noAnswer
        }
        switch response.statusCode {
        case 200..<300:
            if let nothing = Nothing() as? Value { return (nothing, response) }
            guard let value = try? JSONDecoder().decode(type, from: data) else {
                throw Problem.unexpected(response.statusCode)
            }
            return (value, response)
        case 401: throw Problem.signedOut
        case 423: throw Problem.locked
        case 400..<500 where (try? JSONDecoder().decode(Coded.self, from: data))?.code == "plugin_credentials_required":
            throw Problem.credentialsRequired
        case 400..<500 where (try? JSONDecoder().decode(Coded.self, from: data))?.code == "provider_busy":
            throw Problem.providerBusy
        case 400..<500 where explained:
            throw Refusal(status: response.statusCode, reason: try? JSONDecoder().decode(Reason.self, from: data).error)
        case 400..<500: throw Problem.refused(response.statusCode)
        default: throw Problem.unexpected(response.statusCode)
        }
    }
}

struct Nothing: Decodable {}

public struct Page<Item: Decodable & Equatable & Sendable>: Decodable, Equatable, Sendable {
    public let items: [Item]
    public let total: Int
    public let offset: Int
}
