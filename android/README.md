# Android builds

`./gradlew :app:assembleDebug` builds the independent human Chat APK (`nl.tader.pocketoffice.chat`). Clone the pinned toolkit sibling; no Core, Rust or native build is required.

`agent` is a library embedded in the Core launcher APK. `network` owns Core/Office networking and `handoff` is the typed signature-protected human IPC contract. Shared conversation presentation sources are statically compiled into each relevant library.

See [app boundaries](../docs/app-boundaries.md) for setup, source ownership, provider extension and signing requirements.
