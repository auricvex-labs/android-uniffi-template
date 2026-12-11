# android-uniffi-template — task runner.
#
# Rust side mirrors rust-library-template: nightly rustfmt only
# (rustfmt.toml uses unstable options stable ignores), clippy levels in
# [workspace.lints] (plain `cargo clippy` is already a gate),
# `missing_docs = "deny"` + `RUSTDOCFLAGS="-D warnings"` make
# `cargo doc` a gate. Android side runs through the Gradle wrapper.
#
# Run `just setup` once after cloning (or after renaming).

nightly := "nightly"
locked := if env_var_or_default("CI", "") != "" { "--locked" } else { "" }

alias c := clippy
alias f := fmt
alias t := test

default:
    @just --list

# Install the toolchains and helpers this template needs.
setup *tools:
    #!/usr/bin/env bash
    set -euo pipefail
    # NB: .android_env overwrites PATH, so source it FIRST, then cargo.
    source "$HOME/.android_env" 2>/dev/null || true
    source "$HOME/.cargo/env" 2>/dev/null || true
    rustup toolchain install {{ nightly }} --profile minimal --component rustfmt
    rustup component add clippy --toolchain {{ nightly }} 2>/dev/null || true
    rustup target add aarch64-linux-android x86_64-linux-android
    cargo install cargo-ndk --version 4.1.2 --locked
    cargo install cargo-deny --locked
    cargo install cargo-audit --locked
    ./scripts/check-prereqs.sh
    echo "Setup done. Run 'just ci' to verify."

# ---- Rust ----

fmt:
    cargo +{{ nightly }} fmt --all

fmt-check:
    cargo +{{ nightly }} fmt --all --check

clippy:
    cargo clippy --workspace --all-targets --all-features {{ locked }}

clippy-fix:
    cargo clippy --workspace --all-targets --all-features --fix --allow-staged --allow-dirty {{ locked }}
    cargo clippy --workspace --all-targets --all-features {{ locked }}

check:
    cargo check --workspace --all-targets --all-features {{ locked }}

build *args:
    cargo build --workspace --all-features {{ locked }} {{ args }}

test *args:
    cargo test --workspace --all-targets --all-features {{ locked }} {{ args }}
    # `--all-targets` does not run doc tests; the doc examples are part
    # of the public API contract and must run too.
    cargo test --workspace --doc --all-features {{ locked }}

doc:
    RUSTDOCFLAGS="-D warnings" cargo doc --workspace --no-deps --all-features {{ locked }}

doc-open:
    RUSTDOCFLAGS="-D warnings" cargo doc --workspace --no-deps --all-features --open {{ locked }}

audit:
    cargo audit

licenses:
    cargo deny check licenses

# ---- Android / UniFFI ----

# Regenerate the Kotlin bindings from the just-built x86_64 .so.
bindings:
    ./gradlew :library:generateUniffiBindings

# Build the AAR and the sample APK.
android-build:
    ./gradlew :library:assembleRelease :sample:assembleDebug

# Lint, detekt, ktlint and the BCV apiCheck gate on the hand-written
# Kotlin facade only (generated bindings are excluded from all four).
android-check:
    ./gradlew :library:lintRelease :sample:lintDebug :library:detekt :sample:detekt :library:ktlintCheck :sample:ktlintCheck :library:apiCheck

# Verify 16 KB page alignment on the release .so files.
check-16k:
    ./scripts/check-16k-alignment.sh library/build/jniLibs/arm64-v8a/libandroid_uniffi_template.so
    ./scripts/check-16k-alignment.sh library/build/jniLibs/x86_64/libandroid_uniffi_template.so

# Guard that duplicated version pins (build-logic markers, NDK,
# cargo-ndk, UniFFI, Gradle wrapper, buildtool forces) match their
# canonical homes; a bump touching only one copy fails here.
check-pins:
    ./scripts/check-version-pins.sh

# ---- Combined ----

ci: check-pins fmt-check clippy test doc android-check android-build check-16k

fix: clippy-fix fmt

clean:
    cargo clean
    ./gradlew clean
    rm -f rustc-ice-*.txt

info:
    @echo "just: $(just --version)"
    @echo "cargo: $(cargo --version)"
    @echo "rustc: $(rustc --version)"
    @echo "cargo-ndk: $(cargo ndk --version)"
    @echo "ndk: $(ls "$ANDROID_HOME/ndk" 2>/dev/null || echo 'not installed')"
    @echo "targets: $(rustup target list --installed 2>/dev/null | tr '\n' ' ')"
