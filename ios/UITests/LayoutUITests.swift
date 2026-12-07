import XCTest

final class LayoutUITests: XCTestCase {
    private var target: String { ProcessInfo.processInfo.environment["MOUNTPOINT_SMB_TEST"] ?? "" }
    private var shots: String { ProcessInfo.processInfo.environment["UI_SHOTS"] ?? "" }

    @MainActor
    private func shoot(_ app: XCUIApplication, _ name: String) {
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = name
        shot.lifetime = .keepAlways
        add(shot)
        guard !shots.isEmpty else { return }
        let device = UIDevice.current.name.replacingOccurrences(of: " ", with: "-")
        try? FileManager.default.createDirectory(atPath: shots, withIntermediateDirectories: true)
        try? app.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: shots).appendingPathComponent("\(device)-\(name).png"))
    }

    @MainActor
    func testFolderInspectorAndNowPlaying() throws {
        try XCTSkipIf(target.isEmpty, "Set MOUNTPOINT_SMB_TEST")
        let app = XCUIApplication()
        app.launchEnvironment["MOUNTPOINT_UITEST_SERVER"] = target
        if UIDevice.current.userInterfaceIdiom == .pad { XCUIDevice.shared.orientation = .landscapeLeft }
        app.launch()
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        shoot(app, "1-home")
        for name in ["Test NAS", "Media", "Music", "Album"] {
            let item = app.staticTexts[name].firstMatch
            XCTAssertTrue(item.waitForExistence(timeout: 15), name)
            item.tap()
            if springboard.buttons["Allow"].firstMatch.waitForExistence(timeout: 1) { springboard.buttons["Allow"].firstMatch.tap() }
        }
        let song = app.staticTexts["01 Song.flac"].firstMatch
        XCTAssertTrue(song.waitForExistence(timeout: 15))
        song.tap()
        let regular = app.staticTexts["Where"].firstMatch.waitForExistence(timeout: 5)
        shoot(app, "2-selected")
        if regular {
            let play = app.buttons["Play"].firstMatch
            XCTAssertTrue(play.exists)
            play.tap()
            XCTAssertTrue(app.buttons["Lyrics and Queue"].firstMatch.waitForExistence(timeout: 10))
        } else {
            XCTAssertTrue(app.buttons["Queue"].firstMatch.waitForExistence(timeout: 10))
        }
        sleep(2)
        shoot(app, "3-playing")
    }
}
