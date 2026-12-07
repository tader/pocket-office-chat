# Pocket Office — Chat

Human Chat application and the Core-hosted Agent component for Pocket Office on the Gemini PDA.

Part of [Pocket Office](https://github.com/tader/pocket-office-launcher), an experimental Psion/EPOC-inspired office environment for Android 8.1 and later.

## Checkout and build

Clone the required repositories beside this one, keeping their names:

```sh
git clone https://github.com/tader/pocket-office-chat.git
git clone https://github.com/tader/pocket-office-toolkit.git
cd pocket-office-chat/android
./gradlew :app:assembleDebug
```

Requires JDK 17, Android SDK 36 and the checked-in Gradle wrapper. Set `ANDROID_HOME` or an untracked `android/local.properties`. The human Chat APK needs no native toolchain. Core continues to own the native Office engine.

### Conversation navigation

The unread caret hides when the top edge of the authoritative first unread message is inside the usable transcript viewport. A visible unread divider or a visible fragment of a long message does not substitute for that edge. Unknown positions, older-page loading and retry retain their recovery control when meaningful. Manual unread flags, agent attention without an unread response, and confirmed no-unread states have no message boundary, so they do not show an unread caret; their existing status, menu actions and shortcuts remain available.

The latest caret hides only at the actual content bottom on the latest page. A partially visible final row still needs it, and older agent pages retain it even when their rows fit. Each hidden caret leaves touch, focus and accessibility navigation. A lone unread caret occupies the latest caret's bottom/right anchor; when both are visible, unread stays above latest (or beside it in short viewports). The surrounding gutter remains reserved to avoid reflow or scroll changes. Ctrl+U and Ctrl+End remain registered. Very short keyboard viewports retain the existing space-saving fallback.

The `app` module produces the independent `nl.tader.pocketoffice.chat` APK. The `agent` library stays inside Core. See [package boundaries, setup protocol, product flows and release requirements](docs/app-boundaries.md).

Run module tests with `cd android && ./gradlew :chat:testDebugUnitTest`.


Local configuration, credentials, device data, screenshots and build outputs are excluded. This is a source snapshot of work in progress.

## CI and release delivery

GitHub Actions checks every branch and pull request. Release Please manages versioned releases and artifact delivery. See [CI/CD, dependency pins, signing, and server images](https://github.com/tader/pocket-office-launcher/blob/main/docs/ci-cd.md).
