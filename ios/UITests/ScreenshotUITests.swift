import XCTest

final class ScreenshotUITests: XCTestCase {
    private var env: [String: String] { ProcessInfo.processInfo.environment }

    @MainActor
    private func shoot(_ app: XCUIApplication, _ name: String) {
        sleep(1)
        let device = UIDevice.current.userInterfaceIdiom == .pad ? "ipad" : "iphone"
        try? FileManager.default.createDirectory(atPath: env["UI_SHOTS"] ?? NSTemporaryDirectory(), withIntermediateDirectories: true)
        try? app.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: env["UI_SHOTS"] ?? NSTemporaryDirectory()).appendingPathComponent("\(device)-\(name).png"))
    }

    @MainActor
    private func open(_ app: XCUIApplication, _ names: [String]) {
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        for name in names {
            let item = app.staticTexts[name].firstMatch
            XCTAssertTrue(item.waitForExistence(timeout: 15), name)
            item.tap()
            if springboard.buttons["Allow"].firstMatch.waitForExistence(timeout: 1) { springboard.buttons["Allow"].firstMatch.tap() }
        }
    }

    @MainActor
    func testDocsScreenshots() throws {
        try XCTSkipIf((env["MOUNTPOINT_SMB_TEST"] ?? "").isEmpty || (env["UI_SHOTS"] ?? "").isEmpty, "Set MOUNTPOINT_SMB_TEST and UI_SHOTS")
        XCUIDevice.shared.orientation = .portrait
        let app = XCUIApplication()
        app.launchEnvironment["MOUNTPOINT_UITEST_SERVER"] = env["MOUNTPOINT_SMB_TEST"]
        app.launchEnvironment["MOUNTPOINT_UITEST_NAME"] = "Home NAS"
        app.launch()
        XCTAssertTrue(app.staticTexts["Home NAS"].firstMatch.waitForExistence(timeout: 15))
        sleep(3)
        shoot(app, "browse")

        open(app, ["Home NAS", "Photos", "Banff 2026"])
        app.buttons["Options"].firstMatch.tap()
        app.buttons["Grid"].firstMatch.tap()
        sleep(15)
        shoot(app, "photos")
        app.buttons["Options"].firstMatch.tap()
        app.buttons["List"].firstMatch.tap()
        open(app, ["IMG_4024.jpg"])
        sleep(6)
        shoot(app, "photo")
        if UIDevice.current.userInterfaceIdiom != .pad {
            app.buttons["Close"].firstMatch.tap()
        }

        app.navigationBars.buttons.element(boundBy: 0).tap()
        app.navigationBars.buttons.element(boundBy: 0).tap()
        open(app, ["Media", "Music"])
        sleep(1)
        shoot(app, "music")
        open(app, ["The Night Office - Small Hours", "01 Paper Moons.mp3"])
        if UIDevice.current.userInterfaceIdiom == .pad {
            app.buttons["Play"].firstMatch.tap()
            sleep(5)
            shoot(app, "nowplaying")
            app.buttons["Full Player"].firstMatch.tap()
        }
        XCTAssertTrue(app.buttons["Queue"].firstMatch.waitForExistence(timeout: 10))
        sleep(4)
        app.buttons["favorite-song"].firstMatch.tap()
        app.buttons["Pause"].firstMatch.tap()
        shoot(app, "player")
        app.buttons["Lyrics"].firstMatch.tap()
        sleep(1)
        app.staticTexts["We walked home under paper moons"].firstMatch.tap()
        sleep(2)
        shoot(app, "lyrics")
    }
}
