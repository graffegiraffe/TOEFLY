import Foundation
import HTTPTypes
import OpenAPIRuntime

/// Turns every 4xx/5xx response into `ProblemError` with the RFC 9457 `title`, `traceId` and code
/// (docs/05-api-contracts.md §3); `APIError.from` makes it `APIError.server`, so repositories only handle the success
/// of each operation, and the few that tell problems apart read the code.
public struct ProblemMiddleware: ClientMiddleware {
    public init() {}

    public func intercept(
        _ request: HTTPRequest,
        body: HTTPBody?,
        baseURL: URL,
        operationID _: String,
        next: @Sendable (HTTPRequest, HTTPBody?, URL) async throws -> (HTTPResponse, HTTPBody?),
    ) async throws -> (HTTPResponse, HTTPBody?) {
        let (response, responseBody) = try await next(request, body, baseURL)
        guard response.status.code >= 400 else { return (response, responseBody) }
        var object: [String: Any] = [:]
        if let responseBody, let data = try? await Data(collecting: responseBody, upTo: 64 * 1024) {
            object = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] ?? [:]
        }
        throw Self.problem(status: response.status.code, object: object)
    }

    static func problem(status: Int, object: [String: Any]) -> ProblemError {
        var extensions: [String: String] = [:]
        for (key, value) in object {
            if let text = value as? String {
                extensions[key] = text
            }
        }
        return ProblemError(
            status: status,
            title: object["title"] as? String,
            traceId: object["traceId"] as? String,
            code: code(object),
            extensions: extensions,
        )
    }

    private static func code(_ object: [String: Any]) -> String? {
        if let code = object["code"] as? String, !code.isEmpty {
            return code.lowercased().replacingOccurrences(of: "_", with: "-")
        }
        return (object["type"] as? String)?.split(separator: "/").last.map(String.init)
    }
}
