# G PDF Viewer — Lite: build notes

Version 0.6 (engine probe). Android 9+ PDF viewer built with the system
`android.graphics.pdf.PdfRenderer`. No third-party native libraries or network
permission. Universal APK.

Continuous vertical page strip, pinch zoom 0.05–64×, fast scrolling,
cached 512-pixel tiles, optional Fit Page Beta, drag-to-select overflow menu,
light/dark/system themes, unified Settings & About screen.

This is an experimental version. Search and text selection, printing, external
editing, and a bundled PDF engine are planned, not implemented in 0.6.

## Build

JDK 17+, Android SDK Platform 35, Build Tools 36.0.0, Bash and zip.
Set ANDROID_SDK_ROOT (or ANDROID_HOME) and run:

```sh
bash build.sh
```

The APK is unsigned unless signing is configured. To sign locally set
GPDF_KEYSTORE, GPDF_KEY_ALIAS, GPDF_KEYSTORE_PASSWORD and GPDF_KEY_PASSWORD
using a private keystore. Never commit signing keys.

GitHub Actions builds on pushes to main or manual runs. For signed artifacts,
set repository Actions secrets GPDF_SIGNING_KEY_B64 (base64-encoded keystore),
GPDF_KEY_ALIAS, GPDF_KEYSTORE_PASSWORD and GPDF_KEY_PASSWORD. Without the
keystore secret, the workflow uploads an unsigned APK.

See BACKLOG.md for planned development and LICENSE for usage terms.
