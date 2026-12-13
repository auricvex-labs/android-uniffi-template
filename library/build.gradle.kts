import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import java.io.File
import javax.inject.Inject

// Transitive build-tooling dependencies, pinned to patched versions.
// Same pins as the root build.gradle.kts buildscript block — a
// subproject's buildscript classpath does NOT inherit the root
// script's, so each script that applies plugins needs its own copy.
// AGP, the Kotlin plugin and friends pull old versions of these
// libraries onto the script classpath, and Dependabot flags them.
// None of these ships in the AAR. Keep in step with the root block.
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
        // Dokka's runtime resolves jackson 2.22.2 (flagged); pin the
        // patched line on this script classpath too. The same force
        // lives in the library convention plugin (Dokka configurations)
        // and in build-logic. Keep in step with buildtool-jackson.
        classpath(libs.buildtool.jackson.core)
        classpath(libs.buildtool.jackson.databind)
    }
}

plugins {
    // The library convention plugin applies com.android.library,
    // vanniktech maven-publish, Dokka and BCV (see
    // build-logic/convention/src/main/kotlin/auricvex.android.library.gradle.kts).
    id("auricvex.android.library")
    alias(libs.plugins.detekt)
    alias(libs.plugins.ktlint)
}

android {
    namespace = "dev.auricvex.uniffi"
}

// Publishing: vanniktech gradle-maven-publish 0.37.0 + Dokka 2.3.0.
// vanniktech creates the ONE release-variant publication (named
// `maven`) internally — AAR (with both ABIs' .so) + sources jar +
// Javadoc jar (real Dokka HTML) + POM + .module. There is deliberately
// no `maven-publish` plugin, no singleVariant block and no
// afterEvaluate hand-declared MavenPublication here: AGP 9.5.3's
// singleVariant creates NO MavenPublication by itself, so the old
// hand-rolled block was the only publication; keeping it alongside
// vanniktech would publish the same artifacts twice under two
// publications. The hand-rolled pattern is the documented fallback if
// vanniktech ever fights a future AGP (see AGENTS.md §7).
// Coordinates mirror the template identity: groupId is the Kotlin
// package, artifactId the kebab-case name (both renamed by
// scripts/rename.sh). The version here is the canonical release
// version; the workspace version in the root Cargo.toml must match it
// — release.yml fails if tag, coordinates() and Cargo.toml disagree.
mavenPublishing {
    coordinates("dev.auricvex.uniffi", "android-uniffi-template", "0.1.0")
    pom {
        name = "Android Uniffi Template"
        description = "An Android library template with a Rust core exposed to Kotlin " +
            "via Mozilla UniFFI (MPL-2.0), shipped as an AAR with native libraries " +
            "for arm64-v8a and x86_64."
        inceptionYear = "2026"
        url = "https://github.com/auricvex-labs/android-uniffi-template"
        licenses {
            license {
                name = "The Apache License, Version 2.0"
                url = "https://www.apache.org/licenses/LICENSE-2.0.txt"
                distribution = "repo"
            }
            license {
                name = "The MIT License"
                url = "https://opensource.org/licenses/MIT"
                distribution = "repo"
            }
        }
        developers {
            developer {
                id = "auricvex"
                name = "Ade M Ramdani"
                url = "https://github.com/auricvex"
            }
        }
        scm {
            url = "https://github.com/auricvex-labs/android-uniffi-template"
            connection = "scm:git:git://github.com/auricvex-labs/android-uniffi-template.git"
            developerConnection = "scm:git:ssh://git@github.com/auricvex-labs/android-uniffi-template.git"
        }
    }
    // Manual release: the deployment sits in the Central Portal until
    // it is published there by hand -- nothing auto-releases. The
    // Release workflow supplies credentials from repository secrets;
    // see RELEASING.md. Signing only when a key is present, so local
    // publishToMavenLocal stays unsigned and credential-free.
    publishToMavenCentral()
    if (providers.gradleProperty("signingInMemoryKey").isPresent) {
        signAllPublications()
    }
}

// Dokka documents the hand-written facade only. The generated UniFFI
// bindings are public bytecode in an `.internal` package (UniFFI emits
// no internal visibility), so without this they would leak into the
// published Javadoc jar as if they were API. The BCV gate excludes the
// same package (see the library convention plugin).
dokka {
    dokkaSourceSets.configureEach {
        perPackageOption {
            matchingRegex.set("dev\\.auricvex\\.uniffi\\.internal.*")
            suppress.set(true)
        }
    }
}

