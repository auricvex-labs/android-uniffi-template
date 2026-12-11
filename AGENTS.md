# AGENTS.md

Operating notes for this template. The template itself is the product;
these notes explain the rules it is built on, so a rename keeps them.

## Non-negotiables

1. **Plan before code, verify before done.** Nothing is done until
   `just ci` passes: fmt, clippy, tests (unit, integration, doc),
   doc, lint, detekt, ktlint, assemble, 16K check.
2. **The Rust API is the source of truth.** The Kotlin bindings are
   generated from it; the facade adapts them. Never hand-edit
   generated Kotlin, never commit it, never commit a `.so`.
3. **No panics across the FFI boundary.** Rust failures are typed
   `GreetError` variants; Kotlin failures are typed `GreetError`
   subclasses. No `unwrap` / `expect` / `panic!` in production Rust.
4. **Small, reviewable, reversible.** Small diffs, clear naming, no
   file over 350 code lines without a reason.
5. **No secrets in the repo.** Signing and publishing credentials live
   in CI secrets, never in a file.

## 1. Toolchain

- Rust 1.100.1 pinned in `rust-toolchain.toml`; nightly rustfmt only
  (`rustfmt.toml` uses unstable options stable ignores).
- JDK 17, AGP 9.5.3, Gradle 9.9.4, NDK r30 LTS (`30.0.16248370`),
  `cargo-ndk` 4.1.2, targets `aarch64-linux-android` +
  `x86_64-linux-android`, vanniktech maven-publish 0.37.0, Dokka
  2.3.0, BCV 0.18.2.
- AGP 9 has Kotlin built in: never apply
  `org.jetbrains.kotlin.android`. AGP markers and the Compose BOM are
  pinned in `build-logic/convention/build.gradle.kts`, not in the
  version catalog — Dependabot PRs touching only
  `libs.versions.toml` do not change their effective versions.
- `compileSdk` is an `Int` in AGP 9; the minor version is a separate
  property (`compileSdkMinor = 2`, required by Compose 1.13.1).
- detekt / ktlint are applied per-module in each module's
  `build.gradle.kts`, never from a convention plugin or the root build
  file (either breaks configuration with `NoClassDefFoundError`).
  They run on hand-written Kotlin only; generated code lives under
  `build/` and is excluded.

## 2. Rust side

- Workspace, edition 2024, resolver 3, one member:
  `rust/android-uniffi-template`. `Cargo.lock` is committed
  deliberately, so CI and Dependabot resolve identically.
- `lib.rs` is a facade; one module per feature; typed errors in
  `error.rs` (thiserror 2). The crate is a `cdylib` (the `.so`) plus
  a `lib` (host tests and the bindgen binary can link it).
- `publish = false`: the cdylib is shipped inside an AAR, not on
  crates.io. Never flip this to "fix" a publish problem.
- Workspace lints deny `unwrap_used` / `expect_used` / `panic` /
  `print_*` / `todo` / `unimplemented` / `indexing_slicing`, pedantic
  clippy, and `missing_docs`. `unsafe_code` is `forbid` at the
  workspace level; the UniFFI crate does not override it — the
  scaffolding's `unsafe` lives in macro expansions, not in
  hand-written code. If a future UniFFI version trips `forbid` on
  hand-written code, allow it on the smallest possible item with a
  comment, never crate-wide.
- UniFFI rules, learned the hard way:
  - Pin `uniffi` exactly (`=0.33.0`); runtime and bindgen must match.
  - Proc-macros only (`#[uniffi::export]`), library-mode generation
    from the just-built `.so`. No UDL, no `build.rs`.
  - Never set `[profile.release] strip = true`: stripping removes
    the metadata bindgen reads ("No UniFFI metadata found").
  - FFI payloads use fixed-width integers only: UniFFI has no
    mapping for `usize` (or `isize`).
  - `uniffi.toml` needs `package_name` explicit (0.33 defaults the
    module name to the library name otherwise) and
    `java_8_compatible = true` while `minSdk` is below 28.
  - The experimental JNI bindgen (`uniffi-bindgen-kotlin-jni`) is
    not used in v1; watch it for a later version.
- `deny.toml` allows MPL-2.0 for one reason only: `uniffi` is
  MPL-2.0. `audit.toml` ignores `RUSTSEC-2026-0374` (`basic-toml`
  unmaintained, transitive via `uniffi_bindgen`): no fixed upgrade
  exists, so it is documented, not hidden. Re-check both on every
  UniFFI bump.

## 3. Kotlin side

- The generated bindings live in `dev.auricvex.uniffi.internal`
  and are an implementation detail. The public API is the
  hand-written facade in `dev.auricvex.uniffi`, which converts
  generated types to facade-owned types. When the Rust API changes,
  change the facade — the generated file is rewritten on every build.
- Generated sources are registered through the Variant API
  (`androidComponents.onVariants { variant.sources.kotlin!!.
  addGeneratedSourceDirectory(...) }`). AGP 9 rejects a Provider in
  `sourceSets.srcDir`; do not reintroduce that pattern.
- The Gradle tasks use abstract `DefaultTask` classes with injected
  `ExecOperations` (`project.exec` was removed in Gradle 9), declared
  inputs/outputs, and no `project` access at execution time (the
  build runs with the configuration cache enabled).
