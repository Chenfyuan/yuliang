import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

// 签名信息只从环境变量或本机的 keystore.properties 读，不进仓库
val signing = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}
fun secret(name: String): String? = System.getenv("YULIANG_$name") ?: signing.getProperty(name)

android {
    namespace = "app.yuliang.android"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "app.yuliang"
        minSdk = 26
        targetSdk = 37
        versionCode = rootProject.extra["versionCode"] as Int
        versionName = project.version.toString()
    }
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

dependencies {
    implementation(project(":ui"))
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
