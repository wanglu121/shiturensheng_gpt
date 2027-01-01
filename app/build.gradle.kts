plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.compose)
}

android {
    namespace = "cn.shitu.game"
    compileSdk = 36
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig {
        applicationId = "cn.shitu.game"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "0.3.0"
        testInstrumentationRunner = "cn.shitu.game.MonthProbe"
    }
    buildTypes { debug { applicationIdSuffix = ".dev" } }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:simulation"))
    implementation(project(":core:persistence-room"))
    implementation(libs.serialization)
    implementation(platform(libs.compose.bom))
    implementation(libs.material)
    implementation(libs.activity)
    implementation(libs.lifecycle)
    implementation(libs.lifecycle.compose)
    androidTestImplementation(libs.room.runtime)
}

tasks.configureEach {
    when (name) {
        "preDebugBuild" -> dependsOn(":packCheck")
        "preReleaseBuild" -> doFirst { error("CONFIG_REQUIRED: no verified release pack has been registered") }
    }
}
