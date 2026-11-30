import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Each adapter owns its identity, version, sources and optional dependencies.
// Split flavors compile common + one adapter; all uses a generated union without cross-adapter imports.
val adapters = rootProject.file("adapters").listFiles().orEmpty()
    .filter { it.isDirectory && it.resolve("adapter.properties").isFile }
    .sortedBy { it.name }
    .associate { directory ->
        directory.name to Properties().apply {
            directory.resolve("adapter.properties").reader(Charsets.UTF_8).use { load(it) }
        }
    }

val combinedAdapters = adapters.filterValues { it.getProperty("template") != "true" }
val combinedMetadata = Properties().apply {
    rootProject.file("bundles/all/build.properties").reader(Charsets.UTF_8).use { load(it) }
}
val combinedSources = layout.buildDirectory.dir("generated/all/main")
val generateCombinedSources = tasks.register<Exec>("generateCombinedSources") {
    inputs.dir(rootProject.file("adapters"))
    inputs.files(rootProject.file("tools/generate-combined-build.py"), rootProject.file("tools/adapter_metadata.py"))
    outputs.dir(combinedSources)
    workingDir(rootProject.projectDir)
    commandLine("python", "tools/generate-combined-build.py", "--output", combinedSources.get().asFile.path)
}

android {
    namespace = "io.github.offlineglass"
    compileSdk = 37

    defaultConfig {
        minSdk = 35
        targetSdk = 37

        vectorDrawables.useSupportLibrary = true
    }

    flavorDimensions += "targetApp"
    productFlavors {
        create("all") {
            dimension = "targetApp"
            applicationId = combinedMetadata.getProperty("applicationId")
            versionCode = combinedMetadata.getProperty("versionCode").toInt()
            versionName = combinedMetadata.getProperty("versionName")
            versionNameSuffix = "-all"
            combinedAdapters.keys.forEach { key ->
                val rules = rootProject.file("adapters/$key/proguard-rules.pro")
                if (rules.isFile) proguardFiles(rules)
            }
        }
        adapters.forEach { (key, metadata) ->
            create(key) {
                dimension = "targetApp"
                applicationId = metadata.getProperty("applicationId")
                versionCode = metadata.getProperty("versionCode").toInt()
                versionName = metadata.getProperty("versionName")
                versionNameSuffix = "-$key"
                val rules = rootProject.file("adapters/$key/proguard-rules.pro")
                if (rules.isFile) proguardFiles(rules)
            }
        }
    }

    sourceSets {
        fun com.android.build.api.dsl.AndroidSourceSet.useSources(path: String) {
            val directory = rootProject.file(path)
            setRoot(directory.path)
        }
        getByName("main").useSources("common/src/main")
        getByName("main").kotlin.srcDir(rootProject.file("common/src/melox/java"))
        getByName("release").res.srcDir(rootProject.file("common/src/meloxRelease/res"))
        getByName("debug").useSources("common/src/debug")
        getByName("test").useSources("common/src/test")
        getByName("all").setRoot(combinedSources.get().asFile.path)
        maybeCreate("testAll").apply {
            java.srcDir(rootProject.file("bundles/all/src/test/java"))
            kotlin.srcDir(rootProject.file("bundles/all/src/test/java"))
            combinedAdapters.keys.forEach { key ->
                java.srcDir(rootProject.file("adapters/$key/src/test/java"))
                kotlin.srcDir(rootProject.file("adapters/$key/src/test/java"))
            }
        }
        adapters.keys.forEach { key ->
            getByName(key).useSources("adapters/$key/src/main")
            maybeCreate("test${key.replaceFirstChar { it.uppercaseChar() }}")
                .useSources("adapters/$key/src/test")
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

tasks.register("testAdaptersDebug") {
    group = "verification"
    description = "Run common and adapter unit tests for every discovered debug flavor."
    dependsOn(adapters.keys.map { "test${it.replaceFirstChar(Char::uppercaseChar)}DebugUnitTest" })
    dependsOn("testAllDebugUnitTest")
}

tasks.configureEach {
    if (name == "preAllDebugBuild" || name == "preAllReleaseBuild") dependsOn(generateCombinedSources)
}

dependencies {
    implementation("dev.liquidglass:liquidglass-ui:2.1.6")
    testImplementation("junit:junit:4.13.2")
    adapters.forEach { (key, metadata) ->
        metadata.getProperty("dependencies", "").split(',')
            .map(String::trim).filter(String::isNotEmpty).forEach {
                add("${key}Implementation", it)
            }
    }
    combinedAdapters.values.flatMap { it.getProperty("dependencies", "").split(',') }
        .map(String::trim).filter(String::isNotEmpty).distinct().forEach {
            add("allImplementation", it)
        }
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
