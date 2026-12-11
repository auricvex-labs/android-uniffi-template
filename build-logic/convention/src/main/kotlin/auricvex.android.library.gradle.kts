import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    // AGP 9 has Kotlin built in: never apply org.jetbrains.kotlin.android.
    id("com.android.library")
}

android {
    compileSdk = 37
    // Compose 1.13.1 needs 37.1+; compileSdk is an Int in AGP 9, the
    // minor version is a separate property and is NOT auto-picked.
    compileSdkMinor = 2
    // NDK is pinned HERE and in gradle/libs.versions.toml (ndk),
    // scripts/check-prereqs.sh, scripts/generate-bindings.sh, and the
    // sdkmanager lines of the CI workflows. Move them together.
    ndkVersion = "30.0.16248370"

    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    lint {
        warningsAsErrors = true
        // Version-nag checks: versions are pinned deliberately, and
        // Dependabot already reports newer ones.
        disable += "GradleDependency"
    }
}

// Dependabot flags the same transitive build-tooling deps on the
// androidLintTool classpath, where AGP's lint tooling resolves them at
// old versions. Force the patched versions; lint never ships in the AAR.
configurations.named("androidLintTool") {
    resolutionStrategy {
        force(
            "com.google.guava:guava:33.8.0-jre",
            "org.bouncycastle:bcprov-jdk18on:1.87",
            "org.bouncycastle:bcpkix-jdk18on:1.87",
            "org.bitbucket.b_c:jose4j:0.9.6",
            "org.jdom:jdom2:2.0.6.1",
            "org.apache.commons:commons-lang3:3.18.0",
            "org.apache.httpcomponents:httpclient:4.5.14",
        )
    }
}
