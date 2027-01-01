import ActivityKit
import Foundation
import YuanqueCore

/// “盯到重置”：锁屏和灵动岛上的倒计时。没有推送，所以几点用完、几点重置一开始就写在里面，到点自己换。
nonisolated struct Countdown: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var left: Double
        var from: Date
        /// 照现在的速度几点用完。撑得到重置就是空的。
        var runsOutAt: Date?
        var resetsAt: Date
        /// 用完了换哪个。
        var next: String?
        var runsOutText: String
        var resetsText: String
    }

    let account: AccountKey
    let window: WindowKind
    let language: Language
}
