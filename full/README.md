# G PDF Viewer — Full

Separate, installable test build: application ID `org.gpdf.viewer.full`.
It can coexist with Lite (`org.gpdf.viewer.probe`). The launcher label is G PDF Viewer and the icon has no Lite badge.

Full uses the native PDFium engine through PdfiumAndroidKt 1.0.35, not the Android system PdfRenderer. It preserves the continuous tiled page strip and pinch zoom from Lite. Long-press text to select a word, drag to extend the selection on the same page, and use Copy; the Page text command also supports Android's native selectable text. Find text searches the document (up to 1000 results). Printing forwards the source document; external editor launching is optional and disabled by default. Scanned image-only pages need OCR, which is not included.

Build locally with JDK 17, Gradle 8.13 and Android SDK 36:
```sh
gradle :full:assembleRelease
```
The Full Actions workflow produces a signed test APK. If no repository signing secrets are configured, each CI run creates a temporary test key; subsequent builds signed with different keys require uninstalling the previous Full build. No official release is published. Test device verification is pending.

The Full directory currently has its own Java UI sources derived from the app's Lite source, so changes to the common UI must be applied to both until the shared UI is refactored. Lite remains unchanged.
Third-party PDFiumAndroidKt and PDFium licenses are separate from the application's own license.
