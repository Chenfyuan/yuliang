import XCTest

/// 在模拟器里把每一页都打开一遍：中英文、深浅色、特大字号，截图存到 SHOTS 指的文件夹。
/// 真的连后端要给 SERVER：几组“地址 配对码”，用逗号隔开。
final class PhoneTests: XCTestCase {
    private let words: [String: [String: String]] = [
        "zh": ["home": "概览", "usage": "用量", "settings": "设置", "add": "添加账户", "widgets": "小组件", "watch": "盯到重置", "stop": "不盯了", "week": "每周额度", "sample": "先用示例数据看看", "sync": "从电脑同步"],
        "en": ["home": "Overview", "usage": "Usage", "settings": "Settings", "add": "Add account", "widgets": "Widgets", "watch": "Watch until reset", "stop": "Stop watching", "week": "Weekly limit", "sample": "Try it with sample data", "sync": "From your computer"],
    ]

    override func setUp() { continueAfterFailure = true }

    @MainActor private func open(_ language: String, _ arguments: [String] = ["-sample", "YES"]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", language == "zh" ? "(zh-Hans)" : "(en)", "-AppleLocale", language == "zh" ? "zh_CN" : "en_SG"] + arguments
        app.launch()
        return app
    }

    @MainActor private func shoot(_ name: String) {
        // 等动画停下来
        Thread.sleep(forTimeInterval: 0.8)
        guard let folder = ProcessInfo.processInfo.environment["SHOTS"] else { return }
        try? FileManager.default.createDirectory(atPath: folder, withIntermediateDirectories: true)
        try? XCUIScreen.main.screenshot().pngRepresentation.write(to: URL(filePath: folder).appending(path: "iphone-\(name).png"))
    }

    @MainActor func testPages() {
        for language in ["zh", "en"] {
            let w = words[language]!
            for look in ["LIGHT", "DARK"] {
                let tag = "\(language)-\(look.lowercased())"
                let app = open(language, ["-sample", "YES", "-look", look])
                XCTAssert(app.tabBars.buttons[w["home"]!].waitForExistence(timeout: 20))
                shoot("home-\(tag)")
                app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Claude Code'")).firstMatch.tap()
                XCTAssert(app.buttons[w["watch"]!].waitForExistence(timeout: 5), "详情页上没有“盯到重置”")
                shoot("account-\(tag)")
                app.swipeUp()
                shoot("account-end-\(tag)")
                app.tabBars.buttons[w["usage"]!].tap()
                XCTAssert(app.navigationBars[w["usage"]!].waitForExistence(timeout: 5))
                shoot("usage-\(tag)")
                app.tabBars.buttons[w["settings"]!].tap()
                XCTAssert(app.navigationBars[w["settings"]!].waitForExistence(timeout: 5))
                shoot("settings-\(tag)")
                app.terminate()
            }
            let add = open(language, ["-sample", "YES", "-page", "add"])
            XCTAssert(add.navigationBars[w["add"]!].waitForExistence(timeout: 10))
            shoot("add-\(language)")
            let widgets = open(language, ["-sample", "YES", "-page", "widgets"])
            XCTAssert(widgets.navigationBars[w["widgets"]!].waitForExistence(timeout: 10))
            widgets.swipeUp()
            shoot("widgets-\(language)")
            _ = open(language, ["-sample", "YES", "-switched", "YES"])
            shoot("switched-\(language)")
            _ = open(language, ["-sample", "YES", "-offline", "YES"])
            shoot("offline-\(language)")
            let first = open(language, [])
            XCTAssert(first.buttons[w["sample"]!].waitForExistence(timeout: 10))
            shoot("welcome-\(language)")
            // 特大字号下也要看得全、点得到
            let big = open(language, ["-sample", "YES", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityL"])
            XCTAssert(big.tabBars.buttons[w["home"]!].waitForExistence(timeout: 10))
            shoot("home-big-\(language)")
        }
    }

    @MainActor func testSampleAndBack() {
        let app = open("zh", [])
        XCTAssert(app.buttons["先用示例数据看看"].waitForExistence(timeout: 20))
        app.buttons["先用示例数据看看"].tap()
        XCTAssert(app.buttons["退出示例"].waitForExistence(timeout: 5))
        app.buttons["退出示例"].tap()
        XCTAssert(app.buttons["扫二维码"].waitForExistence(timeout: 5))
        app.buttons["扫二维码"].tap()
        XCTAssert(app.buttons["手动输入"].waitForExistence(timeout: 5))
        shoot("scan-zh")
    }

    @MainActor func testCountdown() {
        let app = open("zh", ["-sample", "YES", "-page", "account"])
        XCTAssert(app.buttons["盯到重置"].waitForExistence(timeout: 20))
        app.buttons["盯到重置"].tap()
        XCTAssert(app.buttons["不盯了"].waitForExistence(timeout: 5), "倒计时没开始")
        let allow = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        XCUIDevice.shared.press(.home)
        Thread.sleep(forTimeInterval: 2)
        shoot("island-zh")
        // 拉下通知中心，样子和锁屏一样
        let top = allow.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.005))
        top.press(forDuration: 0.1, thenDragTo: allow.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.9)))
        Thread.sleep(forTimeInterval: 1)
        shoot("lock-zh")
        app.activate()
        XCTAssert(app.buttons["不盯了"].waitForExistence(timeout: 5))
        app.buttons["不盯了"].tap()
        XCTAssert(app.buttons["盯到重置"].waitForExistence(timeout: 5))
    }

    /// 手填地址和配对码，连真的后端，直到看见电脑报上来的账户。
    @MainActor func testPairing() throws {
        let ends = (ProcessInfo.processInfo.environment["SERVER"] ?? "").split(separator: ",").map { $0.split(separator: " ").map(String.init) }.filter { $0.count == 2 }
        try XCTSkipIf(ends.isEmpty, "没有给后端的地址")
        for end in ends {
            let app = open("zh", ["-AppleKeyboards", "(en_US@sw=QWERTY;hw=Automatic)"])
            // 上一轮连上的先断开
            if !app.buttons["扫二维码"].waitForExistence(timeout: 10) {
                app.tabBars.buttons["设置"].tap()
                app.buttons.matching(NSPredicate(format: "label CONTAINS '更新' OR label CONTAINS '同步'")).firstMatch.tap()
                app.buttons["断开"].firstMatch.tap()
                app.buttons.matching(identifier: "断开").allElementsBoundByIndex.last?.tap()
            }
            XCTAssert(app.buttons["扫二维码"].waitForExistence(timeout: 10))
            app.buttons["扫二维码"].tap()
            XCTAssert(app.buttons["手动输入"].waitForExistence(timeout: 5))
            app.buttons["手动输入"].tap()
            let address = app.textFields["地址"], code = app.textFields["配对码"]
            XCTAssert(address.waitForExistence(timeout: 5))
            address.tap()
            address.typeText(end[0])
            code.tap()
            code.typeText(end[1])
            app.buttons["连接"].tap()
            let found = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Claude Code · 公司'")).firstMatch.waitForExistence(timeout: 20)
            print("配对 \(URL(string: end[0])?.host() ?? "")：\(found ? "连上了" : "没连上")")
            if !found { shoot("pair-failed-\(URL(string: end[0])?.host() ?? "")") }
            XCTAssert(found, "没连上 \(end[0])")
            app.terminate()
        }
        shoot("paired-zh")
    }
}
