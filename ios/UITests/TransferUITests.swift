import XCTest

final class TransferUITests: XCTestCase {
    private var target: String { ProcessInfo.processInfo.environment["MOUNTPOINT_SMB_TEST"] ?? "" }

    private func shot(_ app: XCUIApplication, _ name: String) {
        let a = XCTAttachment(screenshot: app.screenshot())
        a.name = name
        a.lifetime = .keepAlways
        add(a)
    }

    @MainActor
    func testSelectSaveAndKeepOffline() throws {
        try XCTSkipIf(target.isEmpty, "Set MOUNTPOINT_SMB_TEST")
        let app = XCUIApplication()
        app.launchEnvironment["MOUNTPOINT_UITEST_SERVER"] = target
        app.launch()
        addUIInterruptionMonitor(withDescription: "Photos") { alert in
            for label in ["Allow", "Allow Access", "Add Photos Only", "Allow Full Access"] where alert.buttons[label].firstMatch.exists {
                alert.buttons[label].firstMatch.tap()
                return true
            }
            return false
        }

        XCTAssertTrue(app.staticTexts["Test NAS"].firstMatch.waitForExistence(timeout: 10))
        app.staticTexts["Test NAS"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Photos"].firstMatch.waitForExistence(timeout: 15))
        app.staticTexts["Photos"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Banff"].firstMatch.waitForExistence(timeout: 10))
        app.staticTexts["Banff"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["IMG_0001.jpg"].firstMatch.waitForExistence(timeout: 10))
        shot(app, "folder")

        let springboard0 = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        if springboard0.buttons["Allow"].firstMatch.waitForExistence(timeout: 2) { springboard0.buttons["Allow"].firstMatch.tap() }
        app.buttons["Select"].tap()
        app.staticTexts["IMG_0001.jpg"].firstMatch.tap()
        app.staticTexts["IMG_0002.jpg"].firstMatch.tap()
        let count = app.staticTexts["2 Selected"].firstMatch
        XCTAssertTrue(count.waitForExistence(timeout: 5))
        shot(app, "selected")
        app.buttons["action-save"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Save to Photos"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["Save to Photos"].firstMatch.tap()
        sleep(2)
        XCTAssertFalse(count.exists)

        app.buttons.containing(.staticText, identifier: "IMG_0003.jpg").firstMatch.press(forDuration: 1.2)
        XCTAssertTrue(app.buttons["Keep Offline"].firstMatch.waitForExistence(timeout: 5))
        shot(app, "context")
        app.buttons["Keep Offline"].firstMatch.tap()

        app.tabBars.buttons["Transfers"].tap()
        let done = app.staticTexts["Saved to Photos · 9.7 kB"]
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        for _ in 0..<20 where !done.exists {
            for label in ["Allow", "Add Photos Only", "Allow Full Access"] where springboard.buttons[label].firstMatch.exists { springboard.buttons[label].firstMatch.tap() }
            sleep(1)
        }
        shot(app, "transfers")
        XCTAssertTrue(app.staticTexts["2 photos"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["IMG_0003.jpg"].waitForExistence(timeout: 10))

        app.tabBars.buttons["Browse"].tap()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.staticTexts["Offline Files"].firstMatch.waitForExistence(timeout: 5))
        app.staticTexts["Offline Files"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["IMG_0003.jpg"].waitForExistence(timeout: 5))
        shot(app, "offline")
    }
}
