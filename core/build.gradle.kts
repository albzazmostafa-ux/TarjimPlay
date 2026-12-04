plugins {
    `java-library`
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

// Core checks are plain Java (no JUnit dependency needed). Run with: ./gradlew :core:coreTests
val coreTests by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Runs the Android-independent core checks."
    classpath = sourceSets["test"].runtimeClasspath + sourceSets["main"].runtimeClasspath
    mainClass.set("tarjimplay.core.CoreTests")
    dependsOn("testClasses")
}
