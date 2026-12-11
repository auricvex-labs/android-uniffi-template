#!/usr/bin/env bash
# Guard: several effective version pins are duplicated as literals
# outside their canonical home, because the places that consume them
# cannot read the catalog / Cargo.toml (build-logic plugin markers,
# androidLintTool and build-logic resolution forces, sdkmanager lines
# in CI, host-tool install lines, and the docs). A bump that touches
# only one copy silently drifts -- this script fails on mismatch.
# Run by `just ci` (check-pins). Move every copy together.
set -euo pipefail

cd "$(dirname "$0")/.."

toml_version() {
    # Only the [versions] line has a quoted value; the [plugins] /
    # [libraries] entries share the key (`agp = { id = ... }`) and
    # must not match, or the version comes back multi-line and grep -F
    # treats the extra line as an alternate pattern, masking a real
    # mismatch.
    grep -E "^$1 = \"" gradle/libs.versions.toml | head -n 1 | sed -E 's/^[^"]*"([^"]+)".*$/\1/' || true
}

fail=0
# check <label> <canonical-version> <file> <literal-prefix>...
# Each literal prefix + version must appear verbatim in the file.
check() {
    local label="$1" version="$2" file="$3"; shift 3
    if [ -z "$version" ]; then
        echo "MISMATCH: $label canonical version could not be read (empty); cannot verify $file" >&2
        fail=1
        return
    fi
    if [ ! -f "$file" ]; then
        echo "MISMATCH: $label $version cannot be verified: $file does not exist" >&2
        fail=1
        return
    fi
    local missing=()
    for literal in "$@"; do
        grep -Fq "${literal}${version}" "$file" || missing+=("$literal$version")
    done
    if [ "${#missing[@]}" -eq 0 ]; then
        echo "OK: $label $version ($file)"
    else
        echo "MISMATCH: $label is $version canonically but not pinned as such in $file (missing: ${missing[*]})" >&2
        fail=1
    fi
}

BL=build-logic/convention/build.gradle.kts
LIB_CONV=build-logic/convention/src/main/kotlin/auricvex.android.library.gradle.kts
APP_CONV=build-logic/convention/src/main/kotlin/auricvex.android.application.gradle.kts

# AGP / Kotlin: catalog [versions] mirrors the effective plugin
# markers pinned as literals in build-logic. A Dependabot PR that
# bumps only the catalog changes nothing.
check "agp" "$(toml_version agp)" "$BL" \
    "com.android.application:com.android.application.gradle.plugin:" \
    "com.android.library:com.android.library.gradle.plugin:" \
    "com.android.tools.build:gradle:"
check "agp" "$(toml_version agp)" README.md "AGP (\`"
check "agp" "$(toml_version agp)" AGENTS.md "AGP "
check "kotlin" "$(toml_version kotlin)" "$BL" \
    "org.jetbrains.kotlin.plugin.compose:org.jetbrains.kotlin.plugin.compose.gradle.plugin:" \
    "org.jetbrains.kotlin:kotlin-gradle-plugin:" \
    "org.jetbrains.kotlin:kotlin-metadata-jvm:"
# The catalog kotlin-metadata-jvm mirror must track kotlin too.
check "kotlin-metadata-jvm" "$(toml_version kotlin)" gradle/libs.versions.toml \
    'kotlin-metadata-jvm = "'

# Compose BOM: pinned only in the application convention plugin;
# README mirrors it. (No catalog entry on purpose.)
bom_version=$(grep -Eo 'androidx\.compose:compose-bom:[0-9][^"]*' "$APP_CONV" | head -n 1 | cut -d: -f3 || true)
check "compose-bom" "$bom_version" README.md "(\`"

# NDK: catalog [versions] ndk vs the library convention plugin, the
# host scripts, the sdkmanager lines in CI, and README.
ndk_version=$(toml_version ndk)
check "ndk" "$ndk_version" "$LIB_CONV" 'ndkVersion = "'
check "ndk" "$ndk_version" scripts/check-prereqs.sh \
    "ndk/" "NDK " "ndk;"
check "ndk" "$ndk_version" scripts/generate-bindings.sh "ndk/"
for wf in .github/workflows/ci.yml .github/workflows/audit.yml .github/workflows/release.yml; do
    check "ndk" "$ndk_version" "$wf" '"ndk;'
done
check "ndk" "$ndk_version" README.md "(\`"
check "ndk" "$ndk_version" AGENTS.md "(\`"

# cargo-ndk: justfile setup is canonical; CI install lines, the
# prereqs hint, and the docs mirror it.
cargo_ndk_version=$(grep -Eo 'cargo install cargo-ndk --version [0-9][^ ]*' justfile | head -n 1 | awk '{print $NF}' || true)
for wf in .github/workflows/ci.yml .github/workflows/release.yml; do
    check "cargo-ndk" "$cargo_ndk_version" "$wf" "cargo install cargo-ndk --version "
done
check "cargo-ndk" "$cargo_ndk_version" scripts/check-prereqs.sh \
    "cargo install cargo-ndk --version "
check "cargo-ndk" "$cargo_ndk_version" README.md '`cargo-ndk` '
check "cargo-ndk" "$cargo_ndk_version" AGENTS.md '`cargo-ndk` '

