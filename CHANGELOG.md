# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html)
for the Kotlin API surface (the Rust API is not published).

## [Unreleased]

### Added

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
