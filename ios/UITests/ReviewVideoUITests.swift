import XCTest

final class ReviewVideoUITests: XCTestCase {
    private var env: [String: String] { ProcessInfo.processInfo.environment }

    @MainActor
    private func allow() {
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        for label in ["Allow", "Allow Access", "Add Photos Only", "Allow Full Access"] where springboard.buttons[label].firstMatch.waitForExistence(timeout: 1) {
            springboard.buttons[label].firstMatch.tap()
        }
    }

    @MainActor
    private func open(_ app: XCUIApplication, _ names: [String], pause: UInt32 = 1) {
        for name in names {
            let item = app.staticTexts[name].firstMatch
            XCTAssertTrue(item.waitForExistence(timeout: 15), name)
            item.tap()
            allow()
            sleep(pause)
        }
    }

    @MainActor
    private func type(_ field: XCUIElement, _ text: String) {
        field.tap()
        for c in text {
            field.typeText(String(c))
            usleep(60_000)
        }
    }

    @MainActor
    private func back(_ app: XCUIApplication, _ times: Int = 1) {
        for _ in 0..<times {
            app.navigationBars.buttons.element(boundBy: 0).tap()
            sleep(1)
        }
    }

    @MainActor
    private func closePlayer(_ app: XCUIApplication) {
        let close = app.buttons["Close"].firstMatch
        if close.waitForExistence(timeout: 2) { close.tap() } else { app.swipeDown(velocity: .fast) }
        sleep(1)
    }

    @MainActor
    private func elapsed(_ app: XCUIApplication) -> Int {
        for text in app.staticTexts.matching(NSPredicate(format: "label MATCHES '[0-9]+:[0-9]{2}'")).allElementsBoundByIndex {
            let parts = text.label.split(separator: ":").compactMap { Int($0) }
            if parts.count == 2 { return parts[0] * 60 + parts[1] }
        }
        return -1
    }

    @MainActor
    private func playInBackground(_ app: XCUIApplication, seconds: UInt32) {
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        let before = elapsed(app)
        XCUIDevice.shared.press(.home)
        sleep(seconds)
        let pause = springboard.buttons["Pause"].firstMatch
        if pause.exists {
            pause.tap()
            sleep(3)
            springboard.buttons["Play"].firstMatch.tap()
            sleep(6)
        }
        app.activate()
        sleep(3)
        XCTAssertGreaterThanOrEqual(elapsed(app), before + Int(seconds))
    }

