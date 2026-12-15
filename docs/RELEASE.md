# Release engineering

## Current status

The Android application ID is `app.lesson`. Published prereleases through 8.52 used a debug certificate. See the GitHub Actions release setup below for owner signing.

Toolchain is pinned: Gradle8.11.1 / AGP8.10.1 / Kotlin2.0.21 / KSP2.0.21-1.0.28 / Compose BOM2024.12.01 / compile/target SDK36 / JDK17. The wrapper distribution SHA-256 and checked-in bootstrap JAR are verified against official Gradle checksums. Explicit dependency versions and committed Room schemas provide repeatable build inputs; bit-for-bit APK reproducibility has not been established (JDK/SDK patch levels, unsigned ZIP metadata and debug keys vary).

## Build modes

- `scripts/build.sh debug`: testDebugUnitTest + lintDebug + assembleDebug, then local SHA-256 report.
- `scripts/build.sh verify`: same checks plus minified/shrunk unsigned assembleRelease, for verification only.
- `scripts/build.sh release`: requires explicit existing signing configuration before testReleaseUnitTest + lintRelease + assembleRelease. No debug-signing fallback.

Direct `./gradlew :app:assembleRelease` without an owner key intentionally produces an **unsigned** verification artifact, not an installable public update. Signed builds need the same application identity and release certificate across updates. Retain the owner key securely with independent offline backups; it is never included in source or CI artifacts.

## Optional owner signing configuration

Provide all four environment variables:

```
LESSON_KEYSTORE_PATH
LESSON_KEYSTORE_PASSWORD
LESSON_KEY_ALIAS
LESSON_KEY_PASSWORD
```

Or create ignored `keystore.properties` with `storeFile`, `storePassword`, `keyAlias`, `keyPassword`. Relative keystore paths resolve against repository root. Never commit either the key or the properties file. No signing secrets are written to the generated build report. Verify certificate fingerprints and package/version with Android Build Tools `apksigner verify --verbose --print-certs` and `aapt dump badging` before distribution.

## GitHub Actions releases

Anyone can propose changes through a pull request. Android verification builds debug APKs and runs checks on pull requests. The release workflow accepts a manual run on `main` after the changes have been reviewed and merged.

1. In GitHub, open **Settings → Environments → android-signing**. The environment is restricted to `main` and requires repository owner approval. Keep the keystore and its offline backup under your control.
2. Add these four environment secrets:
   - `LESSON_KEYSTORE_BASE64`: Base64 of the intended Android signing keystore.
   - `LESSON_KEYSTORE_PASSWORD`: keystore password.
   - `LESSON_KEY_ALIAS`: alias of the signing key.
   - `LESSON_KEY_PASSWORD`: signing key password.
3. Add the environment variable `LESSON_SIGNING_CERT_SHA256` with the certificate fingerprint from `keytool -list -v -keystore PATH -alias ALIAS`. Colons and uppercase are accepted.
4. Bump `versionCode` and `versionName` in `app/build.gradle.kts` for a new update. Merge the change and run **Actions → Signed Android release → Run workflow** on `main`. Approve the signing job when prompted.
5. Download `lesson-signed-apks`. The workflow verifies v2/v3 on each APK, verifies the matching v4 signature in its `.apk.idsig` file, and checks the same owner certificate and expected ABI contents. The artifact and the GitHub draft contain all five APKs, five matching sidecars and `SHA256SUMS.txt` for those ten files. LessWear RPKs are built separately.

For a normal installation or in-app update, download only the APK. The v2 signature preserves Android 8 compatibility. The sidecar is for ADB incremental installation on supported Android 11 and later devices. Keep the matching `Lesson-<version>-<abi>.apk.idsig` next to its APK and run `adb install --incremental Lesson-<version>-<abi>.apk`. A sidecar is not an app and cannot be used with a different APK.

