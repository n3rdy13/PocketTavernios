import XCTest

/// Drives the real app in the simulator against ci/fake_server.py, saving pictures along the way.
final class SmokeTest: XCTestCase {
    private let app = XCUIApplication()

    private func shot(_ name: String) {
        guard let folder = ProcessInfo.processInfo.environment["SHOTS"] else { return }
        try? XCUIScreen.main.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: "\(folder)/\(name).png"))
    }

    private func text(_ part: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", part)).firstMatch
    }

    private func expect(_ element: XCUIElement, _ what: String, timeout: TimeInterval = 20) {
        if !element.waitForExistence(timeout: timeout) {
            shot("failed")
            XCTFail("Missing: \(what)\n\(app.debugDescription)")
        }
    }

    func testChat() {
        continueAfterFailure = false
        app.launch()

        // The card in ci/fixtures.py was copied into the app's folder beforehand.
        expect(text("Mira"), "character list", timeout: 60)
        shot("1-characters")
        text("Mira").tap()
        expect(text("You're late, James"), "greeting")
        shot("2-chat")

        let input = app.textViews.firstMatch.exists ? app.textViews.firstMatch : app.textFields.firstMatch
        expect(input, "message box")
        input.tap()
        input.typeText("Is the lamp lit?")
        shot("3-keyboard")
        app.buttons["Send"].firstMatch.tap()
        expect(text("Always, for you"), "streamed reply")
        expect(app.buttons["Regenerate"].firstMatch, "reply finished")
        shot("4-reply")

        // Native voice
        app.buttons["Read aloud"].firstMatch.tap()
        expect(app.buttons["Stop reading"].firstMatch, "reading started")
        app.buttons["Stop reading"].firstMatch.tap()

        // Native text selection
        app.buttons["Select text"].firstMatch.tap()
        expect(app.buttons["Done"].firstMatch, "selection sheet")
        sleep(2)
        shot("5-select")
        app.buttons["Done"].firstMatch.tap()

        app.buttons["Regenerate"].firstMatch.tap()
        expect(text("2 / 2"), "second version")

        // Everything must still be there after a restart
        sleep(1)
        app.terminate()
        app.launch()
        expect(text("Mira"), "character list after restart", timeout: 60)
        text("Mira").tap()
        expect(text("Is the lamp lit?"), "saved chat")
        shot("6-restarted")

        app.buttons["Back"].firstMatch.tap()
        expect(text("Settings"), "tabs")
        text("Settings").tap()
        expect(text("AI connection"), "settings")
        text("AI connection").tap()
        expect(app.buttons["Connect"].firstMatch, "connection page")
        app.buttons["Connect"].firstMatch.tap()
        expect(text("Connected."), "model list")
        shot("7-connection")
        app.buttons["Back"].firstMatch.tap()
        expect(text("Backup and restore"), "settings again")
        text("Backup and restore").tap()
        expect(app.buttons["Create a backup"].firstMatch, "backup page")
        app.buttons["Create a backup"].firstMatch.tap()
        sleep(4)
        shot("8-share")
    }
}
