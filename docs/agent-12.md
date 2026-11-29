# Agent12 — Release Engineer

## Pass1: actual infrastructure implementation, 2026-11-28

Task: supply a reproducible local/CI build and optional explicit release signing without publishing, choosing a licence, or creating a key.

Changed: `scripts/build.sh`, `.github/workflows/android.yml`, `README.md`, `docs/RELEASE.md`, `app/build.gradle.kts`, `gradle/wrapper/gradle-wrapper.jar`, `gradle/wrapper/gradle-wrapper.properties`, `.gitignore`.

Checks performed:

- Read real project/build/manifest/dependency inputs and current implementation reports.
- Downloaded official Gradle8.10.2 ZIP and wrapper checksum texts. Found existing copied bootstrap hash differed from the8.10.2 official JAR; replaced it with the upstream8.10.2 binary after verifying its SHA-256.
- Pinned `distributionSha256Sum`; independently ran `sha256sum` on the checked-in replacement.
- Resolved checkout/setup-java/setup-gradle/upload-artifact/emulator action tags via the official GitHub repository API, and pinned returned commit SHAs.
- `bash -n scripts/build.sh` succeeds. No Gradle/test/lint/cloud execution by this agent; Agent00 owns central verification.
- Signed build configuration only reads explicit owner properties or environment. `release` script runs a required signing gate before packaging. Direct unsigned release verification remains available; release never uses debug signing fallback.

Found/fixed: unverifiable bootstrap version copy; missing CI/local validation; missing explicit release-key gate and checksums. Left open: licence/key ownership, public updates/version rollback, real device/native-model/performance qualification, dependency verification/locking and bit-identical rebuild proof. Public release remains blocked by product/security/completeness gates.

## Pass2: actual platform/pipeline polish, 2026-11-28

Research: official Google Play requirements require target36 for new phone apps/updates since2026-08-31, with extension deadline2026-11-01. Official AGP8.10 notes require Gradle8.11.1/JDK17 and supportAPI36. Parent authorized this routine build-input update after the previous build completed.

Changed: root/app build configs compile/target36 + AGP8.10.1, wrapper properties/distribution SHA and matching upstream8.11.1 wrapper scripts/JAR, scripts/build.sh SDK guidance, CI SDK install steps, README and RELEASE documentation. No app functionality/ABI was removed.

Checks actually performed:

- Downloaded official8.11.1 ZIP/JAR SHA texts and upstream wrapper files into /tmp; compared exact JAR checksum before copying. ZIP pin is `f397b287023acdba1e9f6fc5ea72d22dd63669d59ed4a289a29b1a76eee151c6`.
- Re-resolved all five GitHub Actions refs. Found gradle/actions and emulator runner pins were annotated tag objects; recursively followed to commits and corrected pins. Actual commit refs are recorded in docs/RELEASE.md.
- Ran `bash -n` on wrapper and build script, parsed workflow YAML with PyYAML successfully.
- Parsed actual verification3 XML:30 unit tests and3 API35 device tests, all pass, no skips. Read lint report:0errors24warnings. Explicitly marked these as pre-upgrade evidence; no final post-upgrade result invented.
- Read ELF LOAD alignments for real MediaPipe ARM64/x86_64 libs:0x4000 for all segments.16KiB runtime and full final APK remain unverified.
- Rechecked unsigned versus explicitly owner-signed paths, fixed verification-report label so an explicit key is not falsely described as unsigned, tightened keystore gate to require readable file.

Final result: useful local/CI infrastructure and current target36 source inputs are prepared. Agent00 owns post-upgrade Gradle, APK/R8 and device validation. No CI/cloud publication, signing-key creation or licence selection occurred. Outstanding production gates remain explicit, including full feature coverage, real model inference, battery/device matrix, final signed-update/rollback tests and owner release decisions.