To recheck a pair with Android Build Tools 35.0.0, run `apksigner verify --verbose --print-certs --v4-signature-file <name>.apk.idsig <name>.apk`. Require v2, v3 and v4 to each report `true` and compare the single certificate with the existing release certificate. A successful exit alone does not prove v4 verified. See [APK signature scheme v4](https://source.android.com/docs/security/features/apksigning/v4).

### GitHub authentication

- Reuse the existing authorized GitHub CLI login or inject the existing valid token as `GH_TOKEN` from a protected credential store. Check the active account with `gh auth status --hostname github.com`. If using a fine-grained PAT for releases, restrict it to `bunster1488-dev/Lesson` with the GitHub permissions required for that operation, including `Contents: write`. [GitHub CLI authentication](https://cli.github.com/manual/gh_auth_login) · [GitHub release permissions](https://docs.github.com/en/rest/releases/releases#create-a-release)
- Store credential values only in the approved credential store or GitHub secrets. Keep them out of AI Memory, release notes, commits, command arguments, remote URLs and logs. If a token was exposed, revoke it and use a valid replacement from secure storage. [GitHub Actions secrets](https://docs.github.com/en/actions/how-tos/write-workflows/choose-what-workflows-do/use-secrets)
- The draft job uses the workflow's scoped `GITHUB_TOKEN`. The APK signing key stays in the `android-signing` environment. Publish a public release only after the user explicitly authorizes it.

### From draft to public release

1. Confirm the intended version and commit on `main`. Check whether tag `v<versionName>` or a draft already exists. Reuse the correct draft when retrying and stop to resolve any tag that points to another commit.
2. Run **Signed Android release** with `draft_release: true` to create a draft. Compare the reviewed `docs/release-notes-<versionName>.md` with the copy bundled in the APK. Use the reviewed file to replace the generated draft description and apply the title format below. [GitHub CLI release edit](https://cli.github.com/manual/gh_release_edit)
3. Compare the draft assets to the intended signed APKs, matching `.apk.idsig` files and `SHA256SUMS.txt`. Confirm the package ID, version code, signature continuity and in-place update from the preceding release in the same installation channel. Attach separately built RPKs when the release includes LessWear. Identify the supported device and describe any unverified scenarios accurately.
4. After approval to publish, select the agreed stable or prerelease channel. Verify the public release URL and download the assets from GitHub to check their SHA-256 hashes. Give the user the verified release link, the appropriate APK or RPK link, and any installation caveats.

Android accepts an in-place update when the installed package and signing certificate match, or a supported signing lineage permits the change. The published 8.52 APK uses the previous debug signing certificate. Choosing a different release key changes installation compatibility, so export an app backup before moving devices onto the new signing key. [Android update requirements](https://developer.android.com/google/play/app-updates).

Actions are pinned to commit SHAs. Device tests can be started separately in Android verification.

## Update and rollback release gates

### User facing release notes

Prepare the release description before publishing APKs. Lesson shows the description from GitHub Releases on its updates screen, so keep a single reviewed copy in the repository and publish the same text on GitHub.

- Use the version in the heading and start with the changes the user can try immediately. Give each change a short name, its benefit and the path in Lesson using actual screen or button labels.
- Group the text under short Markdown headings and bullets. Use one recognizable emoji per section and include only sections with actual changes. Keep links to documentation optional and avoid HTML, tables, images or long internal change lists for information the user needs on the updates screen.
- Include minimum Android requirements when they change, any action needed before installation, and known limits that affect use. State clearly when a feature requires an AI provider or remains unavailable for a device.
- Keep early preview and stable release descriptions accurate for their channels. Use the versioned APK names, verify the signing certificate against the preceding installable release, and include a checksum file. Confirm that both the latest and installed-version descriptions are readable in Lesson before announcing the release.
- Point the main README download button to `Lesson-<versionName>-universal.apk` in the linked release. Lesson's in-app updater selects the smaller ABI-specific package in the background. Preserve these named assets when publishing an update.

Save the reviewed Markdown in `docs/release-notes-<versionName>.md`. Copy it into `app/src/main/assets/updates/<versionName>.md` before building so the notes are available offline. Compare the files before uploading. Use this template and remove sections that do not apply.

```markdown
# Lesson <версия> · <главное изменение>

## ✨ Что нового
- **<Функция>** — <что теперь можно сделать>. Где найти: <экран → действие>.

## 🛠 Исправления
- <Какая проблема устранена и что теперь работает>.

## ⌚ LessWear
- <Что изменилось на браслете, какая модель и версия RPK поддерживаются>.

## 📲 Установка
- <Какой APK или RPK выбрать и как обновиться>.

## ⚠️ Важно
- <Требования, действия перед обновлением или известное ограничение>.
```

Add a section such as `🤖 ИИ` when it helps readers find a set of related changes. See [Lesson 8.89 release notes](release-notes-8.89.md) for a historical example.

### Verification before distribution

Before any public release:

1. Complete the requirement matrix and independent completeness/security/design/QA audits.
2. Run unit, Room and UI tests, including restore interruption, process death, API26/35/36, large fonts, all three languages and offline use.
3. Test actual local model inference on supported low/high memory devices; benchmark startup, frame time, battery, native ABI compatibility and APK size.
4. Preserve Room schema history. Add explicit forward migrations with tests before increasing schema version. Never use destructive migration fallback.
5. Test installation over the prior signed release with real data; verify certificate continuity. Export a validated recovery copy before updates. Android package downgrades are restricted and an older app cannot safely read a newer schema by assumption: provide a tested compatible restore path before advertising version rollback.
6. Agree project licence, model redistribution permissions, signing-key ownership and public publishing destination. Until then do not label the artifact production-ready.

The existing restore snapshot reverses a data restore only; it does not establish APK rollback safety. Imported model binaries and linked textbook files require separate retention.

## Checksum evidence gathered in pass1

- Gradle8.10.2 ZIP: `31c55713e40233a8303827ceb42ca48a47267a0ad4bab9177123121e71524c26`
- Gradle8.10.2 wrapper JAR: `2db75c40782f5e8ba1fc278a5574bab070adccb2d21ca5a6e5ed840888448046`
- Sources: [official ZIP checksum](https://services.gradle.org/distributions/gradle-8.10.2-bin.zip.sha256), [official wrapper checksum](https://services.gradle.org/distributions/gradle-8.10.2-wrapper.jar.sha256), [Gradle wrapper verification](https://docs.gradle.org/8.10.2/userguide/gradle_wrapper.html#sec:verification).

Build/test/lint execution is centralized in Agent00 to avoid shared output races. Agent12 has not independently run Gradle or a cloud workflow.

## Pass2: current platform and pipeline audit

As of 2026-11-28, official [Google Play target requirements](https://developer.android.com/google/play/requirements/target-sdk) require API36 for new phone apps and updates from 2026-08-31; the extension deadline was 2026-11-01. Therefore the initial SDK35 inputs were upgraded to compile/target36. [AGP8.10 compatibility](https://developer.android.com/build/releases/agp-8-10-0-release-notes) supports API36 with Gradle8.11.1 and JDK17; Build Tools35.0.0 remains its documented baseline. This is a build/platform upgrade, not a claim of completed Play submission.

Current Gradle8.11.1 distribution SHA-256: `f397b287023acdba1e9f6fc5ea72d22dd63669d59ed4a289a29b1a76eee151c6`. Bootstrap JAR SHA is unchanged between these verified Gradle releases. Both wrapper scripts were replaced from the matching upstream8.11.1 tag. The earlier8.10.2 hashes above are retained as historical pass1 evidence, not active inputs.

Rechecked every CI action through its official GitHub repository API. Pass2 found two refs resolved to annotated tag objects rather than commits; followed the tag chain and replaced both with commit IDs (`gradle/actions` `ed408507eac070d1f99cc633dbcf757c94c7933a`, emulator runner `a421e43855164a8197daf9d8d40fe71c6996bb0d`). Other action refs already point to commits. Workflow YAML and shell syntax parse successfully. Compile SDK36 is installed explicitly in both CI jobs; API35 remains a useful emulator regression target. API26 and API36 runtime tests remain required.

Inspected actual pre-upgrade verification3 evidence:30 unit tests,3 API35 Compose tests, zero failures/errors/skips; lint zero errors and24 warnings. These counts describe that specific earlier source/toolchain state only. Final post-upgrade builds and unsigned R8 verification are owned by Agent00; passing earlier tests does not validate later edits automatically.

`readelf -lW` on the merged MediaPipe ARM64 and x86_64 binaries reports all LOAD alignment `0x4000` (16KiB). This confirms ELF alignment for those inspected binaries; it does not prove every SDK, APK ZIP alignment or real16KiB runtime. Follow the [official16KiB testing guidance](https://developer.android.com/guide/practices/page-sizes) and run an actual16KiB environment before release. No release gate is waived.
