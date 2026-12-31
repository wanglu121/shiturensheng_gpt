plugins {
    base
    alias(libs.plugins.jvm) apply false
    alias(libs.plugins.android) apply false
    alias(libs.plugins.android.lib) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.compose) apply false
}
apply(from = "gradle/pack-check.gradle.kts")

tasks.wrapper {
    gradleVersion = "9.9.0"
    distributionSha256Sum = "0b00b0ffe07c4d4789c12d4935a44a7057d55774b7540bd4a3f76f336deb177a"
}