# UniFFI: workspace Cargo.toml exact pin is canonical; README and
# AGENTS mirror it. Runtime and bindgen must be the same release.
uniffi_version=$(grep -E '^uniffi = ' Cargo.toml | head -n 1 | sed -E 's/.*version = "=([^"]+)".*/\1/' || true)
check "uniffi" "$uniffi_version" README.md "(\`="
check "uniffi" "$uniffi_version" AGENTS.md "(\`="

# Gradle wrapper: gradle-wrapper.properties is canonical; AGENTS
# mirrors it. (README names no Gradle version.)
gradle_version=$(grep -Eo 'gradle-[0-9][^-]*-bin' gradle/wrapper/gradle-wrapper.properties | head -n 1 | sed -E 's/^gradle-//; s/-bin$//' || true)
check "gradle" "$gradle_version" AGENTS.md "Gradle "

# Patched transitive build-tooling deps: catalog buildtool-* versions
# vs the literal forces in build-logic and on androidLintTool in both
# convention plugins. The root / library / sample buildscript
# classpaths read the catalog, so guard that every pin is actually
# declared in each of the three (a subproject buildscript classpath
# does not inherit the root one; a missing line reopens the alert).
for file in "$BL" "$LIB_CONV" "$APP_CONV"; do
    check "buildtool-guava" "$(toml_version buildtool-guava)" "$file" \
        "com.google.guava:guava:"
    check "buildtool-bouncycastle" "$(toml_version buildtool-bouncycastle)" "$file" \
        "org.bouncycastle:bcprov-jdk18on:" "org.bouncycastle:bcpkix-jdk18on:"
    check "buildtool-jose4j" "$(toml_version buildtool-jose4j)" "$file" \
        "org.bitbucket.b_c:jose4j:"
    check "buildtool-jdom2" "$(toml_version buildtool-jdom2)" "$file" \
        "org.jdom:jdom2:"
    check "buildtool-commons-lang3" "$(toml_version buildtool-commons-lang3)" "$file" \
        "org.apache.commons:commons-lang3:"
    check "buildtool-httpclient" "$(toml_version buildtool-httpclient)" "$file" \
        "org.apache.httpcomponents:httpclient:"
done
# check_present <label> <file> <literal>...
# Each literal must appear verbatim in the file.
check_present() {
    local label="$1" file="$2"; shift 2
    if [ ! -f "$file" ]; then
        echo "MISMATCH: $label cannot be verified: $file does not exist" >&2
        fail=1
        return
    fi
    local missing=()
    for literal in "$@"; do
        grep -Fq "$literal" "$file" || missing+=("$literal")
    done
    if [ "${#missing[@]}" -eq 0 ]; then
        echo "OK: $label ($file)"
    else
        echo "MISMATCH: $label missing from $file: ${missing[*]}" >&2
        fail=1
    fi
}
for file in build.gradle.kts library/build.gradle.kts sample/build.gradle.kts; do
    check_present "buildscript-classpath jackson pins" "$file" \
        "classpath(libs.buildtool.jackson.core)" \
        "classpath(libs.buildtool.jackson.databind)"
done
for file in build.gradle.kts library/build.gradle.kts sample/build.gradle.kts; do
    check_present "buildscript-classpath buildtool pins" "$file" \
        "classpath(libs.buildtool.guava)" \
        "classpath(libs.buildtool.bcprov)" \
        "classpath(libs.buildtool.bcpkix)" \
        "classpath(libs.buildtool.jose4j)" \
        "classpath(libs.buildtool.jdom2)" \
        "classpath(libs.buildtool.commons.lang3)" \
        "classpath(libs.buildtool.httpclient)"
done


# Publishing: vanniktech / Dokka / BCV plugin markers and the BCV ABI
# worker runtime (kotlin-metadata-jvm, ASM) are literals in build-logic;
# the catalog [versions] entries mirror them for Dependabot surface.
# Jackson is forced in build-logic and in the library convention plugin
# (Dokka runtime) and read from the catalog on the library buildscript
# classpath. Move every copy together.
check "vanniktech" "$(toml_version vanniktech)" "$BL" \
    "com.vanniktech.maven.publish:com.vanniktech.maven.publish.gradle.plugin:"
check "dokka" "$(toml_version dokka)" "$BL" \
    "org.jetbrains.dokka:org.jetbrains.dokka.gradle.plugin:"
check "bcv" "$(toml_version bcv)" "$BL" \
    "org.jetbrains.kotlinx:binary-compatibility-validator:"
check "asm" "$(toml_version asm)" "$BL" \
    "org.ow2.asm:asm:" "org.ow2.asm:asm-tree:"
for file in "$BL" "$LIB_CONV"; do
    check "buildtool-jackson" "$(toml_version buildtool-jackson)" "$file" \
        "com.fasterxml.jackson.core:jackson-core:" \
        "com.fasterxml.jackson.core:jackson-databind:" \
        "com.fasterxml.jackson.dataformat:jackson-dataformat-xml:" \
        "com.fasterxml.jackson.module:jackson-module-kotlin:" \
        "com.fasterxml.jackson:jackson-bom:"
done

exit "$fail"
