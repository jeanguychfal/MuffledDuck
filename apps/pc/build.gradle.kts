import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    // Kotlin and Compose are raised together with android/build.gradle.kts.
    id("org.jetbrains.kotlin.jvm") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
    id("org.jetbrains.compose") version "1.7.3"
}

// -Pmd.noGoogle compiles and runs the tests that draw nothing without Google's Maven. It cannot package.
val noGoogle: Boolean = providers.gradleProperty("md.noGoogle").isPresent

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
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}

compose.desktop {
    application {
        mainClass = "spike.MainKt"
        nativeDistributions {
            packageName = "MuffledDuck"
            // CI passes the version of the release; jpackage wants three numbers.
            packageVersion = System.getenv("MD_VERSION_NAME") ?: "0.1.0"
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
        exclude("**/ui/**")
    }
    tasks.matching { it.name.startsWith("package") || it.name.endsWith("Distributable") }.configureEach {
        doFirst {
            throw GradleException("The app cannot be packaged with -Pmd.noGoogle: libraries are missing.")
        }
    }
}
