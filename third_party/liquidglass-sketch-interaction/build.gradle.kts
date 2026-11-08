plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.offlineglass.sketchinteraction"
    compileSdk = 37
    defaultConfig { minSdk = 35 }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    api(platform("androidx.compose:compose-bom:2026.06.01"))
    api("androidx.compose.foundation:foundation:1.12.0-beta01")
    api("androidx.compose.ui:ui:1.12.0-beta01")
    api("androidx.compose.animation:animation-core:1.12.0-beta01")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.savedstate:savedstate-ktx:1.4.0")
}
