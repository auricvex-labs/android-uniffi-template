# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html)
for the Kotlin API surface (the Rust API is not published).

## [Unreleased]

### Fixed

- `serde_json` 1.0.154 -> 1.0.157 (RUSTSEC-2026-0650, RUSTSEC-2026-0649,
  RUSTSEC-2026-0659) and yanked `serde` / `serde_core` / `serde_derive`
  1.0.229 -> 1.0.230 in `Cargo.lock`; `cargo audit` is clean apart from
  the documented `basic-toml` unmaintained warning (RUSTSEC-2026-0374).

### Changed

- Gradle wrapper 9.9.3 -> 9.9.4.
- Build-tooling pins refreshed: Guava 33.7.2-jre -> 33.8.0-jre and
  Bouncy Castle 1.85 -> 1.87, in the version catalog, the
  `androidLintTool` forces, and the build-logic force (the root,
  library, and sample buildscript classpaths read the catalog).

### Added

- `scripts/check-version-pins.sh`, wired into `just ci` as
  `check-pins`: fails when a duplicated pin (AGP/Kotlin markers,
  Compose BOM, NDK, cargo-ndk, UniFFI, Gradle wrapper, buildtool
  forces and buildscript classpaths) drifts from its canonical home.

- Initial template: Rust core with a UniFFI 0.33.0 proc-macro API
  (`greet`, `Greeting`, `Formality`, `GreetError`, `Greeter`), Android
  library module with a hand-written Kotlin facade, Compose sample app
  with an instrumented test, cargo-ndk + bindgen Gradle tasks,
  rename script, and consolidated CI.

### Changed

- CI consolidated into one workflow (`ci.yml`: Lint, Test, Build)
  replacing the per-stage `check`/`test`/`build` workflows, with
  Gradle and cargo caches written only by `main`. The weekly
  `audit` workflow now also runs OSV-Scanner over the Gradle
  dependency graph (lockfiles generated in-job) alongside
  `cargo audit`, and no longer runs on pull requests.
