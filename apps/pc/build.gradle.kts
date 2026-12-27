import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    // Kotlin and Compose are raised together with android/build.gradle.kts.
    id("org.jetbrains.kotlin.jvm") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
    id("org.jetbrains.compose") version "1.7.3"
}

// -Pmd.noGoogle compiles and runs the tests that draw nothing without Google's Maven. It cannot package.
val noGoogle: Boolean = providers.gradleProperty("md.noGoogle").isPresent

// CMake puts muffledduck_jni in build/native/<system>/, as the packaging wants it (apps/pc/native/CMakeLists.txt).
val nativeLibraries = layout.buildDirectory.dir("native")
val nativePlatform = if (System.getProperty("os.name").startsWith("Windows")) "windows-x64" else "linux-x64"

// The bytecode of the phone; CI builds and ships with Java 21.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    // Shared with the phone, which has a build of its own (docs/adr/0006).
    sourceSets {
        named("main") {
            kotlin.srcDir("../../shared/src/main/kotlin")
        }
        named("test") {
            kotlin.srcDir("../../shared/src/testFixtures/kotlin")
        }
    }
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.foundation)
    implementation(compose.material3)
    implementation("org.jetbrains.compose.material3:material3-adaptive-navigation-suite:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.compose.ui:ui-test-junit4:1.7.3")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}

// The tests load the real library: build it first. It becomes compose.application.resources.dir in the packaged app.
tasks.withType<Test>().configureEach {
    val folder = nativeLibraries.get().dir(nativePlatform).asFile
    inputs.files(fileTree(folder)).withPropertyName("nativeLibrary").withPathSensitivity(PathSensitivity.NAME_ONLY)
    systemProperty("md.native.dir", folder.absolutePath)
    // Without a locale, as in a bare container, Java on Linux cannot name a file with an accent.
    environment("LC_ALL", "C.UTF-8")
    // The screen tests print their pictures: CI artifacts cannot be read where the app is developed (ADR 0006).
    testLogging.showStandardStreams = true
    // A test that ends Java, as closing the app does, ends all the tests after it, and Gradle can call that a success.
    if (System.getenv("CI") == "true") {
        doLast {
            val ran = reports.junitXml.outputLocation.get().asFile.list().orEmpty().toSet()
            val classes = candidateClassFiles.files.filter { it.name.endsWith("Test.class") }.map { it.nameWithoutExtension }
            val missing = classes.filter { name -> ran.none { it.endsWith(".$name.xml") } }
            if (classes.isEmpty() || missing.isNotEmpty()) {
                throw GradleException("Test classes that did not run: $missing of ${classes.size}")
            }
            logger.lifecycle("All ${classes.size} test classes ran")
        }
    }
}

// CI shares the tests between four machines: -Pmd.tests=tracks for the screens of the tracks window, -Pmd.tests=ui for the
// other screens, -Pmd.tests=app for the whole app and the projects, -Pmd.tests=others for the rest. Without it, all.
val screenTests = "**/ui/**"
val tracksScreenTests = "**/ui/Track*"
val wholeAppTests = listOf("**/pc/**", "**/projects/**")
when (val tests = providers.gradleProperty("md.tests").orNull) {
    null -> Unit
    "tracks" -> tasks.withType<Test>().configureEach { include(tracksScreenTests) }
    "ui" -> tasks.withType<Test>().configureEach {
        include(screenTests)
        exclude(tracksScreenTests)
    }
    "app" -> tasks.withType<Test>().configureEach { include(wholeAppTests) }
    "others" -> tasks.withType<Test>().configureEach { exclude(listOf(screenTests) + wholeAppTests) }
    else -> throw GradleException("md.tests is tracks, ui, app or others, not $tests")
}

// CI passes the version of the release; jpackage wants three numbers.
val appVersion: String = System.getenv("MD_VERSION_NAME") ?: "0.1.0"

compose.desktop {
    application {
        mainClass = "com.muffledduck.app.pc.MainKt"
        // Shown in Settings > About.
        jvmArgs += "-Dmd.version=$appVersion"
        nativeDistributions {
            packageName = "MuffledDuck"
            appResourcesRootDir.set(nativeLibraries)
            packageVersion = appVersion
            windows {
                // The phone's launcher icon.
                iconFile.set(project.file("icon.ico"))
            }
        }
    }
}

if (noGoogle) {
    configurations.configureEach {
        exclude(group = "androidx.annotation")
        exclude(group = "androidx.arch.core")
        exclude(group = "androidx.collection")
        exclude(group = "androidx.lifecycle")
    }
    // The screen tests draw, which needs the excluded libraries.
    tasks.withType<Test>().configureEach {
        exclude("**/ui/**", "**/pc/PcWindowTest*")
    }
    tasks.matching { it.name.startsWith("package") || it.name.endsWith("Distributable") }.configureEach {
        doFirst {
            throw GradleException("The app cannot be packaged with -Pmd.noGoogle: libraries are missing.")
        }
    }
}
