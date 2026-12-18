plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.yuejing.reader.core.data"
    compileSdk = 35
    defaultConfig {
        minSdk = 26
        resValue("string", "catalog_endpoint", providers.gradleProperty("catalogUrl").orElse("").get())
        resValue("string", "jjwxc_catalog_endpoint", providers.gradleProperty("jjwxcCatalogUrl").orElse("").get())
        resValue("string", "qidian_cover_lookup_endpoint", providers.gradleProperty("coverLookupUrl").orElse("").get())
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":core:model"))
    api(project(":core:reader-engine"))
    api(project(":core:remote"))
    api(project(":core:source"))
    implementation(project(":core:database"))
    implementation(project(":core:datastore"))
    implementation(project(":core:parser"))
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.kotlinx.coroutines.android)
    api(libs.kotlinx.serialization.json)
    implementation(libs.hilt.android)
    implementation(libs.jsoup)
    implementation(libs.tdlib.core)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.okhttp.mockwebserver)
}
