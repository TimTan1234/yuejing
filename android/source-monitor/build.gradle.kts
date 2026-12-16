plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation(project(":core:source"))
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
}
application { mainClass.set("MonitorKt") }
tasks.named<JavaExec>("run") { workingDir("../../tools/book-sources") }
tasks.test { workingDir("../../tools/book-sources") }
