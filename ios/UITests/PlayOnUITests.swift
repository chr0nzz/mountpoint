import XCTest

final class PlayOnUITests: XCTestCase {
    private var target: String { ProcessInfo.processInfo.environment["MOUNTPOINT_SMB_TEST"] ?? "" }
    private let renderer = "http://127.0.0.1:49152"

    private func log() -> [[String: Any]] {
        guard let data = try? Data(contentsOf: URL(string: renderer + "/log")!),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return [] }
        return json["log"] as? [[String: Any]] ?? []
    }

    @MainActor
    func testSendsMusicToASpeaker() throws {
        try XCTSkipIf(target.isEmpty, "Set MOUNTPOINT_SMB_TEST")
        try XCTSkipIf((try? Data(contentsOf: URL(string: renderer + "/desc.xml")!)) == nil, "Start the fake renderer")
        let app = XCUIApplication()
        app.launchEnvironment["MOUNTPOINT_UITEST_SERVER"] = target
        app.launchEnvironment["MOUNTPOINT_UITEST_RENDERER"] = renderer + "/desc.xml"
        app.launch()
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        for name in ["Test NAS", "Media", "Music", "Album", "01 Song.flac"] {
            let item = app.staticTexts[name].firstMatch
            XCTAssertTrue(item.waitForExistence(timeout: 15), name)
            item.tap()
            if springboard.buttons["Allow"].firstMatch.waitForExistence(timeout: 1) { springboard.buttons["Allow"].firstMatch.tap() }
        }
        XCTAssertTrue(app.staticTexts["Song 1"].firstMatch.waitForExistence(timeout: 15))
        app.buttons["Play On"].firstMatch.tap()
        if springboard.buttons["Allow"].firstMatch.waitForExistence(timeout: 3) { springboard.buttons["Allow"].firstMatch.tap() }
        let speaker = app.buttons["output:Test Speaker"].firstMatch
        XCTAssertTrue(speaker.waitForExistence(timeout: 20))
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = "playon-sheet"
        shot.lifetime = .keepAlways
        add(shot)
        speaker.tap()
        sleep(3)
        app.buttons["Close"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Playing on Test Speaker"].firstMatch.waitForExistence(timeout: 5))
        let after = XCTAttachment(screenshot: app.screenshot())
        after.name = "playon-remote"
        after.lifetime = .keepAlways
        add(after)
        let events = log()
        let load = events.first { ($0["event"] as? String) == "SetAVTransportURI" }
        XCTAssertNotNil(load)
        XCTAssertFalse(((load?["uri"] as? String) ?? "").contains("127.0.0.1"))
        XCTAssertTrue(events.contains { ($0["event"] as? String) == "Play" })
        XCTAssertTrue(events.contains { ($0["event"] as? String) == "fetched" && (($0["bytes"] as? Int) ?? 0) > 1000 })
        app.buttons["Play On"].firstMatch.tap()
        XCTAssertTrue(app.buttons["output:This iPhone"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["output:This iPhone"].firstMatch.tap()
        XCTAssertTrue(log().contains { ($0["event"] as? String) == "Stop" })
    }
}
