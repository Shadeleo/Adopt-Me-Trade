pluginManagement { repositories { gradlePluginPortal(); mavenCentral(); google() } }
dependencyResolutionManagement { repositories { mavenCentral(); google() } }
rootProject.name = "adopt-me-values"
include(":core")
include(":desktop")
include(":android")
include(":essai")