dependencies {
    // The @aar form is required: the JNA AAR ships the native lib JNA
    // itself needs for each ABI.
    implementation(libs.jna) {
        artifact {
            type = "aar"
            extension = "aar"
        }
    }
}

// detekt and ktlint are applied per-module, never from a convention
// plugin or the root build file: either breaks configuration with
// NoClassDefFoundError for Kotlin Gradle plugin classes.
detekt {
    config.setFrom(files("../config/detekt/detekt.yml"))
    buildUponDefaultConfig = true
}

// ktlint 1.5.0 still bundles logback 1.3.14, which Dependabot flags
// (8 alerts). Force the patched line; ktlint 1.5 runs on slf4j 2.x,
// which logback 1.5.x requires.
configurations.named("ktlint") {
    resolutionStrategy {
        force("ch.qos.logback:logback-classic:1.5.34", "ch.qos.logback:logback-core:1.5.34")
    }
}

ktlint {
    android.set(true)
    filter {
        exclude("**/generated/**")
    }
}

/**
 * Builds the Rust core for Android with cargo-ndk.
 *
 * The .so files land in `build/jniLibs/<abi>/` and are registered with
 * AGP through the Variant API (see below). They must NOT go into
 * `src/main/jniLibs`: a task output inside a source directory makes
 * Gradle fail validation with implicit-dependency errors, because the
 * AGP merge tasks also read that directory.
 * The build is deliberately unstripped:
 * UniFFI library-mode generation reads its interface metadata out of
 * the .so, and stripping removes it ("No UniFFI metadata found").
 */
abstract class CargoNdkBuildTask : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    // Plain String, NOT an @InputDirectory: the repo root contains
    // every other task's outputs, and declaring it as a file input
    // makes Gradle fail validation with implicit-dependency errors.
    // Trade-off: an absolute-path @Input is never build-cache
    // relocatable. Accepted: the value is only a working directory,
    // and the real inputs (crate dir, Cargo.toml, Cargo.lock) are
    // declared below.
    @get:Input
    abstract val rootDir: Property<String>

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val rustCrateDir: DirectoryProperty

    // The workspace manifests: bumping UniFFI or any other dependency
    // in the root Cargo.toml / Cargo.lock must invalidate the build,
    // or the AAR could ship a stale .so.
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val workspaceCargoToml: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val cargoLock: RegularFileProperty

    @get:Input
    abstract val abis: ListProperty<String>

    @get:Input
    abstract val apiLevel: Property<Int>

    @get:Input
    abstract val ndkVersion: Property<String>

    @get:OutputDirectory
    abstract val jniLibsDir: DirectoryProperty

    // Where cargo lives. Prefer an explicit CARGO_HOME, then the rustup
    // default, then whatever is on PATH (distro cargo, custom
    // CARGO_HOME). Consulted only at execution time.
    private fun cargoBinary(): String {
        val candidates =
            listOfNotNull(
                System.getenv("CARGO_HOME")?.let { "$it/bin/cargo" },
                "${System.getProperty("user.home")}/.cargo/bin/cargo",
            )
        return candidates.firstOrNull { File(it).exists() } ?: "cargo"
    }

    @TaskAction
    fun build() {
        val home = System.getProperty("user.home")
        val androidHome = System.getenv("ANDROID_HOME") ?: "$home/Android/Sdk"
        val args = mutableListOf(cargoBinary(), "ndk")
        abis.get().forEach { abi -> args += listOf("-t", abi) }
        args +=
            listOf(
                "-P",
                apiLevel.get().toString(),
                "-o",
                jniLibsDir.get().asFile.absolutePath,
                "build",
                "-p",
                "android-uniffi-template",
                "--release",
                "--locked",
            )
        execOperations.exec {
            workingDir(rootDir.get())
            environment(
                mapOf(
                    "ANDROID_HOME" to androidHome,
                    "ANDROID_NDK_HOME" to "$androidHome/ndk/${ndkVersion.get()}",
                    "PATH" to "$home/.cargo/bin:${System.getenv("PATH")}",
                    // Belt and braces: the bindgen input must be unstripped.
                    "CARGO_PROFILE_RELEASE_STRIP" to "false",
                ),
            )
            commandLine(args)
        }
    }
}

