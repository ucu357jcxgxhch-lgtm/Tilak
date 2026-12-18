# AI BUILD CHAT

A lightweight Android chat-style project workspace for Tilak.

## Included
- Native Kotlin + Jetpack Compose Android interface for Redmi/Android.
- Chat messages persist locally on the phone.
- Build-status panel in the chat screen.
- GitHub Actions builds a debug APK on pushes to `main` and uploads it as `AI-BUILD-CHAT-APK`.
- No API-key fields and no secrets embedded in source.

## Important integration status
This first version is the chat UI and Android project scaffold. It does not yet include an AI model or a remote Codex/Termux bridge. Sending a prompt saves it in chat; it does not automatically generate code yet. Codex must be run in an authorized coding environment to modify project files. Termux remains a separate local tool.

## Get the APK
Open the repository's **Actions** tab, select the latest **Android APK Build** run, and download **AI-BUILD-CHAT-APK** from its Artifacts section after the run succeeds.

## Local build
Requires JDK 17, Android SDK 34, and Gradle 8.x:
`gradle assembleDebug`
