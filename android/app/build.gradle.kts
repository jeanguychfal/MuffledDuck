plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("io.github.takahirom.roborazzi")
}

// CI passes these; local builds fall back to development values.
val versionCodeFromCi = System.getenv("MD_VERSION_CODE")?.toIntOrNull() ?: 1
val versionNameFromCi = System.getenv("MD_VERSION_NAME") ?: "0.1.0-dev"

// Release signing comes from CI secrets. Without them, release builds use the
// debug key so that anyone can still build and run the app locally.
val keystorePath: String? = System.getenv("MD_KEYSTORE_PATH")
val hasReleaseKey = keystorePath != null && file(keystorePath).exists()

// -Pmd.abis=x86_64 builds only the listed ABIs (CI emulator job: half the native build).
val abisFromProperty: List<String>? =
    (findProperty("md.abis") as String?)?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }

// The two Android systems that Robolectric 4.14.1 opens for the JVM tests: theirs (sdk = 34) and the newest that it
// knows (35). Gradle gets them (settings.gradle.kts says where), as Maven Central often refused Robolectric's own
// download in CI. One configuration for each, as one configuration keeps a single version of a library.
val robolectricAndroidJars = listOf("14-robolectric-10818077-i7", "15-robolectric-12650502-i7").map { version ->
    configurations.detachedConfiguration(
        dependencies.create("org.robolectric:android-all-instrumented:$version"),
    ).apply { isTransitive = false }
}
val robolectricAndroid = tasks.register<Sync>("robolectricAndroid") {
    from(robolectricAndroidJars)
    into(layout.buildDirectory.dir("robolectric-android"))
}

android {
    namespace = "com.muffledduck.app"
    compileSdk = 35
    ndkVersion = "27.3.13750724"  // preinstalled on GitHub ubuntu-24.04 runners (no download in CI)

    defaultConfig {
        applicationId = "com.muffledduck.app"
        minSdk = 26
        targetSdk = 35
        versionCode = versionCodeFromCi
        versionName = versionNameFromCi
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            // arm64-v8a: real phones (Galaxy A17). x86_64: the emulator.
            abiFilters += abisFromProperty ?: listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_shared")
            }
        }
    }

    // Shared with the PC app, which has a build of its own (docs/adr/0006).
    sourceSets {
        getByName("main").kotlin.srcDir("../../shared/src/main/kotlin")
        getByName("test").kotlin.srcDir("../../shared/src/testFixtures/kotlin")
        // The test sounds, which the device tests give to the app as another app would.
        getByName("androidTest").assets.srcDir("../../tests/sounds")
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = System.getenv("MD_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("MD_KEY_ALIAS")
                keyPassword = System.getenv("MD_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.5"  // preinstalled on GitHub ubuntu-24.04 runners
        }
    }

    buildFeatures {
        prefab = true  // lets CMake find_package(oboe) from the AAR
        buildConfig = true
        compose = true
    }

    testOptions {
        unitTests {
            // Robolectric (Compose UI and screenshot tests on the JVM) needs the merged resources.
            isIncludeAndroidResources = true
            all {
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                it.dependsOn(robolectricAndroid)
                it.systemProperty("robolectric.offline", "true")
                it.systemProperty("robolectric.dependency.dir", robolectricAndroid.get().destinationDir.path)
                // Always write the Roborazzi screenshots (reviewed as a CI artifact, not compared).
                it.systemProperty("roborazzi.test.record", "true")
                // An output of the tests: without this, results taken from the build cache come without the pictures.
                it.outputs.dir(layout.buildDirectory.dir("outputs/roborazzi")).withPropertyName("screenshots")
            }
        }
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("com.google.oboe:oboe:1.9.3")

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material3:material3-adaptive-navigation-suite")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
    // The empty activity that Compose UI tests host their content in.
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // JVM tests: plain JUnit, plus Robolectric for Compose UI and Roborazzi screenshot tests.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.32.2")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.32.2")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-junit-rule:1.32.2")

    // On-device tests (emulator in CI, or a phone): JNI engine, microphone, app lifecycle.
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
