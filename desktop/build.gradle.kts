plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose)
}

// 只有这个程序才有的话。各平台都有的在 docs/words.json，规则在 docs/文案.md
extra["words"] = listOf("app.yuanque.desktop", "D")
extra["wordFiles"] = files("words.json")
apply(from = "../gradle/words.gradle.kts")

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(libs.coroutines.swing)
    implementation(libs.ktor.client.java)
    implementation(libs.slf4j.nop)
    implementation(libs.jna)
    implementation(libs.dbus.core)
    implementation(libs.dbus.socket)
    implementation(libs.zxing)
    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(21)
    sourceSets.main { kotlin.srcDir(tasks.named("generateWords")) }
}

// 版本号只写在根目录的 VERSION 里，程序运行时从这份读
tasks.processResources { from(rootProject.file("VERSION")) }

tasks.test {
    useJUnitPlatform()
    environment("LC_ALL", "C.UTF-8")
}

// 叫窗口管理器来拖动窗口时，要用 AWT 自己的那条 X11 连接
val opens = listOf("java.desktop/sun.awt", "java.desktop/sun.awt.X11")

compose.desktop.application {
    mainClass = "app.yuanque.desktop.MainKt"
    jvmArgs += listOf("-Xmx256m") + opens.map { "--add-opens=$it=ALL-UNNAMED" }
    nativeDistributions {
        modules("java.instrument", "java.management", "java.net.http", "jdk.crypto.ec", "jdk.httpserver", "jdk.security.auth", "jdk.unsupported")
        packageName = "yuanque"
        packageVersion = project.version.toString()
        linux { iconFile.set(file("linux/icons/512.png")) }
    }
}

// Compose 自带的 deb 打包改不了 .desktop 文件名和图标位置，应用列表、通知和任务栏就对不上号，所以自己排一遍文件再打包
val deb by tasks.registering(Exec::class) {
    val root = layout.buildDirectory.dir("deb/root")
    val out = layout.buildDirectory.file("deb/yuanque.deb")
    val image = tasks.named("createDistributable")
    dependsOn(image)
    inputs.dir("linux")
    inputs.files(image)
    outputs.file(out)
    commandLine("sh", "linux/deb.sh", layout.buildDirectory.dir("compose/binaries/main/app/yuanque").get().asFile.path, root.get().asFile.path, out.get().asFile.path, project.version.toString())
}

// 装了 Java 21 就能运行的单个文件，给用不了 deb 的发行版
val portableJar by tasks.registering(Jar::class) {
    archiveFileName = "yuanque.jar"
    destinationDirectory = layout.buildDirectory.dir("portable")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    isZip64 = true
    manifest { attributes("Main-Class" to "app.yuanque.desktop.MainKt", "Multi-Release" to "true", "Add-Opens" to opens.joinToString(" ")) }
    from(sourceSets.main.get().output)
    from(configurations.runtimeClasspath.map { files -> files.filter { it.exists() }.map { if (it.isDirectory) it else zipTree(it) } })
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/INDEX.LIST", "module-info.class", "META-INF/versions/*/module-info.class")
}
