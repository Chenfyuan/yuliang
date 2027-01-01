plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.android.kmp.library)
}

// 界面上的话：各平台共用的在 docs/words.json，只有 Kotlin 这边要用的在 words.json
extra["words"] = listOf("app.yuliang.words", "W")
extra["wordFiles"] = files("../docs/words.json", "words.json")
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
