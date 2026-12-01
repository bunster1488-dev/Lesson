# LIVE STATUS · Lesson · 1 Dec 2026

- Current checkpoint: 8.20 Preview; commit `5a87f26` is on public `main`, and prerelease [v8.20](https://github.com/bunster1488-dev/Lesson/releases/tag/v8.20) contains arm64 + x86_64 APKs.
- Dock: tab release now emits a 260 ms system-accent rim pulse; no blur/glass; Reduce motion disables it.
- Verification: `:app:compileDebugKotlin`, `:app:testDebugUnitTest` (85/85), and `:app:assembleDebug` passed; hashes are in `docs/releases/8.20.md`.
- Device UI for this change is still unverified because no AVD/device is connected. Current build is a debug preview, not a stable release.
- Full visual audit remains open for populated grades/RAG/OCR, active-lesson fresh screenshot, API 36, physical Redmi/OEM, and live AI inference; see `DESIGN_AUDIT.md` and `FEATURE_MATRIX.md`.
- Preserve Unbounded + Google Sans Flex, black AMOLED + graphite controls, system-derived accent, and opaque surfaces; no liquid-glass treatment.
- Host is not overloaded: 9 GB RAM available; disk is about 1.9 GB free (98% used). Avoid parallel full builds.
