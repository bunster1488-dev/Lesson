# LIVE STATUS · 30.11.2026 · Europe/Chisinau

- Lesson 8.9 debug APKs built; arm64 installed and launched on Android 16 / API 36. Published as GitHub prerelease [v8.9](https://github.com/bunster1488-dev/Lesson/releases/tag/v8.9). SHA-256 arm64 `7faf5c86b25893664b51aaccb62d85a4b387e86cc880b13b299ed7c41f96f61e`, x86_64 `c2da47e1dfc3d315815b342ad3ecf878bf9c15d25376f2b554cae22cd8d47c5d`.
- Targeted API 36 instrumentation passed: visible quick-access button, Cloud Vision key encryption/removal, and ongoing Live Update countdown/lock-screen redaction (3 tests).
- Diary OCR now supports opt-in Google Cloud Vision `DOCUMENT_TEXT_DETECTION` over HTTPS; API key encrypted with Android Keystore; local device cap 900 scans/month. Actual API request awaits a user-owned Cloud Vision key.
- Cloud OCR recognizes text; structured diary extraction still depends on compatible Lesson AI model and user review before saving. Russian handwriting remains experimental and needs real-page quality review.
- Live Update now prioritizes a compact `MM:SS` chronometer and clipped concise next-lesson/break summary to reduce OEM notification truncation.
- APK artifacts are in `../files-pasted-by-the-user-lesson/outputs/`; available disk space was ~3.2 GB. Source commit pushed; APKs attached as release assets, not committed into Git history.
- Next: real diary-page validation with user-provided key/sample; investigate/test structured extraction independent from the local model; continue remaining FEATURE_MATRIX items. Wear physical-device acceptance remains open.
