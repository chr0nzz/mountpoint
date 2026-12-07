import XCTest

final class FavoriteUITests: XCTestCase {
    private var target: String { ProcessInfo.processInfo.environment["MOUNTPOINT_SMB_TEST"] ?? "" }

    @MainActor
    func testHeartASongAndFindItOnBrowse() throws {
        try XCTSkipIf(target.isEmpty, "Set MOUNTPOINT_SMB_TEST")
        let app = XCUIApplication()
        app.launchEnvironment["MOUNTPOINT_UITEST_SERVER"] = target
        app.launch()
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        for name in ["Test NAS", "Media", "Music", "Album", "02 Song.flac"] {
            let item = app.staticTexts[name].firstMatch
            XCTAssertTrue(item.waitForExistence(timeout: 15), name)
            item.tap()
            if springboard.buttons["Allow"].firstMatch.waitForExistence(timeout: 1) { springboard.buttons["Allow"].firstMatch.tap() }
        }
        let heart = app.buttons["favorite-song"].firstMatch
        XCTAssertTrue(heart.waitForExistence(timeout: 10))
        heart.tap()
        XCTAssertTrue(app.buttons["Remove from Favorite Songs"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["Stop"].firstMatch.tap()
        let browse = app.tabBars.buttons["Browse"].firstMatch.exists ? app.tabBars.buttons["Browse"].firstMatch : app.buttons["Browse"].firstMatch
        browse.tap()
        browse.tap()
        let row = app.staticTexts["Favorite Songs"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        row.tap()
        XCTAssertTrue(app.staticTexts["Song 2"].firstMatch.waitForExistence(timeout: 10) || app.staticTexts["02 Song"].firstMatch.exists || app.staticTexts["Song"].firstMatch.exists)
    }
}
