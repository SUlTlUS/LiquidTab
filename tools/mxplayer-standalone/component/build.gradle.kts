plugins {
    id("com.android.application") version "9.3.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.10"
}

android {
    namespace = "io.github.liquidtab.mxplayer"
    compileSdk = 37
    defaultConfig {
        applicationId = "io.github.liquidtab.mxplayer.embed"
        minSdk = 33
        targetSdk = 37
    }
    buildFeatures {
        compose = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    kotlin {
        jvmToolchain(21)
    }
    androidResources.additionalParameters += listOf("--package-id", "0x7e", "--allow-reserved-package-id")
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            optimization {
                keepRules {
                    ignoreFromAllExternalDependencies(true)
                }
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
}

dependencies {
    implementation("dev.liquidglass:liquidglass-ui:2.1.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material3:material3:1.5.0-alpha24")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.lifecycle:lifecycle-runtime:2.10.0")
    implementation("androidx.savedstate:savedstate:1.2.1")
}

configurations.configureEach {
    resolutionStrategy.force("androidx.core:core-ktx:1.17.0", "androidx.core:core:1.17.0")
    exclude(group = "androidx.profileinstaller")
}
