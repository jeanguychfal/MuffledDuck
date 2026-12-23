// The PC app's own build, apart from the phone's (docs/adr/0006). No wrapper here: android/gradlew -p apps/pc <task>.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
        // -Pmd.noGoogle: for machines where Google's Maven is refused (cloud sessions).
        if (!providers.gradleProperty("md.noGoogle").isPresent) {
            google()
        }
    }
}

rootProject.name = "muffledduck-pc"
