plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.offlineglass"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.liquidtab.bilibili"
        minSdk = 35
        targetSdk = 37
        versionCode = 310
        versionName = "2.1.92"

        vectorDrawables.useSupportLibrary = true
    }

    flavorDimensions += "targetApp"
    productFlavors {
        create("bilibili") {
            dimension = "targetApp"
            applicationId = "io.github.liquidtab.bilibili"
            versionNameSuffix = "-bilibili"
        }
        create("netease") {
            dimension = "targetApp"
            applicationId = "io.github.liquidtab.netease"
            versionNameSuffix = "-netease"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Retired binary artwork is excluded from both APK variants.
    androidResources {
        ignoreAssetsPatterns += listOf("weibo", "mi_market_icons")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlin {
        jvmToolchain(21)
    }

    packaging {
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "META-INF/versions/**"
        )
    }

    buildTypes {
        debug {
            applicationIdSuffix = ""
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    "neteaseImplementation"(project(":melox-tabbar"))
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.material3:material3:1.5.0-alpha24")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    // Canonical smoothed-corner geometry shared by View/Canvas and Compose.
    implementation("androidx.graphics:graphics-shapes:1.1.0")

    // Navigation 3 owns the secondary-page back stack and predictive-back transition.
    implementation("androidx.navigation3:navigation3-runtime:1.1.4")
    implementation("androidx.navigationevent:navigationevent-compose:1.1.2")

    implementation("top.yukonga.miuix.kmp:miuix-ui-android:0.9.3")
    implementation("top.yukonga.miuix.kmp:miuix-icons-android:0.9.3")
    implementation("top.yukonga.miuix.kmp:miuix-preference-android:0.9.3")
    implementation("top.yukonga.miuix.kmp:miuix-blur-android:0.9.3")
    implementation("top.yukonga.miuix.kmp:miuix-squircle-android:0.9.3")
    implementation("top.yukonga.miuix.kmp:miuix-navigation3-ui-android:0.9.3")

    compileOnly(project(":xposed-stubs"))
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.1")
}
