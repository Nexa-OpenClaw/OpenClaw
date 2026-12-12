import org.gradle.api.artifacts.repositories.MavenArtifactRepository

rootProject.name = "instagram"

pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/MorpheApp/registry")
            credentials {
                username = providers.gradleProperty("gpr.user").getOrElse(System.getenv("GITHUB_ACTOR") ?: "")
                password = providers.gradleProperty("gpr.key").getOrElse(System.getenv("GITHUB_TOKEN") ?: "")
            }
        }
        maven { url = uri("https://jitpack.io") }
    }
}

buildscript {
    configurations.all {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.jetbrains.kotlin") useVersion("2.4.21")
            if (requested.group == "org.bouncycastle") useVersion("1.86")
            if (requested.group == "com.google.guava" && requested.name == "guava") useVersion("33.7.2-jre")
            if (requested.group == "org.bitbucket.b_c" && requested.name == "jose4j") useVersion("0.9.7")
            if (requested.group == "org.jdom" && requested.name == "jdom2") useVersion("2.0.6.1")
            if (requested.group == "org.apache.commons" && requested.name == "commons-lang3") useVersion("3.21.0")
        }
    }
}

plugins {
    id("app.morphe.patches") version "2.0.0"
}

settings {
    extensions {
        defaultNamespace = "app.custom.instagram.extension"
        proguardFiles(rootProject.projectDir.resolve("extensions/proguard-rules.pro").toString())
    }
}

include(":patches:stub")
