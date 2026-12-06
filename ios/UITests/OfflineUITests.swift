import XCTest

final class OfflineUITests: XCTestCase {
    private var target: String { ProcessInfo.processInfo.environment["MOUNTPOINT_SMB_TEST"] ?? "" }

    @MainActor
    func testKeepFolderOfflineBrowseAndRemove() throws {
        try XCTSkipIf(target.isEmpty, "Set MOUNTPOINT_SMB_TEST")
        let app = XCUIApplication()
        app.launchEnvironment["MOUNTPOINT_UITEST_SERVER"] = target
        app.launch()
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        for name in ["Test NAS", "Media", "Music"] {
            let item = app.staticTexts[name].firstMatch
            XCTAssertTrue(item.waitForExistence(timeout: 15), name)
            item.tap()
            if springboard.buttons["Allow"].firstMatch.waitForExistence(timeout: 1) { springboard.buttons["Allow"].firstMatch.tap() }
        }
        let album = app.buttons.containing(.staticText, identifier: "Album").firstMatch
        XCTAssertTrue(album.waitForExistence(timeout: 10))
        album.press(forDuration: 1.2)
        XCTAssertTrue(app.buttons["Keep Offline"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["Keep Offline"].firstMatch.tap()
        sleep(4)

        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        let offline = app.staticTexts["Offline Files"].firstMatch
        XCTAssertTrue(offline.waitForExistence(timeout: 5))
        offline.tap()
        XCTAssertTrue(app.staticTexts["Album"].firstMatch.waitForExistence(timeout: 10))
        app.staticTexts["Album"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["02 Song.flac"].firstMatch.waitForExistence(timeout: 5))
        app.staticTexts["02 Song.flac"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Song 2"].firstMatch.waitForExistence(timeout: 10))
        if app.buttons["Pause"].firstMatch.waitForExistence(timeout: 3) { app.buttons["Pause"].firstMatch.tap() }
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = "offline-music"
        shot.lifetime = .keepAlways
        add(shot)
        app.swipeDown(velocity: .fast)

        XCTAssertTrue(app.buttons["Select"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["Select"].firstMatch.tap()
        app.staticTexts["01 Song.lrc"].firstMatch.tap()
        app.staticTexts["cover.jpg"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["2 Selected"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["offline-remove"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Remove"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["Remove"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["03 Song.flac"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertFalse(app.staticTexts["01 Song.lrc"].firstMatch.waitForExistence(timeout: 2))
        XCTAssertFalse(app.staticTexts["cover.jpg"].exists)
    }
}