/**
 * Generates the Kotlin bindings from the just-built x86_64 .so, in
 * library mode: the metadata is read straight out of the compiled
 * artifact, so the bindings can never describe a different version of
 * the Rust than the one being packaged. The x86_64 build is enough for
 * generation — the metadata is ABI-independent.
 */
abstract class GenerateUniffiBindingsTask : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    // Plain String, NOT an @InputDirectory: the repo root contains
    // every other task's outputs, and declaring it as a file input
    // makes Gradle fail validation with implicit-dependency errors.
    // Trade-off: an absolute-path @Input is never build-cache
    // relocatable. Accepted: the value is only a working directory.
    @get:Input
    abstract val rootDir: Property<String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val inputSo: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val uniffiToml: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    // Where cargo lives. Prefer an explicit CARGO_HOME, then the rustup
    // default, then whatever is on PATH (distro cargo, custom
    // CARGO_HOME). Consulted only at execution time.
    private fun cargoBinary(): String {
        val candidates =
            listOfNotNull(
                System.getenv("CARGO_HOME")?.let { "$it/bin/cargo" },
                "${System.getProperty("user.home")}/.cargo/bin/cargo",
            )
        return candidates.firstOrNull { File(it).exists() } ?: "cargo"
    }

    @TaskAction
    fun generate() {
        val home = System.getProperty("user.home")
        execOperations.exec {
            workingDir(rootDir.get())
            environment("PATH", "$home/.cargo/bin:${System.getenv("PATH")}")
            commandLine(
                cargoBinary(),
                "run",
                "--release",
                "--locked",
                "-p",
                "android-uniffi-template",
                "--bin",
                "uniffi-bindgen",
                "--",
                "generate",
                "--library",
                inputSo.get().asFile.absolutePath,
                "--language",
                "kotlin",
                // NOTE: do NOT pass --config here. In UniFFI 0.33
                // --config expects a global config file; the per-crate
                // uniffi.toml is read automatically in library mode.
                "--no-format",
                "--out-dir",
                outputDir.get().asFile.absolutePath,
            )
        }
    }
}

val cargoNdkBuild =
    tasks.register<CargoNdkBuildTask>("cargoNdkBuild") {
        rootDir.set(
            layout.projectDirectory
                .dir("..")
                .asFile.absolutePath,
        )
        rustCrateDir.set(layout.projectDirectory.dir("../rust/android-uniffi-template"))
        workspaceCargoToml.set(layout.projectDirectory.file("../Cargo.toml"))
        cargoLock.set(layout.projectDirectory.file("../Cargo.lock"))
        // v1 ships arm64-v8a + x86_64 (phones + emulator). Add armeabi-v7a
        // and x86 here to ship 32-bit as well; see README.md.
        abis.set(listOf("arm64-v8a", "x86_64"))
        apiLevel.set(24)
        ndkVersion.set(libs.versions.ndk.get())
        jniLibsDir.set(layout.buildDirectory.dir("jniLibs"))
    }

val generateUniffiBindings =
    tasks.register<GenerateUniffiBindingsTask>("generateUniffiBindings") {
        rootDir.set(
            layout.projectDirectory
                .dir("..")
                .asFile.absolutePath,
        )
        inputSo.set(cargoNdkBuild.flatMap { it.jniLibsDir.file("x86_64/libandroid_uniffi_template.so") })
        uniffiToml.set(layout.projectDirectory.file("../rust/android-uniffi-template/uniffi.toml"))
        outputDir.set(layout.buildDirectory.dir("generated/uniffi"))
        dependsOn(cargoNdkBuild)
    }

// AGP 9 rejects a Provider in sourceSets.srcDir: generated code must be
// registered through the Variant API instead. This also carries the
// task dependency into the Kotlin compile tasks automatically, so no
// explicit preBuild wiring is needed.
androidComponents {
    onVariants { variant ->
        variant.sources.kotlin!!.addGeneratedSourceDirectory(
            generateUniffiBindings,
            GenerateUniffiBindingsTask::outputDir,
        )
        variant.sources.jniLibs!!.addGeneratedSourceDirectory(
            cargoNdkBuild,
            CargoNdkBuildTask::jniLibsDir,
        )
    }
}
