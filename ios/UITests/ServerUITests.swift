import XCTest

final class ServerUITests: XCTestCase {
    private var target: String { ProcessInfo.processInfo.environment["MOUNTPOINT_SMB_TEST"] ?? "" }

    @MainActor
    func testAddEditAndRemoveAServer() throws {
        try XCTSkipIf(target.isEmpty, "Set MOUNTPOINT_SMB_TEST")
        let host = String(target.split(separator: ":")[0])
        let port = String(target.split(separator: ":").last ?? "445")
        let app = XCUIApplication()
        app.launchEnvironment["MOUNTPOINT_UITEST_SERVER"] = target
        app.launch()
        XCTAssertTrue(app.staticTexts["Test NAS"].firstMatch.waitForExistence(timeout: 15))
        app.buttons["Add Server"].firstMatch.tap()
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        if springboard.buttons["Allow"].firstMatch.waitForExistence(timeout: 2) { springboard.buttons["Allow"].firstMatch.tap() }
        XCTAssertTrue(app.buttons["enter-address"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["enter-address"].firstMatch.tap()

        let name = app.textFields["Name"].firstMatch
        XCTAssertTrue(name.waitForExistence(timeout: 5))
        name.tap()
        name.typeText("UI Server")
        app.textFields["Address"].firstMatch.tap()
        app.textFields["Address"].firstMatch.typeText(host)
        app.textFields["Username"].firstMatch.tap()
        app.textFields["Username"].firstMatch.typeText("tester")
        app.secureTextFields.firstMatch.tap()
        app.secureTextFields.firstMatch.typeText("mountpoint-test")
        app.swipeUp()
        app.buttons["Advanced"].firstMatch.tap()
        let portField = app.textFields["Port"].firstMatch
        XCTAssertTrue(portField.waitForExistence(timeout: 5))
        portField.tap()
        portField.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 5) + port)
        app.swipeDown()
        app.buttons["Test Connection"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Connected via \(host)"].firstMatch.waitForExistence(timeout: 15))

        app.buttons["default-share"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Media"].firstMatch.waitForExistence(timeout: 15))
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = "share-picker"
        shot.lifetime = .keepAlways
        add(shot)
        app.buttons["Media"].firstMatch.tap()
        XCTAssertTrue(app.buttons["default-share"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["default-share"].firstMatch.label.contains("Media"), app.buttons["default-share"].firstMatch.label)
        let form = XCTAttachment(screenshot: app.screenshot())
        form.name = "server-form"
        form.lifetime = .keepAlways
        add(form)
        app.buttons["Save"].firstMatch.tap()

        let added = app.staticTexts["UI Server"].firstMatch
        XCTAssertTrue(added.waitForExistence(timeout: 10))
        app.buttons.containing(.staticText, identifier: "UI Server").firstMatch.press(forDuration: 1.2)
        XCTAssertTrue(app.buttons["Edit"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["Edit"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Edit Server"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertEqual(app.textFields["Name"].firstMatch.value as? String, "UI Server")
        XCTAssertTrue(app.buttons["default-share"].firstMatch.label.contains("Media"), app.buttons["default-share"].firstMatch.label)
        app.swipeUp()
        app.buttons["Remove Server"].firstMatch.tap()
        let confirm = app.sheets.buttons["Remove Server"].firstMatch.exists ? app.sheets.buttons["Remove Server"].firstMatch : app.buttons.matching(identifier: "Remove Server").element(boundBy: 1)
        XCTAssertTrue(confirm.waitForExistence(timeout: 5))
        confirm.tap()
        XCTAssertFalse(app.staticTexts["UI Server"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Test NAS"].firstMatch.exists)
    }
}
