plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// CI passes these; local builds fall back to development values.
val versionCodeFromCi = System.getenv("MD_VERSION_CODE")?.toIntOrNull() ?: 1
val versionNameFromCi = System.getenv("MD_VERSION_NAME") ?: "0.1.0-dev"

// Release signing comes from CI secrets. Without them, release builds use the
// debug key so that anyone can still build and run the app locally.
val keystorePath: String? = System.getenv("MD_KEYSTORE_PATH")
val hasReleaseKey = keystorePath != null && file(keystorePath).exists()

android {
    namespace = "com.muffledduck.app"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "com.muffledduck.app"
        minSdk = 26
        targetSdk = 35
        versionCode = versionCodeFromCi
        versionName = versionNameFromCi

        ndk {
            // arm64-v8a: real phones (Galaxy A17). x86_64: the emulator.
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_shared")
            }
        }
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
            version = "3.22.1"
        }
    }

    buildFeatures {
        prefab = true  // lets CMake find_package(oboe) from the AAR
        buildConfig = true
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
    testImplementation("junit:junit:4.13.2")
}
