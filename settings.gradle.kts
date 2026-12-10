pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // The sherpa-onnx TTS engine is bundled as a local .aar (app/libs/) rather than fetched
        // from Maven, so the exact version the person provided is always used, independent of
        // network access or whether that version is published anywhere.
        flatDir { dirs("app/libs") }
    }
}

rootProject.name = "TarjimPlay"
include(":core", ":app")
