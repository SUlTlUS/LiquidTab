plugins { id("com.android.application") version "9.3.1" }
android {
    namespace = "io.github.liquidtab.cainiao"
    compileSdk = 37
    defaultConfig { applicationId = "io.github.liquidtab.cainiao.embed"; minSdk = 21; targetSdk = 37 }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_21; targetCompatibility = JavaVersion.VERSION_21 }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}
dependencies {
    implementation("androidx.graphics:graphics-shapes:1.1.0") { exclude(group = "androidx.core") }
}