- JNA is `libs.jna` (`net.java.dev.jna:jna:5.19.1`) with the `@aar`
  artifact — the AAR ships the native lib JNA needs per ABI. (AGP
  lint `UseTomlInstead` fails the build on a hardcoded coordinate
  when a catalog entry exists.)

## 4. Testing

- Rust: unit tests in `src/`, integration tests in `tests/`, doc
  examples that run (never `ignore`). `--all-targets` does not run
  doc tests, so the `test` recipe runs `--doc` explicitly.
- Android: the sample's instrumented test exercises the real FFI
  surface on the x86_64 emulator. It runs locally only, never in CI:
  GitHub Linux runners have no hardware acceleration and the
  emulator never boots there. JVM unit tests against the host
  `.so` are deliberately not in v1: they need a host `.so` plus JNA
  on the JVM and a separate generation step.
- Emulator: stop it when done (`~/stop-emulator.sh` on the dev VM).

## 5. Naming

- Rust: `UpperCamelCase` types, `snake_case` fns/modules,
  kebab-case crates. Kotlin: `UpperCamelCase` types, `camelCase`
  fns, `SCREAMING_SNAKE_CASE` consts. One stem per concept.
- The rename script (`scripts/rename.sh <new-kebab-name>
  <new-package-id>`) renames the Rust crate, the Kotlin package,
  the Gradle coordinates, and the `uniffi.toml` package together.

## 6. Scaling

The workspace starts with one Rust crate and one library module.
Split only on a trigger (~3k LOC in a crate, a proc-macro, a
`no-std` core, a heavy optional dependency, subset reuse, diverging
releases). iOS/Swift bindings from the same Rust core are a future
split, not a v1 feature: they need Xcode/macOS.

## 7. Publishing

- v1: AAR + `publishToMavenLocal` (for external consumers);
  `sample/` consumes the library via `project(":library")`.
- Publishing is vanniktech maven-publish 0.37.0 + Dokka 2.3.0,
  applied by the library convention plugin (markers pinned in
  `build-logic`); coordinates + POM live in the `mavenPublishing`
  block in `library/build.gradle.kts`. vanniktech creates the ONE
  release-variant publication (named `maven`) internally — AAR with
  both ABIs' `.so`, sources jar, Javadoc jar (Dokka HTML, facade
  only: the generated `.internal` package is suppressed), POM (with
  the JNA runtime dependency) and `.module`. There is no
  `singleVariant` block, no `afterEvaluate`, no hand-declared
  `MavenPublication`: AGP 9.5.3's `singleVariant` creates no
  publication by itself, so the old hand-rolled `afterEvaluate`
  publication was the only one — keeping it next to vanniktech would
  publish the same artifacts twice. The hand-rolled pattern
  (`maven-publish` + `singleVariant("release")` + `afterEvaluate`
  publication) is the documented fallback if vanniktech ever fights a
  future AGP. GroupId is the Kotlin package, artifactId the
  kebab-case name (both renamed by `scripts/rename.sh`).
- Maven Central release is wired: `publishToMavenCentral()` (manual
  release — publish by hand in the Central Portal), tag-triggered
  `release.yml` (full Rust + Android + 16K + `apiCheck` gate,
  dry-run dispatch defaulting to true, changelog section required).
  Signing applies only when a key is present, so local
  `publishToMavenLocal` stays unsigned and credential-free.
  One-time namespace/GPG/secrets setup: `RELEASING.md`. Never tag or
  publish without the owner's explicit approval.
- BCV 0.18.2 gates the facade ABI: hand-rolled `apiBuild` /
  `apiCheck` / `apiDump` in the library convention plugin, because
  BCV's own registration never fires under AGP 9 (BCV#312). The
  generated bindings are public bytecode, so the wiring excludes the
  `.internal` package via `ignoredPackages` — the committed
  `library/api/library.api` dump must contain the facade only; if
  generated types ever appear in it, that exclusion broke. `check`
  depends on `apiCheck`. Workflow: change the facade, run
  `:library:apiDump` (separate invocation) to rewrite the dump,
  commit it. Never run `apiDump` and `apiCheck` in one invocation. A
  missing `.api` file fails `apiCheck` closed, never vacuously
  green.
- Version source: `coordinates()` in `library/build.gradle.kts` is
  canonical for the Maven artifact; the workspace version in the
  root `Cargo.toml` versions the Rust core inside it. They are the
  same release, so a bump moves both, plus `CHANGELOG.md`, plus a
  `v<version>` tag, in one commit — `release.yml` fails unless tag,
  coordinates and `Cargo.toml` all agree.

## Definition of done

`just ci` passes; `just licenses` and `just audit` pass;
`:library:apiCheck` passes and `library/api/library.api` contains
the facade only; `publishToMavenLocal` lands the AAR (both ABIs'
`.so`, facade + generated classes) + sources + Javadoc jars + POM +
`.module` under `dev/auricvex/uniffi/android-uniffi-template/0.1.0/`;
no file over 350 code lines; the rename script works on a copy; the
sample installs and launches on the emulator with no `FATAL`; the
16K check passes on both release `.so` files; CI is green.
