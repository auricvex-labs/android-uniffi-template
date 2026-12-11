# Releasing

Releases publish the library to Maven Central via the vanniktech
gradle-maven-publish plugin, driven by `.github/workflows/release.yml`.
The upload uses a **manual** release: the deployment lands in the
Central Portal and nothing goes live until you publish it there by
hand. That last click is deliberate — a bad tag can be dropped in the
Portal instead of becoming an immutable Central artifact.

The published artifact is the AAR: the hand-written Kotlin facade, the
generated UniFFI bindings, and the Rust core as native libraries for
arm64-v8a and x86_64, plus sources and Javadoc (Dokka) jars, POM and
Gradle module metadata. The POM declares the JNA runtime dependency
the bindings need. The Rust crate itself is never published to
crates.io (`publish = false` in `Cargo.toml`).

## One-time setup

### 1. Claim a Maven Central namespace

The `groupId` in the `coordinates(...)` call in
`library/build.gradle.kts` must be a namespace you own on the
[Central Portal](https://central.sonatype.com/). The template ships
with the Kotlin package as the groupId (`dev.auricvex.uniffi`), and
`scripts/rename.sh` rewrites it to your package id, so after a rename
the groupId is your package. Claim that namespace, or edit the
groupId in `coordinates(...)` to one you already own:

- **Your own domain** (e.g. package `dev.example.mylib` → claim
  `dev.example`) — verified with a DNS TXT record on the domain.
  Sub-namespaces under a claimed namespace are yours to use.
- **`io.github.<username>`** — verified by creating a public
  repository with the name the Portal gives you under that GitHub
  account. No domain needed; set the groupId to it explicitly if you
  take this route.

Register on the Portal, add the namespace, and complete its
verification before the first release. The `artifactId` is yours to
choose; it only has to be unique within the namespace.

### 2. Create a Central Portal user token

In the Portal: account menu → **View Account** → **Generate User
Token**. The token username/password pair is what CI authenticates
with — never your Portal login password.

### 3. Create a GPG signing key and publish the public key

Central requires every artifact to carry a GPG signature it can
verify against a public keyserver:

```sh
gpg --quick-generate-key "Your Name <you@example.com>" rsa4096 sign 2y
gpg --list-secret-keys --keyid-format=short   # note the 8-hex key id
gpg --keyserver keyserver.ubuntu.com --send-keys <full-fingerprint>
gpg --armor --export-secret-keys <full-fingerprint>   # for the secret below
```

Publish the public key to a keyserver Central checks (for example
`keyserver.ubuntu.com`) and give it a few minutes to propagate before
the first release. Keep an offline backup of the private key and its
passphrase: losing them means future releases need a new key.

### 4. Add the repository secrets

Settings → Secrets and variables → Actions:

| Secret | Value |
| --- | --- |
| `MAVEN_CENTRAL_USERNAME` | Central Portal user token username |
| `MAVEN_CENTRAL_PASSWORD` | Central Portal user token password |
| `MAVEN_CENTRAL_SIGNING_KEY` | ASCII-armored GPG private key (full block) |
| `MAVEN_CENTRAL_SIGNING_KEY_ID` | GPG key id, short 8-hex form |
| `MAVEN_CENTRAL_SIGNING_PASSWORD` | GPG key passphrase |

No credential ever goes in a file in the repo.

## Cutting a release

The version lives in two places and both must move together:
`coordinates(...)` in `library/build.gradle.kts` is canonical for the
Maven artifact, and the workspace `version` in the root `Cargo.toml`
versions the Rust core inside it. The workflow fails if the tag, the
coordinates and `Cargo.toml` disagree.

1. Bump the version in `coordinates(...)` in
   `library/build.gradle.kts` **and** the workspace version in
   `Cargo.toml` to the same value. If the public facade changed, run
   `./gradlew :library:apiDump` (its own invocation) and commit the
   updated `library/api/library.api`.
2. Move the `CHANGELOG.md` Unreleased entries into a new
   `## [<version>] - <date>` section. The section is required — the
   workflow fails without it — and becomes the GitHub Release notes.
3. Commit, then tag and push:

   ```sh
   git tag v<version>
   git push origin main v<version>
   ```

4. The Release workflow verifies tag = coordinates = `Cargo.toml`,
   runs the full check gate (Rust fmt/clippy/tests/doc, Android
   lint/detekt/ktlint, `apiCheck`, assemble, 16 KB alignment),
   publishes signed to Maven Local and verifies the artifacts, the
   AAR contents (both ABIs' `.so`, facade and generated classes) and
   the signatures, uploads the deployment to Maven Central, and
   creates the GitHub Release with the AAR attached.
5. In the [Central Portal](https://central.sonatype.com/), open
   **Deployments**, check the validated deployment, and click
   **Publish**. Until then nothing is public; **Drop** discards it.

Published versions are immutable on Central: a mistake means a new
patch version, never a re-upload.

## Dry run

Actions → Release → Run workflow, with the version and
`dry_run=true` (the default). It runs everything except the Central
upload and the GitHub Release. With the signing secrets present it
verifies real signatures; without them it publishes unsigned to
Maven Local and warns. Use it after changing the publishing setup,
and before the first real tag. Locally, `./gradlew
:library:publishToMavenLocal` does the same unsigned publish with no
credentials at all.
