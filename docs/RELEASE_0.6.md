# EMPTY WORLD 0.6 — release notes

## What should be visible in this build

- The app reports version 0.6 (Android versionCode 10).
- After upgrading, the setup flow is shown once. If Debian already exists, it is kept; the user continues without downloading the root filesystem again.
- Setup is split into base profile, Linux installation/status, and optional tools. Optional package installation is only shown when the user chooses to download optional tools.
- Linux terminal colors follow the matte graphite theme rather than the former neon blue-green treatment.

## Changed areas

- app/: Android application source and version metadata.
- README.md: project version and release overview.
- docs/RELEASE_0.6.md: this release checklist.

## Verification boundary

A successful Android CI build confirms compilation and APK packaging only. It does not verify the UI on a physical phone, WebView geolocation, PRoot runtime, or Debian package installation. The wider app-wide redesign remains in progress; this release must not be described as a complete redesign.
