import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

// 界面上的话：各平台共用的是 shared 里的 W，安卓自己的在 words.json，编译时变成 A
extra["words"] = listOf("app.yuanque.words", "A")
extra["wordFiles"] = files("words.json")
apply(from = "../gradle/words.gradle.kts")

// 签名信息只从环境变量或本机的 keystore.properties 读，不进仓库
val signing = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}
fun secret(name: String): String? = System.getenv("YULIANG_$name") ?: signing.getProperty(name)

android {
    namespace = "app.yuanque"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        // 一旦发布就不能再改，各平台都用这一个
        applicationId = "io.github.chenfyuan.yuanque"
        minSdk = 26
        targetSdk = 37
        versionCode = rootProject.extra["versionCode"] as Int
        versionName = project.version.toString()
    }
    buildFeatures.buildConfig = true
    signingConfigs {
        if (secret("STORE_FILE") != null) create("release") {
            storeFile = file(secret("STORE_FILE")!!)
            storePassword = secret("STORE_PASSWORD")
            keyAlias = secret("KEY_ALIAS")
            keyPassword = secret("KEY_PASSWORD")
        }
    }
    buildTypes {
        release {
            // 压缩混淆要在真机上验证过才能开，先关着
            isMinifyEnabled = false
            // 没配正式签名时用 Android 工具在本机自动生成的调试签名，装得上，但以后换正式签名要先卸载
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all { it.environment("LC_ALL", "C.UTF-8"); it.systemProperty("robolectric.graphicsMode", "NATIVE"); it.maxHeapSize = "2g" }
    }
    packaging.resources.excludes += setOf("META-INF/*.kotlin_module", "META-INF/INDEX.LIST", "META-INF/versions/**")
}

android.sourceSets.named("main") { kotlin.directories += layout.buildDirectory.dir("generated/words/kotlin").get().asFile.path }
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach { dependsOn("generateWords") }

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.navigation3)
    implementation(libs.androidx.camera)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.compose)
    implementation(libs.zxing)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.core)
    implementation(libs.androidx.lifecycle)
    implementation(libs.androidx.work)
    implementation(libs.androidx.glance)
    implementation(libs.ktor.client.okhttp)

    testImplementation(libs.robolectric)
    testImplementation(libs.junit4)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.ktor.server.cio)
    testImplementation(project(":server"))
}
