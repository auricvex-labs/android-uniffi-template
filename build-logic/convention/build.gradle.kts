plugins {
    `kotlin-dsl`
}

dependencies {
    // Plugin markers are pinned HERE, not in the version catalog:
    // Dependabot PRs that touch only libs.versions.toml do not change
    // the effective AGP / Compose versions. Move the AGP marker and
    // libs.versions.toml [versions] agp together.
    implementation("com.android.application:com.android.application.gradle.plugin:9.5.3")
    implementation("com.android.library:com.android.library.gradle.plugin:9.5.3")
    implementation("org.jetbrains.kotlin.plugin.compose:org.jetbrains.kotlin.plugin.compose.gradle.plugin:2.5.0")
}

// The AGP/Kotlin plugin markers above pull old versions of these
// libraries into this project's own dependency tree, and GitHub's
// dependency graph captures it — that is where the remaining
// Dependabot alerts come from (the main build's pins do not reach
// here). Force the patched versions on every configuration.
// Keep in step with the pins in the root build.gradle.kts.
configurations.configureEach {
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
