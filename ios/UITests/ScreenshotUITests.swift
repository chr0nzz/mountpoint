import XCTest

final class ScreenshotUITests: XCTestCase {
    private var env: [String: String] { ProcessInfo.processInfo.environment }
    private var pad: Bool { UIDevice.current.userInterfaceIdiom == .pad }

    @MainActor
    private func shoot(_ app: XCUIApplication, _ path: String) {
        sleep(1)
        let url = URL(fileURLWithPath: env["UI_SHOTS"] ?? NSTemporaryDirectory()).appendingPathComponent((pad ? "ipad/" : "iphone/") + path + ".png")
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? app.screenshot().pngRepresentation.write(to: url)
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
    private func launch(_ accent: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MOUNTPOINT_UITEST_SERVER"] = env["MOUNTPOINT_SMB_TEST"]
        app.launchEnvironment["MOUNTPOINT_UITEST_NAME"] = "Home NAS"
        app.launchEnvironment["MOUNTPOINT_UITEST_ACCENT"] = accent
        app.launch()
        XCTAssertTrue(app.staticTexts["Home NAS"].firstMatch.waitForExistence(timeout: 15))
        return app
    }

    @MainActor
    func testDocsScreenshots() throws {
        try XCTSkipIf((env["MOUNTPOINT_SMB_TEST"] ?? "").isEmpty || (env["UI_SHOTS"] ?? "").isEmpty, "Set MOUNTPOINT_SMB_TEST and UI_SHOTS")
        XCUIDevice.shared.orientation = .portrait
        let accents = (env["SHOT_ACCENTS"] ?? "mint").split(separator: ",").map(String.init)
        for theme in ["dark", "light"] {
            XCUIDevice.shared.appearance = theme == "dark" ? .dark : .light
            for accent in accents {
                let dir = "\(theme)/\(accent)/"
                let app = launch(accent)
                sleep(3)
                shoot(app, dir + "browse")
                open(app, ["Home NAS", "Photos", "Banff 2026"])
                app.buttons["Options"].firstMatch.tap()
                app.buttons["Grid"].firstMatch.tap()
                sleep(12)
                shoot(app, dir + "photos")
                app.buttons["Options"].firstMatch.tap()
                app.buttons["List"].firstMatch.tap()
                open(app, ["IMG_4024.jpg"])
                sleep(5)
                shoot(app, dir + "photo")
                if !pad { app.buttons["Close"].firstMatch.tap() }
                app.navigationBars.buttons.element(boundBy: 0).tap()
                app.navigationBars.buttons.element(boundBy: 0).tap()
                open(app, ["Media", "Music"])
                sleep(1)
                shoot(app, dir + "music")
                if theme == "light" && !pad { app.terminate(); continue }
                open(app, ["The Night Office - Small Hours", "01 Paper Moons.mp3"])
                if pad {
                    app.buttons["Play"].firstMatch.tap()
                    sleep(5)
                    shoot(app, dir + "nowplaying")
                    if theme == "light" { app.terminate(); continue }
                    app.buttons["Full Player"].firstMatch.tap()
                }
                XCTAssertTrue(app.buttons["Queue"].firstMatch.waitForExistence(timeout: 10))
                sleep(4)
                if app.buttons["Add to Favorite Songs"].firstMatch.exists { app.buttons["favorite-song"].firstMatch.tap() }
                app.buttons["Pause"].firstMatch.tap()
                shoot(app, dir + "player")
                app.buttons["Lyrics"].firstMatch.tap()
                sleep(1)
                app.staticTexts["We walked home under paper moons"].firstMatch.tap()
                sleep(2)
                shoot(app, dir + "lyrics")
                app.terminate()
            }
        }
    }
}
