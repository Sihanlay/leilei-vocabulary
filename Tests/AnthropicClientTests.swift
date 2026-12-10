import Foundation

private final class MessagesFixture: URLProtocol {
    static var requestCount = 0
    static var status = 200
    static var body = ""

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        Self.requestCount += 1
        precondition(request.url?.absoluteString == "https://axonhub-vpn.wosai-inc.com/anthropic/v1/messages")
        precondition(request.httpMethod == "POST")
        precondition(request.value(forHTTPHeaderField: "Authorization") == "Bearer fixture-key")
        let body = request.httpBody ?? request.httpBodyStream.map { stream in
            stream.open()
            defer { stream.close() }
            var data = Data()
            var buffer = [UInt8](repeating: 0, count: 1024)
            var size = stream.read(&buffer, maxLength: buffer.count)
            while size > 0 {
                data.append(contentsOf: buffer.prefix(size))
                size = stream.read(&buffer, maxLength: buffer.count)
            }
            return data
        }
        let payload = try! JSONSerialization.jsonObject(with: body!) as! [String: Any]
        precondition(request.value(forHTTPHeaderField: "anthropic-version") == "2023-06-01")
        precondition(payload["model"] as? String == "deepseek-v4-pro")
        precondition(payload["messages"] as? [[String: String]] == [["role": "user", "content": "look up"]])
        let response = HTTPURLResponse(url: request.url!, statusCode: Self.status, httpVersion: nil, headerFields: nil)!
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(Self.body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}

@main
struct AnthropicClientTests {
    static func main() async throws {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [MessagesFixture.self]
        let session = URLSession(configuration: configuration)
        defer { session.invalidateAndCancel() }
        let client = AnthropicClient(session: session)
        let word = "look up"
        let json = #"{"pronunciation":"/lʊk ʌp/","meanings":["查找"],"usage":"用于查词。","examples":[{"sentence":"Look it up.","translation":"查一下。"}]}"#
        let output: [String: Any] = [
            "stop_reason": "end_turn",
            "content": [
                ["type": "thinking"],
                ["type": "text", "text": "```json\n" + json + "\n```"]
            ]
        ]
        MessagesFixture.body = String(decoding: try JSONSerialization.data(withJSONObject: output), as: UTF8.self)
        let explanation = try await client.explain(word, token: "fixture-key")
        precondition(explanation.meanings == ["查找"])
        precondition(explanation.examples.first?.translation == "查一下。")
        precondition(MessagesFixture.requestCount == 1)

        MessagesFixture.body = #"{"stop_reason":"refusal","content":[]}"#
        await expectFailure(client, word: word, message: "无法提供")

        MessagesFixture.body = #"{"stop_reason":"max_tokens","content":[]}"#
        await expectFailure(client, word: word, message: "不完整")

        MessagesFixture.status = 401
        MessagesFixture.body = #"{"error":{"code":"invalid_api_key"}}"#
        await expectFailure(client, word: word, message: "令牌")

        precondition(MessagesFixture.requestCount == 4)
        print("PASS: one request per attempt, structured parsing, refusals, incomplete responses, invalid key")
    }

    private static func expectFailure(_ client: AnthropicClient, word: String, message: String) async {
        do {
            _ = try await client.explain(word, token: "fixture-key")
            preconditionFailure("Expected a gateway request failure")
        } catch {
            precondition(error.localizedDescription.contains(message))
        }
    }
}
