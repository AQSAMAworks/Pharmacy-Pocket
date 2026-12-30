plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// scripts/ship.py settles the version of whatever CI builds. A build of your own is only ever a development build.
val buildVersionCode = providers.gradleProperty("versionCode").orNull?.toInt() ?: 1
val buildVersionName = providers.gradleProperty("versionName").orNull ?: "3.0.0-local"
val buildAbis = providers.gradleProperty("pharmacy.abis").orNull.orEmpty().split(",").filter { it.isNotBlank() }

android {
    namespace = "com.aqsama.pharmacypocket"
    compileSdk = 37
    compileSdkMinor = 0

    defaultConfig {
        applicationId = "com.aqsama.pharmacypocket"
        minSdk = 29
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = buildVersionCode
        versionName = buildVersionName
        if (buildAbis.isNotEmpty()) ndk.abiFilters += buildAbis
    }

    signingConfigs {
        create("preview") {
            // Intentionally public, so that anyone's preview or debug build installs over any other. Never for a release.
            storeFile = rootProject.file("signing/preview.jks")
            storePassword = "pharmacy-pocket-preview"
            keyAlias = "preview"
            keyPassword = "pharmacy-pocket-preview"
        }
    }

    testOptions { unitTests.isIncludeAndroidResources = true }

    buildFeatures {
        compose = true
        resValues = true
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            signingConfig = signingConfigs.getByName("preview")
            resValue("string", "app_name", "Pharmacy Pocket Dev")
        }
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            resValue("string", "app_name", "Pharmacy Pocket")
            // Left unsigned: the release key is only ever in the signing job of release.yml.
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".native"
            resValue("string", "app_name", "Pharmacy Pocket Preview")
            signingConfig = signingConfigs.getByName("preview")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "/META-INF/LICENSE*",
            "/META-INF/NOTICE*",
        )
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.compose.ui:ui:1.12.1")
    implementation("androidx.compose.ui:ui-tooling-preview:1.12.1")
    implementation("androidx.compose.foundation:foundation:1.12.1")
    implementation("androidx.compose.material3:material3:1.4.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.camera:camera-core:1.5.2")
    implementation("androidx.camera:camera-camera2:1.5.2")
    implementation("androidx.camera:camera-lifecycle:1.5.2")
    implementation("androidx.camera:camera-view:1.5.2")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.vanniktech:android-image-cropper:4.7.0")

    debugImplementation("androidx.compose.ui:ui-tooling:1.12.1")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.12.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.12.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4:1.12.1")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("org.robolectric:robolectric:4.16.1")
}

// Keep regression failures actionable in CI, including the state/semantics dump.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    maxParallelForks = providers.gradleProperty("pharmacy.testForks").orNull?.toInt()?.coerceAtLeast(1) ?: 1
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = true
    }
}
