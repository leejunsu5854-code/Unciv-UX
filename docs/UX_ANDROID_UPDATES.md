# Unciv-UX update channel

Version 0.0.2 (10002) introduces the updater. The original 0.0.1 artifact has no updater; install 0.0.2 first for the upgrade test.

- GitHub Releases: ux-v<versionCode>, stable latest release, Unciv-UX.apk and update.json. Release job is serialized, requires the signed APK job to pass, verifies checksum and refuses to overwrite existing or older releases. Version bumps in BuildConfig.kt on master trigger the signed pipeline; manual runs can skip publication.
- The app checks the public GitHub Releases API once on startup in the background. Offline, no update, unrelated release or invalid metadata do not interrupt play. Debug APKs do not check.
- From v0.0.6, the native prompt displays current → new version and offers Later or Update. One explicit tap authorizes the download, integrity validation and automatic handoff to Android's installer (no second app-level dialog). APK downloads into a private cache, with bounded size, timeouts, progress and cancellation. Android installation confirmation, Play Protect, and OS launch behavior remain unchanged.
- Package ID, higher versionCode, versionName, file size, SHA-256, and signing certificate matching the installed app are required before opening Android's package installer via FileProvider. Android performs its own signature validation. The one-time unknown-app installation permission may be required. Saves remain in app-specific storage; user must save before install.
- HTTPS only, fixed repository and trusted GitHub redirect hosts. No private credentials or gameplay data transmitted. The provider is non-exported and exposes only the update cache directory via temporary URI grants.

## Acceptance test plan
1. Install the verified 0.0.2 signed APK beside official Unciv; verify startup and save a game.
2. Reopen with no newer release and with network disabled; no disruptive popup.
3. Bump to 0.0.3 / 10003 and publish; reopen 0.0.2, choose Later, reopen, then download. Test cancel, permission denied, and successful install.
4. Check saved game, settings, mods, both installed apps and new version after updating. Do not uninstall to upgrade.
5. Test malformed metadata, mismatched size/hash/signer/package and non-increasing version with controlled fixtures before calling the security validation complete.
6. Test phone/tablet layouts, Android installer behavior and TV if supported. CI success is not a device test.

Do not manually launch inherited upstream Deploy. No original game rules are modified.

## Baseline acceptance result — 2026-12-14 (KST)

- 0.0.2 / 10002: signed build and Releases publication succeeded (Actions run 49084910323); user confirmed actual APK installation, launch and creation of a saved game.
- 0.0.3 / 10003: version-only bump at `7b1e99f`; signed build and automatic Releases publication succeeded (Actions run 49128875701).
- User confirmed successful in-app update from 0.0.2 to 0.0.3 and successful loading of the existing saved game. The initial distribution and in-place upgrade baseline is accepted.
- Other acceptance cases remain unverified: side-by-side official app, settings/mod preservation, offline behavior, Later/cancel/permission denial, malformed metadata and negative signature/hash tests, device/layout matrix. Do not interpret baseline acceptance as full security or regression coverage.

## v0.0.6 update-flow acceptance (pending)

- Install 0.0.6 using the previous updater (old flow). The simplified updater runs only on subsequent updates from 0.0.6 or newer.
- On the next published version, tap Update once, confirm download and verification progress, then check the installer opens without an extra Unciv-UX installation dialog. Confirm the system's own installation and security prompts as applicable; manually reopen if needed.
- Re-test cancellation, unknown-source permission denial/allow, installer cancellation, save preservation and wrong APK validation. No silent install or automatic restart is promised. No device test yet.
