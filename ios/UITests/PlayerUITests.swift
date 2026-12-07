import XCTest

final class PlayerUITests: XCTestCase {
    private var target: String { ProcessInfo.processInfo.environment["MOUNTPOINT_SMB_TEST"] ?? "" }

    private func shot(_ app: XCUIApplication, _ name: String) {
        let a = XCTAttachment(screenshot: app.screenshot())
        a.name = name
        a.lifetime = .keepAlways
        add(a)
    }

    @MainActor
    private func launch(_ path: [String]) throws -> XCUIApplication {
        try XCTSkipIf(target.isEmpty, "Set MOUNTPOINT_SMB_TEST")
        let app = XCUIApplication()
        app.launchEnvironment["MOUNTPOINT_UITEST_SERVER"] = target
        app.launch()
        for name in ["Test NAS"] + path {
            let item = app.staticTexts[name].firstMatch
            XCTAssertTrue(item.waitForExistence(timeout: 15), name)
            item.tap()
            let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
            if springboard.buttons["Allow"].firstMatch.waitForExistence(timeout: 1) { springboard.buttons["Allow"].firstMatch.tap() }
        }
        return app
    }

    @MainActor
    func testPhotoViewerPages() throws {
        let app = try launch(["Photos", "Banff", "IMG_0001.jpg"])
        XCTAssertTrue(app.staticTexts["1 of 3"].firstMatch.waitForExistence(timeout: 10))
        sleep(2)
        shot(app, "photo")
        app.swipeLeft()
        XCTAssertTrue(app.staticTexts["2 of 3"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Save to Photos"].firstMatch.exists)
        app.buttons["Close"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["IMG_0003.jpg"].firstMatch.waitForExistence(timeout: 5))
    }

    @MainActor
    func testMusicPlaysWithLyricsAndMiniPlayer() throws {
        let app = try launch(["Media", "Music", "Album", "01 Song.flac"])
        XCTAssertTrue(app.staticTexts["Song 1"].firstMatch.waitForExistence(timeout: 15))
        XCTAssertTrue(app.buttons["Test Artist · Test Album"].firstMatch.exists || app.staticTexts["Test Artist · Test Album"].firstMatch.exists)
        app.buttons["Lyrics"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["first line"].firstMatch.waitForExistence(timeout: 5))
        let pause = app.buttons["Pause"].firstMatch
        XCTAssertTrue(pause.waitForExistence(timeout: 5))
        pause.tap()
        XCTAssertTrue(app.buttons["Play"].firstMatch.waitForExistence(timeout: 5))
        shot(app, "lyrics")
        app.buttons["Lyrics"].firstMatch.tap()
        app.buttons["Next"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Song 2"].firstMatch.waitForExistence(timeout: 10))
        if app.buttons["Pause"].firstMatch.waitForExistence(timeout: 5) { app.buttons["Pause"].firstMatch.tap() }
        shot(app, "music")
        app.swipeDown(velocity: .fast)
        XCTAssertFalse(app.buttons["Lyrics"].firstMatch.waitForExistence(timeout: 2))
        XCTAssertTrue(app.staticTexts["Song 2"].firstMatch.waitForExistence(timeout: 5))
        shot(app, "mini")
        app.staticTexts["Song 2"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Stop"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["Stop"].firstMatch.tap()
        XCTAssertFalse(app.staticTexts["Song 2"].firstMatch.waitForExistence(timeout: 3))
    }

    @MainActor
    func testVideoPlaysMKVAndMP4() throws {
        let app = try launch(["Media", "Movies", "Arrival.mkv"])
        XCTAssertTrue(app.buttons["Close"].firstMatch.waitForExistence(timeout: 10))
        sleep(3)
        XCTAssertFalse(app.staticTexts["Can't play this file"].exists)
        shot(app, "mkv")
        app.buttons["Close"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Clip.mp4"].firstMatch.waitForExistence(timeout: 5))
        app.staticTexts["Clip.mp4"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Subtitles"].firstMatch.waitForExistence(timeout: 10))
        sleep(1)
        shot(app, "mp4")
        sleep(2)
        XCTAssertFalse(app.staticTexts["Can't play this file"].exists)
        app.buttons["Close"].firstMatch.tap()
    }
}
