// Import Gradle DSL helpers for Android and Kotlin configuration
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import com.android.build.api.dsl.ApplicationDefaultConfig as Config

// -----------------------------
// Plugins Section
// -----------------------------
plugins {
    alias(libs.plugins.android.application) // Android Application plugin → marks this module as the main app entry point
    alias(libs.plugins.kotlin.android) // Kotlin Android plugin → enables Kotlin support for Android development
    alias(libs.plugins.kotlin.compose) // Kotlin Compose plugin → adds Jetpack Compose compiler integration
}

///
//  -------------------------------------------------------------------------------------
//  APPLICATION CONFIGURATION
//  -------------------------------------------------------------------------------------
//  Defines the core identity and compatibility parameters of the application.
//  This lambda is applied to the [defaultConfig] block within the [android] section.
private val config: Config.() -> Unit = {
    versionCode = 51                                    // Internal version code
    versionName = "1.9.0"                               // User-facing version name
    applicationId = "org.sgss.videoplayer" // Unique app ID
    minSdk = 28                                         // Minimum supported Android version
    targetSdk = 37                                      // Target SDK
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    vectorDrawables { useSupportLibrary = true }
}

// -----------------------------
// Kotlin Compiler Options
// -----------------------------
// Configure Kotlin compiler with JVM target and advanced language features
kotlin {
    compilerOptions {
        // Target JVM bytecode version (modern Java 17 features)
        jvmTarget = JvmTarget.JVM_17

        // Add experimental/advanced compiler flags
        freeCompilerArgs.addAll(
            //   "-XXLanguage:+ExplicitBackingFields", //  Explicit backing fields
            "-XXLanguage:+NestedTypeAliases",
            "-Xopt-in=kotlin.RequiresOptIn", // Opt-in to @RequiresOptIn APIs
            "-Xwhen-guards",                 // Enable experimental when-guards
            "-Xopt-in=androidx.compose.foundation.ExperimentalFoundationApi", // Compose foundation experimental
            "-Xopt-in=com.zs.compose.theme.ExperimentalThemeApi",             // Custom theme experimental
            "-Xnon-local-break-continue",    // Allow non-local break/continue
            "-Xcontext-sensitive-resolution",// Context-sensitive overload resolution
            "-Xcontext-parameters"           // Enable context parameters (experimental)
        )
    }
}

// -----------------------------
// Compose Compiler Configuration
// -----------------------------
composeCompiler {
    // Stability configuration for Compose compiler
    // TODO - I guess disable these in release builds.reportsDestination =
    //     layout.buildDirectory.dir("compose_compiler")
    // metricsDestination = layout.buildDirectory.dir("compose_compiler")
    stabilityConfigurationFiles = listOf(
        rootProject.layout.projectDirectory.file("stability_config.conf")
    )
}

// -----------------------------
// Android Configuration
// -----------------------------
android {
    buildFeatures { compose = true } // Enable Compose and BuildConfig generation
    namespace = "com.zs.audiofy" // Unique namespace for the app
    compileSdk { version = release(37) { minorApiLevel = 2 } } // Compile against Android SDK level 36 → latest APIs available
    dynamicFeatures += setOf(":feature:codex")
    defaultConfig(config)
    packaging { // Exclude redundant license files from packaging
        jniLibs.keepDebugSymbols.add("**/*.so")
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }

    // -----------------------------
    // Java Compatibility Options
    // -----------------------------
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }


    // -------------------------------------------------------------------------
    // PRODUCT FLAVORS
    // -------------------------------------------------------------------------
    flavorDimensions += "edition"
    productFlavors {
        // STANDARD (Default monetized edition: ads + telemetry + in-app purchases enabled)
        create("standard") { dimension = "edition"; isDefault = true }
        // COMMUNITY (Open-source edition: minimal free build, no ads, no telemetry, no purchases)
        create("community") { dimension = "edition"; versionNameSuffix = "-foss" }
        // PLUS (Privacy-friendly edition: ads + in-app purchases, but telemetry disabled)
        create("plus") {
            dimension = "edition"; versionNameSuffix = "-plus"; applicationIdSuffix = ".pro"
        }
        // PREMIUM (Full unlock edition: all features enabled, no ads, no telemetry, no purchases)
        create("gold") {
            dimension = "edition"; versionNameSuffix = "-gold"; applicationIdSuffix = ".full"
        }
    }

    // -----------------------------
    // Release Signing Config (CI secrets)
    // -----------------------------
    val releaseStoreFile = System.getenv("SIGNING_STORE_FILE")?.takeIf { it.isNotBlank() }
    val releaseStorePassword = System.getenv("SIGNING_STORE_PASSWORD")?.takeIf { it.isNotBlank() }
    val releaseKeyAlias = System.getenv("SIGNING_KEY_ALIAS")?.takeIf { it.isNotBlank() }
    val releaseKeyPassword = System.getenv("SIGNING_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
    val hasReleaseSigning = releaseStoreFile != null &&
        releaseStorePassword != null &&
        releaseKeyAlias != null &&
        releaseKeyPassword != null

    if (hasReleaseSigning) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    // -----------------------------
    // Build Types
    // -----------------------------
    buildTypes {
        // Release build configuration
        release {
            isMinifyEnabled = true       // Enable code shrinking/obfuscation
            isShrinkResources = true     // Remove unused resources
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
        }

        // Debug build configuration
        debug {
            applicationIdSuffix = ".debug"   // Allows installing debug + release side by side
            resValue("string", "launcher_label", "Debug") // Custom launcher label
            versionNameSuffix = "-debug"     // Append suffix to version name
        }
    }
}

// -----------------------------
// Dependencies
// -----------------------------
// Core libraries and Compose ecosystem
dependencies {
    implementation(libs.androidx.koin)                // Dependency injection with Koin
    implementation(libs.bundles.compose)              // Jetpack Compose bundle
    implementation(libs.androidx.startup)             // App startup initialization
    implementation(libs.androidx.splashscreen)        // Splash screen API
    implementation(libs.accompanist.permissions)      // Permissions handling in Compose
    implementation(libs.google.fonts)                 // Google Fonts integration
    implementation(libs.chrisbanes.haze)              // Visual effects library
    implementation(libs.nav2.compose)                 // Navigation for Compose
    implementation(libs.lottie.compose)               // Lottie animations in Compose
    implementation(libs.toolkit.theme)                // Custom theme toolkit
    implementation(libs.toolkit.foundation)           // Foundation toolkit
    implementation(libs.toolkit.preferences)          // Preferences toolkit
    implementation(libs.coil.compose)                 // Image loading in Compose
    implementation(libs.coil.video)                   // Video thumbnails with Coil
    implementation(libs.androidx.constraint.layout)   // ConstraintLayout support
    implementation(libs.mp3agic)  // Temporary MP3 library (to be moved later)
    implementation(libs.androidx.graphics.shapes) // Graphics utilities

    // Project modules
    api(project(":core"))                             // Expose core module APIs
    implementation(project(":feature:widget"))        // Widget feature module
}