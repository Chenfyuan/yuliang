import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose)
}

dependencies {
    implementation(project(":ui"))
    implementation(compose.desktop.currentOs)
    implementation(libs.coroutines.swing)
    implementation(libs.ktor.client.java)
    implementation(libs.slf4j.nop)
    testImplementation(kotlin("test"))
}

kotlin { jvmToolchain(21) }

// 版本号只写在根目录的 VERSION 里，程序运行时从这份读
tasks.processResources { from(rootProject.file("VERSION")) }

tasks.test {
    useJUnitPlatform()
    environment("LC_ALL", "C.UTF-8")
}

compose.desktop.application {
    mainClass = "app.yuliang.desktop.MainKt"
    jvmArgs += listOf("-Xmx256m", "-Dapple.awt.enableTemplateImages=true")
    nativeDistributions {
        targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
        modules("java.net.http", "java.sql", "jdk.crypto.ec", "jdk.unsupported")
        packageName = "Yuliang"
        packageVersion = project.version.toString()
        description = "AI 工具额度监控"
        macOS {
            bundleID = "app.yuliang.desktop"
            dockName = "余量"
            iconFile.set(project.file("icons/icon.icns"))
        }
        windows {
            menu = true
            shortcut = true
            perUserInstall = true
            upgradeUuid = "6f0f4c0e-6b6e-4b5a-9a3c-5d3f0b1f7c21"
            iconFile.set(project.file("icons/icon.ico"))
        }
        linux {
            packageName = "yuliang"
            iconFile.set(project.file("icons/icon.png"))
            menuGroup = "Utility"
            appCategory = "utils"
            debMaintainer = "yuliang@localhost"
        }
    }
}

// 一个 jar 里带齐 Mac、Windows、Linux 的图形库，装了 Java 21 就能双击运行，不用等安装包
val portableJar by tasks.registering(Jar::class) {
    archiveFileName = "yuliang-desktop-${project.version}.jar"
    destinationDirectory = layout.buildDirectory.dir("portable")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    isZip64 = true
    manifest { attributes("Main-Class" to "app.yuliang.desktop.MainKt", "Multi-Release" to "true") }
    from(sourceSets.main.get().output)
    from(configurations.runtimeClasspath.map { files -> files.filter { it.exists() }.map { if (it.isDirectory) it else zipTree(it) } })
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/INDEX.LIST", "module-info.class", "META-INF/versions/*/module-info.class")
}
