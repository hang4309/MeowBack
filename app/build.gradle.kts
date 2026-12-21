plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.kotlin)
}
android {
    namespace = "dev.meowback.android"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.meowback.android.linked"
        minSdk = 30
        targetSdk = 36
        versionCode = 3
        versionName = "1.1.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { buildConfig = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
    lint { abortOnError = true }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(libs.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.json)
    testImplementation(libs.mockwebserver)
}
