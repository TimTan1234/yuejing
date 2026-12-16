plugins {
    application
    alias(libs.plugins.kotlin.jvm)
}

kotlin { jvmToolchain(17) }

application { mainClass.set("com.yuejing.checker.MainKt") }

dependencies {
    implementation(project(":core:source"))
    runtimeOnly("org.xerial:sqlite-jdbc:3.41.2.2")
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
}

tasks.processResources {
    from("../../tools/book-sources") {
        include("samples.tsv", "yuejing-free.json", "yuejing-community.json")
    }
}
