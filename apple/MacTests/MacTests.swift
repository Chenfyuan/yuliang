import XCTest

/// 把每一页都打开一遍，中英文、深浅色，截图存到 SHOTS 指的文件夹。用的是示例数据，不碰这台电脑上真的工具。
final class MacTests: XCTestCase {
    private let words: [String: [String: String]] = [
        "zh": ["home": "概览", "usage": "用量", "add": "添加账户", "general": "通用", "sync": "同步", "about": "关于", "sample": "先用示例数据看看", "ahead": "接下来 6 小时"],
        "en": ["home": "Overview", "usage": "Usage", "add": "Add account", "general": "General", "sync": "Sync", "about": "About", "sample": "Try it with sample data", "ahead": "Next 6 hours"],
    ]

    override func setUp() { continueAfterFailure = true }

    @MainActor private func open(_ language: String, _ arguments: [String] = ["-sample", "YES"]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", language == "zh" ? "(zh-Hans)" : "(en)", "-AppleLocale", language == "zh" ? "zh_CN" : "en_SG", "-offline", "YES", "-ApplePersistenceIgnoreState", "YES"] + arguments
        app.launchEnvironment["YUANQUE_HOME"] = NSTemporaryDirectory() + "yuanque-\(UUID().uuidString)"
        app.launch()
        return app
    }

    @MainActor private func shoot(_ element: XCUIElement, _ name: String) {
        Thread.sleep(forTimeInterval: 0.8)
        guard let folder = ProcessInfo.processInfo.environment["SHOTS"] else { return }
        try? FileManager.default.createDirectory(atPath: folder, withIntermediateDirectories: true)
        try? element.screenshot().pngRepresentation.write(to: URL(filePath: folder).appending(path: "mac-\(name).png"))
    }

    @MainActor func testPages() {
        for language in ["zh", "en"] {
            for look in ["LIGHT", "DARK"] {
                let tag = "\(language)-\(look.lowercased())"
                for (page, name) in [("", "home"), ("usage", "usage"), ("account", "account"), ("add", "add")] {
                    let app = open(language, ["-sample", "YES", "-look", look, "-page", page])
                    XCTAssert(app.windows.firstMatch.waitForExistence(timeout: 20), "窗口没出来")
                    shoot(app.windows.firstMatch, "\(name)-\(tag)")
                    app.terminate()
                }
            }
            let switched = open(language, ["-sample", "YES", "-switched", "YES"])
            XCTAssert(switched.windows.firstMatch.waitForExistence(timeout: 20))
            shoot(switched.windows.firstMatch, "switched-\(language)")
            switched.terminate()
            let first = open(language, [])
            XCTAssert(first.buttons[words[language]!["sample"]!].waitForExistence(timeout: 20))
            shoot(first.windows.firstMatch, "welcome-\(language)")
            first.terminate()
        }
    }

    @MainActor func testSettingsAndMenuBar() {
        for language in ["zh", "en"] {
            let w = words[language]!, app = open(language)
            XCTAssert(app.windows.firstMatch.waitForExistence(timeout: 20))
            app.typeKey(",", modifierFlags: .command)
            for tab in ["general", "sync", "about"] {
                let button = app.toolbars.buttons[w[tab]!].firstMatch
                XCTAssert(button.waitForExistence(timeout: 10), "设置里没有“\(w[tab]!)”")
                button.click()
                Thread.sleep(forTimeInterval: 0.5)
                let window = app.windows.allElementsBoundByIndex.first { $0.toolbars.buttons[w["sync"]!].exists }
                if let window { shoot(window, "settings-\(tab)-\(language)") }
            }
            app.typeKey("w", modifierFlags: .command)
            let item = app.statusItems.firstMatch
            XCTAssert(item.waitForExistence(timeout: 10), "菜单栏上没有圆缺")
            item.click()
            Thread.sleep(forTimeInterval: 1)
            shoot(XCUIApplication(bundleIdentifier: "io.github.chenfyuan.yuanque").dialogs.firstMatch.exists ? app.dialogs.firstMatch : app.windows.firstMatch, "menu-\(language)")
            try? XCUIScreen.main.screenshot().pngRepresentation.write(to: URL(filePath: ProcessInfo.processInfo.environment["SHOTS"] ?? NSTemporaryDirectory()).appending(path: "mac-screen-\(language).png"))
            app.terminate()
        }
    }

    /// 打开“同步到手机”，二维码自己出来；关掉再开，还是好的。
    @MainActor func testPhoneSync() {
        for (language, title) in [("zh", "用手机上的圆缺扫这个码"), ("en", "Scan this with Yuanque on your phone")] {
            let app = open(language, ["-sample", "YES", "-listen", "YES"])
            XCTAssert(app.windows.firstMatch.waitForExistence(timeout: 20))
            app.typeKey(",", modifierFlags: .command)
            let tab = app.toolbars.buttons[words[language]!["sync"]!].firstMatch
            XCTAssert(tab.waitForExistence(timeout: 10))
            tab.click()
            Thread.sleep(forTimeInterval: 0.5)
            let toggle = app.switches.firstMatch.exists ? app.switches.firstMatch : app.checkBoxes.firstMatch
            XCTAssert(toggle.waitForExistence(timeout: 5), "没找到开关")
            toggle.click()
            XCTAssert(app.staticTexts[title].waitForExistence(timeout: 10), "二维码没出来")
            shoot(app.sheets.firstMatch.exists ? app.sheets.firstMatch : app.windows.firstMatch, "pair-\(language)")
            app.typeKey(.return, modifierFlags: [])
            XCTAssert(app.staticTexts[title].waitForNonExistence(timeout: 5), "二维码收不起来")
            toggle.click()
            toggle.click()
            XCTAssert(app.staticTexts[title].waitForExistence(timeout: 10), "关掉再开，二维码没出来")
            app.terminate()
        }
    }

    /// 关掉窗口后程序还在，从菜单栏能再打开。
    @MainActor func testStaysInMenuBar() {
        let app = open("zh")
        XCTAssert(app.windows.firstMatch.waitForExistence(timeout: 20))
        app.typeKey("w", modifierFlags: .command)
        Thread.sleep(forTimeInterval: 2)
        XCTAssert(app.state != .notRunning && app.statusItems.firstMatch.exists, "关掉窗口后程序没了")
        app.terminate()
    }
}
