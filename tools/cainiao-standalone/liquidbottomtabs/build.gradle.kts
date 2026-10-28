plugins {
    id("com.android.application") version "9.3.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.10"
}
android {
    namespace = "io.github.liquidtab.cainiao"
    compileSdk = 37
    defaultConfig { applicationId = "io.github.liquidtab.cainiao.tabs"; minSdk = 23; targetSdk = 37 }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_21; targetCompatibility = JavaVersion.VERSION_21 }
    androidResources.additionalParameters += listOf("--package-id", "0x7e", "--allow-reserved-package-id")
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}
dependencies {
    implementation(files("../../../build/cainiao-standalone/liquidglass-native-tabs.jar"))
    implementation("androidx.compose.foundation:foundation:1.11.3")
    implementation("androidx.compose.material:material:1.11.3")
    implementation("io.github.kyant0:backdrop-android:2.0.1") { isTransitive = false }
    implementation("io.github.kyant0:shapes-android:1.2.1") { isTransitive = false }
    implementation("androidx.lifecycle:lifecycle-runtime:2.10.0")
    implementation("androidx.savedstate:savedstate:1.2.1")
}
configurations.configureEach {
    resolutionStrategy.force("androidx.core:core-ktx:1.17.0", "androidx.core:core:1.17.0")
}
