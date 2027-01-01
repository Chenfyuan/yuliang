plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.client.java)
    implementation(libs.sqlite.jdbc)
    implementation(libs.slf4j.simple)
    testImplementation(kotlin("test"))
    testImplementation(libs.ktor.server.test)
    testImplementation(libs.ktor.client.negotiation)
}

kotlin { jvmToolchain(21) }

application {
    // 压缩包里的文件夹和程序都叫这个名字，服务文件里写着它，要改一起改
    applicationName = "yuanque-server"
    mainClass = "app.yuliang.server.MainKt"
    applicationDefaultJvmArgs = listOf("-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8")
}

tasks.test { useJUnitPlatform() }

distributions.main {
    contents { from("deploy") { into("deploy") } }
}
