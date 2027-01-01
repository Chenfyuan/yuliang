plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.compose) apply false
}

// 版本号只在根目录的 VERSION 里写一次，各模块用 project.version 和 rootProject.extra["versionCode"]
val appVersion = providers.fileContents(layout.projectDirectory.file("VERSION")).asText.get().trim()
val (major, minor, patch) = requireNotNull(Regex("""(\d+)\.(\d{1,2})\.(\d{1,2})""").matchEntire(appVersion)) { "VERSION 里要写成 2.1.0 这样，现在是“$appVersion”" }.destructured
extra["versionCode"] = major.toInt() * 10000 + minor.toInt() * 100 + patch.toInt()
allprojects { version = appVersion }
