#if os(macOS)
import Foundation
import YuanqueCore

/// 把一段脚本接进 Claude Code 官方的状态栏设置。脚本把用量存到圆缺的文件夹里，
/// 再原样调用用户本来的状态栏命令，所以原来的显示不变。全程不碰登录令牌。
struct ClaudeSetup: Sendable {
    enum State: Equatable, Sendable { case notFound, ready, connected, broken }

    /// 脚本被调用过没有，调用时有没有收到额度。
    enum Heard: Equatable, Sendable { case never, noLimits, working }

    static let data = "claude-status.json", seen = "claude-status.seen"
    private static let script = "claude-statusline.sh", previous = "previous-statusline", previousJson = "previous-statusline.json", backup = "claude-settings-backup.json"

    static var home: String { ProcessInfo.processInfo.environment["CLAUDE_CONFIG_DIR"] ?? NSHomeDirectory() + "/.claude" }

    let folder: Folder
    var claude = Self.home

    private var settings: URL { URL(filePath: claude).appending(path: "settings.json") }

    func state() -> State {
        guard FileManager.default.fileExists(atPath: claude) else { return .notFound }
        guard let root = read() else { return .broken }
        return isOurs(root) && folder.read(Self.script) != nil ? .connected : .ready
    }

    func heard() -> Heard {
        let files = FileManager.default
        return files.fileExists(atPath: folder.file(Self.data).path) ? .working : files.fileExists(atPath: folder.file(Self.seen).path) ? .noLimits : .never
    }

    private static let elsewhere = ["ANTHROPIC_BASE_URL", "ANTHROPIC_AUTH_TOKEN", "ANTHROPIC_API_KEY", "CLAUDE_CODE_USE_BEDROCK", "CLAUDE_CODE_USE_VERTEX", "CLAUDE_CODE_USE_FOUNDRY"]

    /// 设置里有没有填别家的地址或 Key（CC Switch 就是这么切换的）。只看这几项是不是空的，里面的内容不显示也不保存。
    func usesAnotherProvider() -> Bool {
        guard let root = read() else { return false }
        return root["apiKeyHelper"] != nil || Self.elsewhere.contains { name in root["env"]?[name].map { ![.text(""), .raw("null")].contains($0) } ?? false }
    }

    func connect() throws {
        guard var root = read() else { throw Self.brokenError }
        let before = try? String(contentsOf: settings, encoding: .utf8)
        var line = root["statusLine"]
        if case .object = line {} else { line = nil }
        if !isOurs(root) {
            for name in [Self.previous, Self.previousJson] { folder.delete(name) }
            if let line { try folder.write(Self.previousJson, line.written()) }
            if let command = Self.command(root) { try folder.write(Self.previous, command) }
        }
        try renew()
        if let before { try folder.write(Self.backup, before) }
        // 留着用户设过的 padding 之类，只换命令
        var ours = line ?? .object([])
        ours["type"] = .text("command")
        ours["command"] = .text("\"\(folder.file(Self.script).path)\"")
        root["statusLine"] = ours
        try write(root)
    }

    /// 把脚本换成这一版的，别的都不动。
    func renew() throws {
        func left(_ window: WindowKind) -> String { L("\(window.label)剩 \("%s")%").replacing("%s%", with: "%s%%") }
        let text = Self.source.replacing("@DATA@", with: folder.file(Self.data).path).replacing("@FIVE@", with: left(.fiveHour)).replacing("@WEEK@", with: left(.week))
        if folder.read(Self.script) != text { try folder.write(Self.script, text) }
        try FileManager.default.setAttributes([.posixPermissions: 0o700], ofItemAtPath: folder.file(Self.script).path)
    }

    func disconnect() throws {
        guard var root = read() else { throw Self.brokenError }
        if isOurs(root) {
            root["statusLine"] = folder.read(Self.previousJson).flatMap { OrderedJSON($0) }
            try write(root)
        }
        for name in [Self.previous, Self.previousJson, Self.script, Self.data, Self.seen] { folder.delete(name) }
    }

    private static var brokenError: ApiError { ApiError(0, L("settings.json 不是有效的 JSON，没有改动它")) }

    private static func command(_ root: OrderedJSON) -> String? { root["statusLine"]?["command"]?.string }

    private func isOurs(_ root: OrderedJSON) -> Bool { Self.command(root)?.contains(folder.file(Self.script).path) ?? false }

    /// 没有这个文件是空的，读不了或者坏的返回 nil。
    private func read() -> OrderedJSON? {
        guard FileManager.default.fileExists(atPath: settings.path) else { return .object([]) }
        guard let text = try? String(contentsOf: settings, encoding: .utf8) else { return nil }
        if text.allSatisfy(\.isWhitespace) { return .object([]) }
        guard let root = OrderedJSON(text), case .object = root else { return nil }
        return root
    }

    private func write(_ root: OrderedJSON) throws {
        // settings.json 可能是指向 dotfiles 仓库的链接，要写到真正的文件里，不能把链接换掉
        let target = settings.resolvingSymlinksInPath()
        let mode = try? FileManager.default.attributesOfItem(atPath: target.path)[.posixPermissions]
        try Data((root.written() + "\n").utf8).write(to: target, options: .atomic)
        if let mode { try? FileManager.default.setAttributes([.posixPermissions: mode], ofItemAtPath: target.path) }
    }

    /// 从 windows/Yuanque.Core/Host/claude-statusline.sh 搬来，只是两个窗口的说法跟着界面的语言走。
    private static let source = #"""
#!/bin/sh
# 由“圆缺”生成：存下 Claude Code 给状态栏的用量，再调用你原来的状态栏命令。
dir=$(cd "$(dirname "$0")" && pwd)
data='@DATA@'
input=$(cat)
umask 077
case "$input" in
  *'"rate_limits"'*)
    printf '%s' "$input" > "$data.$$" && mv -f "$data.$$" "$data" && rm -f "${data%.json}.seen"
    ;;
  *)
    [ -e "$data" ] || : > "${data%.json}.seen"
    ;;
esac
if [ -s "$dir/previous-statusline" ]; then
  run=$(command -v bash || command -v sh)
  printf '%s' "$input" | "$run" "$dir/previous-statusline"
else
  flat=$(printf '%s' "$input" | tr -d ' \n\t')
  left() {
    used=$(printf '%s' "$flat" | sed -n "s/.*\"$1\":{[^}]*\"used_percentage\":\([0-9]*\).*/\1/p")
    [ -n "$used" ] && printf "$2  " "$((100 - used))"
  }
  left five_hour '@FIVE@'
  left seven_day '@WEEK@'
fi
exit 0

"""#
}
#endif
