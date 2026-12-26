pluginManagement {
    repositories {
        google()
        // Same Central mirror as the JVM checks. Gradle stops on 429 before trying later repositories.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Same Central mirror as the JVM checks. Gradle stops on 429 before trying later repositories.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        mavenCentral()
        // JitPack required for:
        //   com.github.InstantWebP2P:tweetnacl-java (ed25519 signing)
        //   com.github.PhilJay:MPAndroidChart       (PnL chart view)
        maven { url = uri("https://jitpack.io") }
    }
}
rootProject.name = "LifecycleBot"
include(":app")
