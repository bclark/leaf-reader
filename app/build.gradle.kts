plugins {
    alias(libs.plugins.baselineprofile)
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val guidedPreview = providers.gradleProperty("leafGuidedPreview").orNull == "true"

android {
    namespace = "net.digitalbc.leafreader"
    testOptions { unitTests.isIncludeAndroidResources = true }
    compileSdk = 36
    buildToolsVersion = "36.1.0"

    defaultConfig {
        applicationId = "net.digitalbc.leafreader"
        minSdk = 26
        targetSdk = 36
        versionName = "0.3.8"
        versionCode = if (guidedPreview) 30912 else 30800

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("full") {
            dimension = "distribution"
            proguardFiles("src/full/proguard-rules.pro")
        }
        create("fdroid") {
            dimension = "distribution"
        }
    }

    // Release signing is configured only when a valid keystore file is supplied via environment variables
    // (the CI release workflow decodes it from repo secrets). If not configured or empty, builds stay unsigned.
    val releaseKeystore = System.getenv("KEYSTORE_FILE")
        ?.takeIf { it.isNotBlank() }
        ?.let { file(it) }
        ?.takeIf { it.exists() && it.length() > 0 }
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    sourceSets.getByName("main").java.srcDir(if (guidedPreview) "src/guidedPreview/java" else "src/wholePage/java")
    if (guidedPreview) {
        sourceSets.getByName("main").assets.srcDir("src/guidedPreview/assets")
        sourceSets.getByName("debug").manifest.srcFile("src/guidedPreview/AndroidManifest.xml")
        sourceSets.getByName("test").java.srcDir("src/testGuidedPreview/java")
    }

    buildTypes {
        // Isolated Fold preview. Without the flag normal debug/release IDs are unchanged.
        getByName("debug") {
            if (guidedPreview) {
                applicationIdSuffix = ".guidedmain"
                versionNameSuffix = "-guided-main-preview"
                resValue("string", "app_name", "Leaf Guided Main Preview")
            } else if (providers.gradleProperty("leafShelfPreview").orNull == "true") {
                applicationIdSuffix = ".shelfpreview"
                versionNameSuffix = "-shelf-preview"
                resValue("string", "app_name", "Leaf Shelf Preview")
            }
        }
        // Device fault injection has its own sandbox and is never packaged in release builds.
        create("recoveryQa") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".recoveryqa"
            versionNameSuffix = "-recovery-qa"
            matchingFallbacks += listOf("debug")
        }
        release {
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
            // R8 strips dead code; resource shrinking drops unreferenced resources.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // Sign only if release signingConfig is configured via secrets;
            // otherwise, leave unsigned for clean F-Droid builds.
            val releaseConfig = signingConfigs.findByName("release")
            if (releaseConfig != null) {
                signingConfig = releaseConfig
            }
        }
        // Local release-like profiling: production optimizations, debug certificate, existing app data.
        create("performance") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
        // An isolated sandbox for synthetic profile/benchmark journeys; never replaces Leaf.
        create("profileQa") {
            initWith(getByName("performance"))
            applicationIdSuffix = ".benchmark"
            versionNameSuffix = "-benchmark"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        if (guidedPreview) buildConfig = true
    }

    // Robolectric Compose tests need the merged debug manifest and string resources.
    testOptions.unitTests.isIncludeAndroidResources = true

    // Exclude .tflite model assets from Android packaging while panel detection is disabled.
    androidResources {
        ignoreAssetsPatterns += listOf("*.tflite")
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            excludes += "**/*.tflite"
        }
        // Compress the native libraries inside the APK (they ship uncompressed by default). This
        // keeps every ABI but shrinks the download — the libs are extracted at install time.
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation(project(":shared"))
    if (guidedPreview) implementation("com.microsoft.onnxruntime:onnxruntime-android:1.28.0@aar")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")

    // Transitive1.3.1 rejects SDK37;1.4.1 supports the forward-compatible ART format.
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.documentfile)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.commons.compress)
    "fullImplementation"(libs.sevenzip) {
        exclude(group = "androidx.appcompat", module = "appcompat")
    }
    implementation(libs.smbj)
    implementation(libs.okhttp)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.test.manifest)
}

androidComponents {
    beforeVariants { variant ->
        if (guidedPreview && (variant.buildType != "debug" || ("distribution" to "full") !in variant.productFlavors)) {
            variant.enable = false
        }
    }
}

// Generate explicitly on a dedicated QA device; normal assemblies never start device tests.
// Only isolated Full QA generates/consumes the experimental app profiles.
// Release/Performance retain dependency profiles until app-owned gains are demonstrated.
baselineProfile {
    automaticGenerationDuringBuild = false
    saveInSrc = true
    mergeIntoMain = false
    variants {
        create("fullProfileQa") { from(project(":macrobenchmark")) }
    }
}
