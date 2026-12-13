# Unciv-UX update channel

Version 0.0.2 (10002) introduces the updater. The original 0.0.1 artifact has no updater; install 0.0.2 first for the upgrade test.

- GitHub Releases: ux-v<versionCode>, stable latest release, Unciv-UX.apk and update.json. Release job is serialized, requires the signed APK job to pass, verifies checksum and refuses to overwrite existing or older releases. Version bumps in BuildConfig.kt on master trigger the signed pipeline; manual runs can skip publication.
- The app checks the public GitHub Releases API once on startup in the background. Offline, no update, unrelated release or invalid metadata do not interrupt play. Debug APKs do not check.
- Update prompt uses a native Android dialog in Korean or English (device language), with Later and Download. No automatic installation. APK downloads into a private cache, with bounded size, timeouts, progress and cancellation.
- Package ID, higher versionCode, versionName, file size, SHA-256, and signing certificate matching the installed app are required before opening Android's package installer via FileProvider. Android performs its own signature validation. The one-time unknown-app installation permission may be required. Saves remain in app-specific storage; user must save before install.
- HTTPS only, fixed repository and trusted GitHub redirect hosts. No private credentials or gameplay data transmitted. The provider is non-exported and exposes only the update cache directory via temporary URI grants.

## Acceptance tests (not yet executed on a device)
1. Install the verified 0.0.2 signed APK beside official Unciv; verify startup and save a game.
2. Reopen with no newer release and with network disabled; no disruptive popup.
3. Bump to 0.0.3 / 10003 and publish; reopen 0.0.2, choose Later, reopen, then download. Test cancel, permission denied, and successful install.
4. Check saved game, settings, mods, both installed apps and new version after updating. Do not uninstall to upgrade.
5. Test malformed metadata, mismatched size/hash/signer/package and non-increasing version with controlled fixtures before calling the security validation complete.
6. Test phone/tablet layouts, Android installer behavior and TV if supported. CI success is not a device test.

Do not manually launch inherited upstream Deploy. No original game rules are modified.
