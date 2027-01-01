plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.negotiation)
    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.client.java)
    implementation(libs.sqlite.jdbc)
    implementation(libs.slf4j.simple)
    testImplementation(kotlin("test"))
    testImplementation(libs.ktor.server.test)
    testImplementation(libs.ktor.client.negotiation)
}

kotlin { jvmToolchain(21) }

application {
    applicationName = "yuliang-server"
    mainClass = "app.yuliang.server.MainKt"
    applicationDefaultJvmArgs = listOf("-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8")
}

tasks.test { useJUnitPlatform() }

distributions.main {
    contents { from("deploy") { into("deploy") } }
}