    @MainActor
    func testAddHomeScreenWidget() throws {
        try XCTSkipIf(env["REVIEW_VIDEO"] == nil, "Set REVIEW_VIDEO")
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        XCUIApplication().launch()
        sleep(3)
        XCUIDevice.shared.press(.home)
        sleep(2)
        springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.65)).press(forDuration: 2)
        sleep(1)
        let edit = springboard.buttons["Edit"].firstMatch
        XCTAssertTrue(edit.waitForExistence(timeout: 5), springboard.debugDescription)
        edit.tap()
        sleep(1)
        springboard.buttons["Add Widget"].firstMatch.tap()
        let search = springboard.searchFields.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 15), springboard.debugDescription)
        search.tap()
        search.typeText("Mountpoint")
        sleep(3)
        let result = springboard.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'Mountpoint' AND elementType IN %@", [XCUIElement.ElementType.cell.rawValue, XCUIElement.ElementType.staticText.rawValue])).firstMatch
        XCTAssertTrue(result.waitForExistence(timeout: 10), springboard.debugDescription)
        result.tap()
        sleep(2)
        springboard.swipeLeft()
        sleep(2)
        let confirm = springboard.buttons.matching(NSPredicate(format: "label CONTAINS 'Add Widget'")).firstMatch
        XCTAssertTrue(confirm.waitForExistence(timeout: 5), springboard.debugDescription)
        confirm.tap()
        sleep(2)
        if springboard.buttons["Done"].firstMatch.exists { springboard.buttons["Done"].firstMatch.tap() }
        sleep(2)
        let shot = XCTAttachment(screenshot: springboard.screenshot())
        shot.lifetime = .keepAlways
        add(shot)
    }

    @MainActor
    func testReviewWalkthrough() throws {
        let target = env["MOUNTPOINT_SMB_TEST"] ?? ""
        try XCTSkipIf(target.isEmpty || env["REVIEW_VIDEO"] == nil, "Set MOUNTPOINT_SMB_TEST and REVIEW_VIDEO")
        let host = String(target.split(separator: ":")[0])
        let port = String(target.split(separator: ":").last ?? "445")
        XCUIDevice.shared.orientation = .portrait
        XCUIDevice.shared.appearance = .dark
        addUIInterruptionMonitor(withDescription: "Permissions") { alert in
            for label in ["Allow", "Allow Access", "Add Photos Only", "Allow Full Access"] where alert.buttons[label].firstMatch.exists {
                alert.buttons[label].firstMatch.tap()
                return true
            }
            return false
        }

        let app = XCUIApplication()
        app.launch()
        sleep(3)

        app.buttons["Add Server"].firstMatch.tap()
        allow()
        XCTAssertTrue(app.buttons["enter-address"].firstMatch.waitForExistence(timeout: 5))
        sleep(2)
        app.buttons["enter-address"].firstMatch.tap()
        let name = app.textFields["Name"].firstMatch
        XCTAssertTrue(name.waitForExistence(timeout: 5))
        type(name, "Home NAS")
        type(app.textFields["Address"].firstMatch, host)
        type(app.textFields["Username"].firstMatch, "tester")
        type(app.secureTextFields.firstMatch, "mountpoint-test")
        app.swipeUp()
        app.buttons["Advanced"].firstMatch.tap()
        let portField = app.textFields["Port"].firstMatch
        XCTAssertTrue(portField.waitForExistence(timeout: 5))
        portField.tap()
        portField.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 5) + port)
        app.swipeDown()
        app.buttons["Test Connection"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Connected via \(host)"].firstMatch.waitForExistence(timeout: 15))
        sleep(2)
        app.buttons["Save"].firstMatch.tap()
        sleep(2)

        open(app, ["Home NAS"], pause: 2)
        open(app, ["Media", "Music", "The Night Office - Small Hours"], pause: 2)
        open(app, ["01 Paper Moons.mp3"])
        XCTAssertTrue(app.buttons["Queue"].firstMatch.waitForExistence(timeout: 10))
        sleep(5)
        playInBackground(app, seconds: 15)
        app.buttons["Lyrics"].firstMatch.tap()
        sleep(5)
        app.buttons["Lyrics"].firstMatch.tap()
        sleep(1)
        app.buttons["Queue"].firstMatch.tap()
        sleep(3)
        app.buttons["Queue"].firstMatch.tap()
        sleep(1)
        app.buttons["Play On"].firstMatch.tap()
        allow()
        sleep(4)
        app.buttons["Close"].firstMatch.tap()
        sleep(1)
        closePlayer(app)
        back(app, 2)

        open(app, ["Books", "The Lantern Keeper"], pause: 2)
        open(app, ["The Lantern Keeper.m4b"])
        sleep(4)
        if app.buttons["Forward 30 Seconds"].firstMatch.exists { app.buttons["Forward 30 Seconds"].firstMatch.tap() }
        sleep(2)
        playInBackground(app, seconds: 10)
        if app.buttons["Chapters"].firstMatch.exists {
            app.buttons["Chapters"].firstMatch.tap()
            sleep(3)
            app.swipeDown(velocity: .fast)
            sleep(1)
        }
        if app.buttons["Pause"].firstMatch.exists { app.buttons["Pause"].firstMatch.tap() }
        closePlayer(app)
        back(app, 2)

        open(app, ["Movies"], pause: 2)
        open(app, ["Coastline.mkv"])
        sleep(9)
        app.tap()
        sleep(1)
        let done = app.buttons["Close"].firstMatch.exists ? app.buttons["Close"].firstMatch : app.buttons["Done"].firstMatch
        if done.exists { done.tap() } else { app.swipeDown(velocity: .fast) }
        sleep(2)
        back(app, 2)

        open(app, ["Photos", "Banff 2026"], pause: 2)
        open(app, ["IMG_4024.jpg"])
        sleep(3)
        app.swipeLeft()
        sleep(2)
        app.swipeLeft()
        sleep(2)
        app.buttons["Close"].firstMatch.tap()
        sleep(1)

        app.buttons["Select"].firstMatch.tap()
        app.staticTexts["IMG_4021.jpg"].firstMatch.tap()
        app.staticTexts["IMG_4022.jpg"].firstMatch.tap()
        sleep(1)
        app.buttons["action-save"].firstMatch.tap()
        sleep(2)
        app.buttons["Save to Photos"].firstMatch.tap()
        allow()
        sleep(2)
        app.tabBars.buttons["Transfers"].tap()
        for _ in 0..<5 { allow(); sleep(1) }
        sleep(2)
        app.tabBars.buttons["Settings"].tap()
        sleep(3)
        app.swipeUp()
        sleep(3)
    }
}
