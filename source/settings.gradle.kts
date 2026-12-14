plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.9.0"
}

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

// Enable dependency version catalog (auto-discovered from gradle/libs.versions.toml)
dependencyResolutionManagement {
    // Catalog is auto-discovered from gradle/libs.versions.toml
    // Cache dynamic versions and changing modules (deprecated in Gradle 8.14+)
    // cacheDynamicVersionsFor(24, java.util.concurrent.TimeUnit.HOURS)
    // cacheChangingModulesFor(24, java.util.concurrent.TimeUnit.HOURS)
}

rootProject.name = "legacy-launcher"

include(":utils")
include(":bootstrap")
include(":bridge")
include(":common")
include(":dbus-java-transport-junixsocket")
include(":launcher")
// include(":packages:dmg")  // Temporarily disabled due to Gradle 8.14+ incompatibility
// include(":packages:installer")  // Temporarily disabled due to Gradle 8.14+ incompatibility
// include(":packages:portable")  // Temporarily disabled due to Gradle 8.14+ incompatibility
