// Transitive build-tooling dependencies, pinned to patched versions.
// AGP, the Kotlin plugin and friends pull old versions of these
// libraries onto the buildscript classpath, and Dependabot flags
// them (guava, Bouncy Castle, jose4j, JDOM, Commons Lang,
// HttpClient). Declaring the patched versions here as direct
// buildscript dependencies raises the resolved version by Gradle's
// highest-wins conflict resolution. None of these ships in the AAR.
// Remove a line once the tool that pulls it in ships a fixed version.
buildscript {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    dependencies {
        classpath(libs.buildtool.guava)
        classpath(libs.buildtool.bcprov)
        classpath(libs.buildtool.bcpkix)
        classpath(libs.buildtool.jose4j)
        classpath(libs.buildtool.jdom2)
        classpath(libs.buildtool.commons.lang3)
        classpath(libs.buildtool.httpclient)
        // Dokka's runtime (via the build-logic convention classpath)
        // resolves jackson 2.22.2 (flagged); pin the patched line on
        // every script classpath. Keep in step with buildtool-jackson.
        classpath(libs.buildtool.jackson.core)
        classpath(libs.buildtool.jackson.databind)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.ktlint) apply false
}
