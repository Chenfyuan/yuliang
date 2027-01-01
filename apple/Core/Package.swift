// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "YuanqueCore",
    platforms: [.macOS(.v14), .iOS(.v17)],
    products: [
        .library(name: "YuanqueCore", targets: ["YuanqueCore"]),
        .library(name: "YuanqueHost", targets: ["YuanqueHost"]),
    ],
    targets: [
        // 额度计算、各家格式的解析和同步，Mac 和 iPhone 共用
        .target(name: "YuanqueCore", resources: [.process("Resources")]),
        // 在这台 Mac 上采集：运行官方命令、读会话日志、接状态栏
        .target(name: "YuanqueHost", dependencies: ["YuanqueCore"]),
        .testTarget(name: "YuanqueCoreTests", dependencies: ["YuanqueCore"]),
        .testTarget(name: "YuanqueHostTests", dependencies: ["YuanqueHost", "YuanqueCore"]),
    ]
)
