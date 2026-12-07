import XCTest

final class BookUITests: XCTestCase {
    private var target: String { ProcessInfo.processInfo.environment["MOUNTPOINT_SMB_TEST"] ?? "" }

    @MainActor
    func testBookShowsChaptersAndSkips() throws {
        try XCTSkipIf(target.isEmpty, "Set MOUNTPOINT_SMB_TEST")
        let app = XCUIApplication()
        app.launchEnvironment["MOUNTPOINT_UITEST_SERVER"] = target
        app.launch()
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        for name in ["Test NAS", "Media", "Books", "Test Book.m4b"] {
            let item = app.staticTexts[name].firstMatch
            XCTAssertTrue(item.waitForExistence(timeout: 15), name)
            item.tap()
            if springboard.buttons["Allow"].firstMatch.waitForExistence(timeout: 1) { springboard.buttons["Allow"].firstMatch.tap() }
        }
        let first = app.staticTexts.containing(NSPredicate(format: "label BEGINSWITH 'Chapter 1 of 3'")).firstMatch
        XCTAssertTrue(first.waitForExistence(timeout: 15))
        XCTAssertTrue(app.buttons["Back 15 Seconds"].firstMatch.exists)
        app.buttons["Forward 30 Seconds"].firstMatch.tap()
        let second = app.staticTexts.containing(NSPredicate(format: "label BEGINSWITH 'Chapter 2 of 3'")).firstMatch
        XCTAssertTrue(second.waitForExistence(timeout: 10))
        app.buttons["Chapters"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Ending"].firstMatch.waitForExistence(timeout: 5))
    }
}
