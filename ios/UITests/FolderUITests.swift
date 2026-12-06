import XCTest

final class FolderUITests: XCTestCase {
    private var target: String { ProcessInfo.processInfo.environment["MOUNTPOINT_SMB_TEST"] ?? "" }

    @MainActor
    func testCreateRenameAndDeleteAFolder() throws {
        try XCTSkipIf(target.isEmpty, "Set MOUNTPOINT_SMB_TEST")
        let app = XCUIApplication()
        app.launchEnvironment["MOUNTPOINT_UITEST_SERVER"] = target
        app.launch()
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        for name in ["Test NAS", "Media"] {
            let item = app.staticTexts[name].firstMatch
            XCTAssertTrue(item.waitForExistence(timeout: 15), name)
            item.tap()
            if springboard.buttons["Allow"].firstMatch.waitForExistence(timeout: 1) { springboard.buttons["Allow"].firstMatch.tap() }
        }
        XCTAssertTrue(app.staticTexts["Music"].firstMatch.waitForExistence(timeout: 10))
        let name = "UI Folder \(Int.random(in: 1000...9999))"
        app.buttons["folder-add"].firstMatch.tap()
        app.buttons["New Folder"].firstMatch.tap()
        let field = app.alerts.textFields.firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        field.typeText(name)
        app.alerts.buttons["Create"].tap()
        let made = app.staticTexts[name].firstMatch
        XCTAssertTrue(made.waitForExistence(timeout: 10))

        app.buttons.containing(.staticText, identifier: name).firstMatch.press(forDuration: 1.2)
        XCTAssertTrue(app.buttons["Rename"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["Rename"].firstMatch.tap()
        let renameField = app.alerts.textFields.firstMatch
        XCTAssertTrue(renameField.waitForExistence(timeout: 5))
        renameField.tap()
        renameField.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: name.count + 4))
        renameField.typeText(name + " Renamed")
        app.alerts.buttons["Rename"].tap()
        let renamed = app.staticTexts[name + " Renamed"].firstMatch
        XCTAssertTrue(renamed.waitForExistence(timeout: 10))

        app.buttons.containing(.staticText, identifier: name + " Renamed").firstMatch.press(forDuration: 1.2)
        XCTAssertTrue(app.buttons["Delete"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["Delete"].firstMatch.tap()
        let confirm = app.sheets.buttons["Delete"].firstMatch.exists ? app.sheets.buttons["Delete"].firstMatch : app.buttons["Delete"].firstMatch
        XCTAssertTrue(confirm.waitForExistence(timeout: 5))
        confirm.tap()
        XCTAssertFalse(app.staticTexts[name + " Renamed"].firstMatch.waitForExistence(timeout: 5))
    }
}
