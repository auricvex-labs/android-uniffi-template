# android-uniffi-template

An Android library template with a Rust core exposed to Kotlin via
[Mozilla UniFFI](https://mozilla.github.io/uniffi-rs/). Write the logic
once in Rust, generate the Kotlin bindings, ship an AAR.

This is the library counterpart to
[android-jetpack-compose-template](https://github.com/auricvex-labs/android-jetpack-compose-template)
(for apps) and
[rust-library-template](https://github.com/auricvex-labs/rust-library-template)
(for pure Rust libraries). The example API mirrors the Rust template's
`greet()` so the two feel familiar: `greet(name)` builds a `Greeting`,
and `Greeter` is the stateful version of the same API.

## Layout

| Path | Role |
| --- | --- |
| `rust/android-uniffi-template/` | Rust core: the UniFFI crate (`cdylib` + `lib`), `uniffi.toml`, the in-crate `uniffi-bindgen` binary |
| `library/` | Android library module: the AAR, JNA, the hand-written Kotlin facade, the cargo-ndk + bindgen Gradle tasks |
| `sample/` | Compose sample app consuming `:library` (and its instrumented test) |
| `build-logic/` | Convention plugins (AGP markers and the Compose BOM are pinned here, not in the version catalog) |
| `gradle/libs.versions.toml` | Version catalog for everything else |
| `scripts/` | `rename.sh`, `generate-bindings.sh`, `check-16k-alignment.sh`, `check-prereqs.sh`, `check-version-pins.sh` |
| `.github/workflows/` | `ci` (Lint/Test/Build), weekly `audit`, tag `release` + Dependabot weekly |

## Requirements

- Rust 1.100.1 (pinned in `rust-toolchain.toml`), nightly rustfmt, `just`
- JDK 17, Android SDK with platform 37.2, NDK r30 LTS (`30.0.16248370`)
- `cargo-ndk` 4.1.2, Rust targets `aarch64-linux-android` and `x86_64-linux-android`

Run `./scripts/check-prereqs.sh` to verify the host, or `just setup`
to install the Rust-side tools.

## Getting started

```sh
git clone https://github.com/auricvex-labs/android-uniffi-template.git my-lib
cd my-lib
scripts/rename.sh my-lib com.example.mylib
just setup
just ci
```

Then run the sample on an emulator:

```sh
./gradlew :sample:installDebug
```

## Usage

Rust (`rust/android-uniffi-template/src/greeting.rs`):

```rust
use android_uniffi_template::greet;

let greeting = greet("Ade".to_string())?;
assert_eq!(greeting.message(), "Hello, Ade!");
```

Kotlin (`dev.auricvex.uniffi`, the hand-written facade in `library/`):

```kotlin
import dev.auricvex.uniffi.greet
import dev.auricvex.uniffi.Greeter
import dev.auricvex.uniffi.Formality

val greeting = greet("Ade")              // Greeting(name, message)
val greeter = Greeter(Formality.Formal)
greeter.greet("Ade")                     // "Good day, Ade."
greeter.greetingsServed                  // 1
```

Errors are typed on both sides: Rust `GreetError::EmptyName` /
`GreetError::NameTooLong` becomes Kotlin `GreetError.EmptyName` /
`GreetError.NameTooLong`, thrown from the facade functions.

## Renaming

```sh
scripts/rename.sh <new-kebab-name> <new-package-id>
```

This renames the Rust crate, the Kotlin package, the Gradle
coordinates, and the `uniffi.toml` package together. Run it once,
before you add your own code, then run `just ci`.

## Development

- `just ci` — the gate: version-pins check, fmt, clippy, Rust tests
  (unit, integration, and doc examples), doc, lint, detekt, ktlint,
  `apiCheck`, assemble, 16K check.
- `just licenses` / `just audit` — dependency licenses / advisories.
- `./gradlew :library:generateUniffiBindings` — rebuild the `.so`
  files and regenerate the Kotlin bindings. The bindings are generated
  from the just-built x86_64 `.so` in library mode, so they can never
  describe a different version of the Rust than the one packaged.
  Generated Kotlin lives in `library/build/generated/uniffi` and is
  never committed.
- `./scripts/generate-bindings.sh` — the same two steps without Gradle.

### The facade rule

Never expose the generated UniFFI Kotlin as the public API. The
generated code lives in the `dev.auricvex.uniffi.internal` package;
the public API is the hand-written facade in `dev.auricvex.uniffi`,
which converts generated types to facade-owned types. When the Rust
API changes, change the facade to match — do not hand-edit generated
code.

### ABIs

v1 ships `arm64-v8a` + `x86_64` (phones + emulator). To ship 32-bit
as well, add `armeabi-v7a` and `x86` to the `abis` list in
`library/build.gradle.kts`.

### 16 KB pages

Apps targeting Android 15 (API 35) and higher must support 16 KB
memory page sizes. NDK r28+ aligns LOAD segments to 16 KB by default,
and `just ci` verifies it with `scripts/check-16k-alignment.sh`.
Do not downgrade the NDK below r28 without adding the
`-Wl,-z,max-page-size=16384` linker flags and re-verifying.

### Version pins

- UniFFI is pinned exactly (`=0.33.0`): the runtime and the bindgen
  binary must be the same release. Bump it only with a full rebuild
  plus an emulator test — UniFFI is pre-1.0 and breaks the binding
  surface between minors.
- The NDK (`30.0.16248370`), AGP (`9.5.3`), and the Compose BOM
  (`2026.12.00`) are pinned in `build-logic`, not in the version
  catalog: a Dependabot PR that touches only `libs.versions.toml`
  does not change the effective version of those three.
- No MSRV is claimed at v1: UniFFI 0.33 declares no `rust-version`.
  Do not add one until a lower toolchain has been verified to build
  this crate.

## CI

One consolidated `ci` workflow on `push` / `pull_request` to `main`
with three jobs: Lint (version pins, fmt, clippy, licenses, doc,
Android lint, detekt, ktlint, `apiCheck`), Test (Rust tests and doc
tests), and Build
(AAR + sample APK, 16K check, AAR artifact). Gradle and cargo caches
are written only by `main`. The `audit` workflow runs weekly (and on
dispatch): `cargo audit` plus OSV-Scanner over the Gradle dependency
graph. Dependabot runs weekly for cargo, gradle, and GitHub Actions.

Instrumented tests (`:sample:connectedDebugAndroidTest`) run locally on
the dev VM emulator only, not in CI: GitHub Linux runners have no
hardware acceleration, so the emulator never boots there.

## Publishing

`./gradlew :library:publishToMavenLocal` lands the AAR (both ABIs'
`.so`, facade + generated bindings), sources jar, Javadoc jar (Dokka
HTML for the facade only — the generated `.internal` package is
suppressed), POM and `.module` in Maven Local; the `sample/` module
consumes the library directly via `project(":library")`.

Maven Central publishing is wired via vanniktech
gradle-maven-publish: pushing a `v*` tag runs the full gate, uploads
a signed deployment to the Central Portal (published there by hand —
nothing auto-releases), and creates a GitHub Release with the
changelog section as notes and the AAR attached. A dry-run dispatch
(default) verifies the publication with no secrets. See
`RELEASING.md` for the five required repository secrets and the
release checklist. The public Kotlin API is frozen by the BCV
`apiCheck` gate (`library/api/library.api`, facade only); run
`:library:apiDump` in its own invocation after an intentional API
change.

## License

Dual MIT OR Apache-2.0 — see `LICENSE-MIT` and `LICENSE-APACHE`.

One disclosure: the `uniffi` dependency is licensed MPL-2.0, not
MIT/Apache-2.0. That is a dependency of this template, not part of the
template's own code, and `cargo-deny` is configured to allow it (see
`deny.toml`).
