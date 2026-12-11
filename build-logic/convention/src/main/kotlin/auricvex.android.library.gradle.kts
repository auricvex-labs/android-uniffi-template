import kotlinx.validation.KotlinApiBuildTask
import kotlinx.validation.KotlinApiCompareTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    // AGP 9 has Kotlin built in: never apply org.jetbrains.kotlin.android.
    id("com.android.library")
    // Publishing: vanniktech maven-publish + Dokka. vanniktech creates
    // the ONE release-variant publication (named `maven`) internally,
    // with sources + Javadoc (Dokka) jars; no singleVariant block and
    // no hand-declared MavenPublication. Coordinates and POM live in
    // library/build.gradle.kts.
    id("com.vanniktech.maven.publish")
    id("org.jetbrains.dokka")
    // BCV, applied so the `apiValidation` extension exists (the task
    // types below read its nonPublicMarkers from it). BCV's own
    // apiDump/apiCheck registration never fires under AGP 9: it
    // listens for `kotlin-android`, which AGP 9 blocks (BCV#312, still
    // open in 0.18.2). The tasks below are hand-rolled replacements,
    // named exactly what upstream would register.
    id("org.jetbrains.kotlinx.binary-compatibility-validator")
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

// ---- Binary-compatibility-validator, manual wiring (BCV#312 / AGP 9) ----
// Drive BCV's own task types from the AGP release compile tasks (the
// pattern android-library-template uses on this exact stack: Gradle
// 9.9.x, AGP 9.5.3, BCV 0.18.2, KGP 2.5.0, JDK 17).
//
// The generated UniFFI bindings compile into the same release variant
// as the facade and are public bytecode (UniFFI emits no Kotlin
// `internal` visibility), so `ignoredPackages` below is load-bearing:
// without it the dump would freeze the generated FFI surface — which
// changes with every Rust/UniFFI bump — instead of the hand-written
// facade, which is the actual public API. The package literal is
// renamed together with the rest of the template by scripts/rename.sh.
//
// Rules:
// - NEVER run apiDump and apiCheck in one Gradle invocation: apiCheck
//   reads the committed file with no declared dependency on apiDump,
//   so the two are unordered in a single invocation.
// - If a future BCV/KGP release fixes #312, register("apiCheck") will
//   collide with upstream's own apiCheck ("a task with that name
//   already exists"). That build failure is the signal to delete this
//   hand-rolled block.
val apiFile = layout.projectDirectory.file("api/${project.name}.api")

val apiBuild = tasks.register<KotlinApiBuildTask>("apiBuild") {
    description = "Extracts the public ABI of the facade from the release variant."
    // These `tasks.named` calls must stay inside this configuration
    // action: it runs at task realisation, after AGP created the
    // compile tasks, and `named` fails eagerly otherwise. Compiling
    // the release variant also runs cargo-ndk + bindgen first, via the
    // Variant API source registration in library/build.gradle.kts.
    inputClassesDirs.from(tasks.named("compileReleaseKotlin").map { it.outputs.files })
    inputClassesDirs.from(tasks.named("compileReleaseJavaWithJavac").map { it.outputs.files })
    outputApiFile.set(layout.buildDirectory.file("bcv/${project.name}.api"))
    // The generated bindings are not API (see above). Everything else
    // public in the variant is the facade and belongs in the dump.
    ignoredPackages.add("dev.auricvex.uniffi.internal")
    // `nonPublicMarkers` / `runtimeClasspath` are unset on purpose:
    // BCV reads the former from the root `apiValidation` extension,
    // and the worker's classloader falls back to build-logic's.
}

val apiCheck = tasks.register<KotlinApiCompareTask>("apiCheck") {
    group = "verification"
    description = "Fails if the public ABI differs from the committed api/*.api dump."
    projectApiFile.set(apiFile)
    generatedApiFile.set(apiBuild.flatMap { it.outputApiFile })
}

// `apiDump` is a plain copy task whose output `apiCheck` reads with no
// declared dependency, so the two must never run in a single Gradle
// invocation.
tasks.register<Copy>("apiDump") {
    group = "verification"
    description = "Dumps the public ABI to the committed api/*.api file."
    from(apiBuild)
    into(layout.projectDirectory.dir("api"))
}

tasks.named("check") { dependsOn(apiCheck) }

// Dokka's HTML generator runtime resolves jackson at the version Dokka
// was built against (2.22.2, flagged by Dependabot); force the patched
// line. Build tooling only -- nothing here ships in the AAR. Keep in
// step with buildtool-jackson in the version catalog.
configurations.configureEach {
    resolutionStrategy {
        force(
            "com.fasterxml.jackson.core:jackson-core:2.22.3",
            "com.fasterxml.jackson.core:jackson-databind:2.22.3",
            "com.fasterxml.jackson.dataformat:jackson-dataformat-xml:2.22.3",
            "com.fasterxml.jackson.module:jackson-module-kotlin:2.22.3",
            "com.fasterxml.jackson:jackson-bom:2.22.3",
        )
    }
}
