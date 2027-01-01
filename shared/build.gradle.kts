plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.android.kmp.library)
}

// 各平台共用的话，规则在 docs/文案.md
extra["words"] = listOf("app.yuliang.words", "W")
extra["wordFiles"] = files("../docs/words.json")
apply(from = "../gradle/words.gradle.kts")

kotlin {
    jvmToolchain(21)
    jvm()
    android {
        namespace = "app.yuliang.shared"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 26
    }
    sourceSets {
        commonMain { kotlin.srcDir(tasks.named("generateWords")) }
        commonMain.dependencies {
            api(libs.serialization.json)
            api(libs.datetime)
            api(libs.coroutines.core)
            api(libs.ktor.client.core)
            implementation(libs.ktor.client.negotiation)
            api(libs.ktor.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
