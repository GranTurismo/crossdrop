import XCTest
@testable import CrossDropCore

/// The short address: `http://<ip>:<port>/` asks for the 6-digit code and opens the share.
/// Twin of Kotlin `ShareCodeTest`.
final class ShareCodeTests: XCTestCase {
    private let token = "0123456789abcdef0123456789abcdef"
    private let code = "482913"
    private var dir: URL!
    private var files: [OutgoingFile] = []
    private let clockLock = NSLock()
    private var clockMs: Int64 = 1_000_000
    private var server: HttpShareServer?

    override func setUpWithError() throws {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent("sharecode-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let payload = Data("hello computer".utf8)
        let url = dir.appendingPathComponent("hello.txt")
        try payload.write(to: url)
        files = [OutgoingFile(meta: FileMeta(name: "hello.txt", size: Int64(payload.count), mime: "text/plain"), url: url)]
    }

    override func tearDown() {
        server?.close()
        try? FileManager.default.removeItem(at: dir)
    }

    private func advance(_ ms: Int64) { clockLock.lock(); clockMs += ms; clockLock.unlock() }

    @discardableResult
    private func start() throws -> HttpShareServer {
        let s = HttpShareServer(files: files, deviceName: "TestPhone", token: token, code: code,
                                clock: { [unowned self] in self.clockLock.lock(); defer { self.clockLock.unlock() }; return self.clockMs })
        server = s
        try s.start()
        return s
    }

    private func startWithoutCode() throws -> HttpShareServer {
        let s = HttpShareServer(files: files, deviceName: "TestPhone", token: token, code: nil, clock: { 0 })
        server = s
        try s.start()
        return s
    }

    private struct Reply { let status: Int; let headers: [String: String]; let body: String }

    /// A raw request, so the Host header is ours and redirects aren't followed.
    private func request(_ path: String, host: String?? = .none, method: String = "GET") throws -> Reply {
        let port = server!.port
        let hostLine: String?
        switch host { case .none: hostLine = "127.0.0.1:\(port)"; case .some(let h): hostLine = h }
        var req = "\(method) \(path) HTTP/1.1\r\n"
        if let hostLine { req += "Host: \(hostLine)\r\n" }
        req += "Connection: close\r\n\r\n"
        let s = try TCPSocket.connect(host: "127.0.0.1", port: port, timeout: 5)
        defer { s.close() }
        s.setTimeout(10)
        try s.writeAll(Array(req.utf8))
        var all: [UInt8] = []
        while true { let part = try s.recvSome(64 * 1024); if part.isEmpty { break }; all += part }
        let raw = String(decoding: all, as: UTF8.self)
        let split = raw.components(separatedBy: "\r\n\r\n")
        let top = split[0], body = split.dropFirst().joined(separator: "\r\n\r\n")
        let lines = top.components(separatedBy: "\r\n")
        var headers: [String: String] = [:]
        for l in lines.dropFirst() {
            guard let c = l.firstIndex(of: ":") else { continue }
            headers[l[..<c].trimmingCharacters(in: .whitespaces).lowercased()] = l[l.index(after: c)...].trimmingCharacters(in: .whitespaces)
        }
        let status = Int(lines[0].split(separator: " ")[1]) ?? -1
        return Reply(status: status, headers: headers, body: body)
    }

    func testTheShortAddressAsksForTheCodeAndTheRightCodeOpensTheShare() throws {
        try start()
        let page = try request("/")
        XCTAssertEqual(page.status, 200)
        XCTAssertTrue(page.body.contains("Enter the code"))
        XCTAssertTrue(page.body.contains("class=\"msg\""))                  // no message yet
        XCTAssertTrue(page.headers["content-security-policy"]?.contains("default-src 'none'") == true)
        XCTAssertEqual(page.headers["referrer-policy"], "no-referrer")

        let ok = try request("/?code=\(code)")
        XCTAssertEqual(ok.status, 303)
        XCTAssertEqual(ok.headers["location"], "/\(token)/")
        XCTAssertEqual(try request("/\(token)/").status, 200)
        XCTAssertEqual(try request("/?code=482+913").status, 303)            // typed with a space
        XCTAssertEqual(try request("/?code=482%20913").status, 303)
        // Persian and Arabic keyboards type their own digits
        XCTAssertEqual(try request("/?code=" + "۴۸۲ ۹۱۳".addingPercentEncoding(withAllowedCharacters: .alphanumerics)!).status, 303)
        XCTAssertEqual(try request("/?code=" + "٤٨٢٩١٣".addingPercentEncoding(withAllowedCharacters: .alphanumerics)!).status, 303)
    }

    func testAWrongCodeIsRefusedAndFiveLockThatComputerOutForAMinute() throws {
        try start()
        let wrong = try request("/?code=111111")
        XCTAssertEqual(wrong.status, 403)
        XCTAssertTrue(wrong.body.contains("That code didn't work."))
        for _ in 0..<4 { _ = try request("/?code=111111") }
        let locked = try request("/?code=\(code)")                            // even the right code waits
        XCTAssertEqual(locked.status, 429)
        XCTAssertTrue(locked.body.contains("Wait a minute"))
        advance(61_000)
        XCTAssertEqual(try request("/?code=\(code)").status, 303)
    }

    func testAfterTwentyWrongCodesTheShortAddressStopsOpeningTheShare() throws {
        let srv = try start()
        for _ in 0..<4 {
            for _ in 0..<5 { _ = try request("/?code=000000") }
            advance(61_000)
        }
        XCTAssertTrue(srv.stats().codeClosed)
        let closed = try request("/?code=\(code)")
        XCTAssertEqual(closed.status, 403)
        XCTAssertTrue(closed.body.contains("this code no longer works"))
        XCTAssertEqual(try request("/\(token)/").status, 200)                  // the full link still works
    }

    func testACodeOfTheWrongLengthIsAnsweredWithoutCountingAsAGuess() throws {
        let srv = try start()
        for _ in 0..<10 { XCTAssertEqual(try request("/?code=12345").status, 400) }
        XCTAssertEqual(try request("/?code=\(code)").status, 303)
        XCTAssertFalse(srv.stats().codeClosed)
        XCTAssertEqual(try request("/?code=").status, 200)                      // empty: just the page
    }

    func testAPageThatRebindsItsOwnNameToThePhoneGetsNothing() throws {
        try start()
        let port = server!.port
        XCTAssertEqual(try request("/", host: .some("evil.example.com")).status, 404)
        XCTAssertEqual(try request("/?code=\(code)", host: .some("evil.example.com:\(port)")).status, 404)
        XCTAssertEqual(try request("/", host: .some("192.168.1.23:8090")).status, 200)
        XCTAssertEqual(try request("/", host: .some("phone.local")).status, 200)
        XCTAssertEqual(try request("/", host: .some(nil)).status, 200)
    }

    func testAShareWithoutACodeHasNoShortAddress() throws {
        _ = try startWithoutCode()
        XCTAssertEqual(try request("/").status, 404)
        XCTAssertEqual(try request("/?code=\(code)").status, 404)
        XCTAssertEqual(try request("/\(token)/").status, 200)
    }

    func testCodesAndTokens() {
        for _ in 0..<200 {
            let c = HttpShareServer.newCode()
            XCTAssertEqual(c.count, 6)
            XCTAssertTrue(c.allSatisfy { $0.isASCII && $0.isNumber })
        }
        XCTAssertEqual(HttpShareServer.newToken().count, 32)
        XCTAssertNotEqual(HttpShareServer.newToken(), HttpShareServer.newToken())
        XCTAssertEqual(HttpShareServer.formatCode("482913"), "482 913")
    }

    /// The Swift copy of the code page must stay byte-identical to the Kotlin resource.
    func testTheCodePageMatchesTheKotlinResource() throws {
        let resource = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()   // CrossDropCore
            .deletingLastPathComponent().deletingLastPathComponent()                               // repo root
            .appendingPathComponent("core/src/main/resources/share-code.html")
        let bytes = try Data(contentsOf: resource)
        XCTAssertEqual(Data(ShareCodeHtml.page.utf8), bytes)
    }
}
