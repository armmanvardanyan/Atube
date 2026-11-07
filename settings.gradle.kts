pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral(); maven("https://jitpack.io") } // jitpack: NewPipeExtractor
}
rootProject.name = "atube"
include(":app")
