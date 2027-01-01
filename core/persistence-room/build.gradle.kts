plugins {
    alias(libs.plugins.android.lib)
    alias(libs.plugins.ksp)
}

android {
    namespace = "cn.shitu.store"
    compileSdk = 36
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig { minSdk = 26 }
}

ksp { arg("room.schemaLocation", file("schemas").absolutePath) }

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:simulation"))
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
}
