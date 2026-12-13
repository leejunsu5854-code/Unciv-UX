# Unciv-UX Android signing and versions

## Current identity

- Android application ID: com.unciv.ux (never change after the first real installation).
- Android namespace: com.unciv.app (upstream, retained).
- Android versionName: 0.0.3; versionCode: 10003 (baseline accepted 2026-12-14 KST).
- Upstream game version remains 5.0.6 / code 1291 independently.
- Source of fork versions: buildSrc/src/main/kotlin/BuildConfig.kt (uxVersionName, uxVersionCode).
- Increment uxVersionCode for each distributed update; never reuse a distributed code or overwrite a published release. Version name is human-readable; Android update ordering uses the code. Release publication must enforce monotonicity before enabling automatic updates.

## One-time signing setup (local Windows PC)

Create a long-lived private key outside the Git repository. Keep an encrypted backup of the PKCS12 file and its password separately. Do not send the key/password in chat or commit them, even in a private repository. GitHub Secrets is not a replacement for your backup.

1. Install a trusted JDK (Java 21) if keytool is not available. In PowerShell:
   ```powershell
   $dir = Join-Path $HOME 'Unciv-UX-signing'
   New-Item -ItemType Directory -Force $dir | Out-Null
   $key = Join-Path $dir 'unciv-ux.p12'
   if (Test-Path $key) { throw 'Key already exists; do not regenerate.' }
   keytool -genkeypair -storetype PKCS12 -keystore $key -alias unciv-ux -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Unciv-UX"
   if ($LASTEXITCODE -ne 0) { throw 'Key generation failed' }
   ```
   Choose a strong unique password. PKCS12 uses the same password for the key and keystore in this setup.
2. Open repository Settings > Secrets and variables > Actions > Secrets. Create `UX_KEYSTORE_BASE64` using the following command to copy the Base64-encoded keystore to the clipboard, then paste directly into the secret value (not chat):
   ```powershell
   [Convert]::ToBase64String([IO.File]::ReadAllBytes($key)) | Set-Clipboard
   ```
   After saving, clear the clipboard with `Set-Clipboard -Value ' '` and clear Windows clipboard history if enabled. Base64 is not encryption.
3. Create `UX_KEYSTORE_PASSWORD` with the exact keystore password.
4. Export the public certificate and compute its SHA-256 fingerprint (not the keystore file hash):
   ```powershell
   $cert = Join-Path $dir 'unciv-ux-public.der'
   keytool -exportcert -storetype PKCS12 -keystore $key -alias unciv-ux -file $cert
   if ($LASTEXITCODE -ne 0) { throw 'Certificate export failed' }
   (Get-FileHash -Algorithm SHA256 $cert).Hash.ToLowerInvariant() | Set-Clipboard
   ```
   In Actions > Variables create repository variable `UX_SIGNER_SHA256` with that fingerprint (64 hex digits, no colons). This value is public and is used to prevent accidental key changes.
5. Actions > Unciv-UX signed APK > Run workflow > master. Only this repository and master are allowed. The signed artifact is uploaded only after tests, signing, certificate, APK identity and version checks pass.

## Release workflow boundaries

- Development workflow remains independent of private signing keys. Its debug-signed APK is not a real release and must not be used for long-term saves or updating a release.
- Signed workflow runs on master when BuildConfig.kt changes, or manually with an optional publish checkbox. It uses the official Android SDK apksigner and does not give the signing password to Gradle. Temporary private key files are deleted on exit.
- Signing secrets must only be available to trusted code on master; review changes to workflows and build scripts, protect the branch where practical, and never expose signing secrets to pull requests.
- Verified signed artifacts are published to a unique GitHub Release tag ux-v<versionCode> when publish is enabled (automatic for version-file changes). Existing release codes and tags cannot be reused. update.json carries package, version, certificate fingerprint, APK size and SHA-256. Do not run the inherited upstream Deploy workflow for Unciv-UX.
- Initial signed build passed at a711599 (run 49084227825). Signed build and Releases publication passed for 0.0.2 (run 49084910323) and 0.0.3 (run 49128875701). User confirmed initial installation, in-app upgrade and existing save loading on 2026-12-14 KST. See UX_ANDROID_UPDATES.md for remaining unverified cases.
