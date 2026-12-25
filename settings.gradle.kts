// Зеркало Google стоит первым: Maven Central отвечает сборкам GitHub «429 Too Many Requests»
pluginManagement { repositories { google(); maven("https://maven-central.storage-download.googleapis.com/maven2/"); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); maven("https://maven-central.storage-download.googleapis.com/maven2/"); mavenCentral() } }
rootProject.name = "alkopoisk"
include(":core", ":catalog", ":app")
