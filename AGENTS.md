# Blaze agent rules

## Releases and on-air updates
- Every Android release must also be published to the in-app on-air updater, not only built or installed locally: push the release commit and annotated tag `v<version>`, then create a public GitHub Release (never a draft) titled `v<version>` on that tag.
- Upload the APKs as release assets with versioned file names: `Blaze-<version>-arm64-v8a-release.apk`, `Blaze-<version>-armeabi-v7a-release.apk`, and `Blaze-<version>-universal-release.apk`. The updater reads `/releases/latest`, picks the asset matching the phone's CPU type from those names, and falls back to the universal APK, so missing assets mean no update reaches users.
- Put short, phone-readable notes at the top of the release body (the What's new screen shows them), followed by the APK list and SHA256 checksum for each APK.
- After publishing, verify with `gh release view v<version>` that the release is public, the tag points to the release commit, and the uploaded APK checksums match the locally built files.
