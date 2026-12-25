pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://dl.frostwire.com/maven") { content { includeGroup("com.frostwire") } }
    }
}
rootProject.name = "AStream"
include(":app")
