# Zyzoom Share

Lightweight, offline-first Android file transfer built with Kotlin, Jetpack Compose, and native Android networking APIs. No ads, no accounts, no cloud services, and no internet requirement.

## Home Screen Philosophy

Exactly **three primary actions**:
1. **SEND** — Discover nearby devices (LAN UDP beacon, Wi-Fi Direct, paired Bluetooth), pair via QR or manual IP/port/6-digit code, and send files, folders, APKs, Split APKs, and OBB expansion files.
2. **RECEIVE** — Start the temporary TCP receiver, broadcast discovery beacon, display QR + 6-digit pairing code, optionally start a Local-Only Hotspot, explicitly approve or reject incoming transfers, and install received APK/Split-APK bundles or restore OBB files.
3. **HTTP HOST** — Launch a lightweight token-authenticated embedded HTTP/1.1 server with a responsive browser UI, QR code, HTTP `Range` resumable downloads, folder ZIP streaming downloads, and direct streaming uploads.

## Modular Architecture

```text
app/src/main/java/com/example/
├── core/          Models, capability detection, formatting & API-level permission helpers
├── security/      CSPRNG tokens, 6-digit pairing codes, streaming SHA-256, path sanitization
├── pairing/       Ephemeral QR payload encode/decode, ZXing QR bitmap generator, manual validation
├── networking/    NetworkUtils, UDP LAN DiscoveryBeacon, UI-independent ConnectionEngine
├── wifi/          WifiDirectManager (WifiP2pManager peer discovery & group owner info)
├── hotspot/       HotspotManager (LocalOnlyHotspot on Android 8+ with manual fallback)
├── bluetooth/     BluetoothTransferManager (RFCOMM SPP streaming fallback)
├── filemanager/   FileBrowserManager (SAF DocumentFile trees, Photo Picker, FileProvider open)
├── apkmanager/    ApkManager & PackageInstallResultReceiver (base + split APK PackageInstaller)
├── obbmanager/    ObbManager (Android/obb/<pkg> detection & direct/SAF restoration)
├── transfer/      TransferEngine (high-speed TCP streaming, pause/resume checkpoints, SHA-256)
├── httpserver/    EmbeddedHttpServer (zero-dependency HTTP/1.1 portal, Range, ZIP export)
└── ui/            ZyzoomViewModel, Compose screens, CameraX+ZXing live QR scanner, M3 theme
```

## Connection Priority

1. **Wi-Fi Direct** when supported and enabled.
2. **Local Wi-Fi (LAN)** when connected to the same router/network.
3. **Local Hotspot** (`WifiManager.startLocalOnlyHotspot` on Android 8+, or manual Portable Hotspot guidance).
4. **Bluetooth RFCOMM** fallback when Wi-Fi is unavailable (explicitly labeled slower).

## Permissions & Play Policy Notes

- **Zero broad storage permissions**: Uses Android Photo Picker (`PickMultipleVisualMedia`) and Storage Access Framework (`OpenMultipleDocuments`, `OpenDocumentTree`) instead of `READ_EXTERNAL_STORAGE` / `READ_MEDIA_*` / `MANAGE_EXTERNAL_STORAGE`.
- **Nearby Wi-Fi (`NEARBY_WIFI_DEVICES`, `neverForLocation`)**: Used on Android 13+ for Wi-Fi Direct and Local-Only Hotspot without requesting location. `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` are capped to `maxSdkVersion="32"` for Android 7–12 Wi-Fi Direct discovery.
- **Bluetooth (`BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`)**: Legacy permissions capped to `maxSdkVersion="30"`.
- **Camera (`CAMERA`)**: Requested only when the user taps **Scan QR**.
- **Package visibility**: Uses scoped `<queries>` for `MAIN`/`LAUNCHER` intents instead of `QUERY_ALL_PACKAGES`.
- **APK installation (`REQUEST_INSTALL_PACKAGES`)**: Used exclusively with explicit user confirmation via the system `PackageInstaller` dialog. Received APKs are never executed automatically.

## Android API Restrictions & Compatibility

- **Hotspot creation (Android 8–16+)**: Third-party apps cannot silently configure a tethered hotspot on all devices. Zyzoom Share uses `startLocalOnlyHotspot` and provides direct Settings guidance when OEM or OS policies block it.
- **OBB restoration (Android 11+)**: Direct writes to `Android/obb/<package>` are blocked by Scoped Storage on API 30+. Zyzoom Share preserves the `Android/obb/<package>/` directory layout inside `ZyzoomReceived/` and launches the SAF folder picker for guided restoration where supported.
- **Private app data**: Zyzoom Share transfers APKs, Split APKs, and accessible OBB files only. Private app data in `/data/data/` is inaccessible on non-rooted devices and is never claimed to be backed up.
- **Minimum SDK**: Android 7.0 (API 24). Target SDK: 37.

## Build & Release

```bash
./gradlew :app:assembleDebug       # Debug APK
./gradlew :app:testDebugUnitTest   # Unit tests
./gradlew :app:assembleRelease     # Signed release APK (configure KEYSTORE_PATH / STORE_PASSWORD / KEY_PASSWORD)
./gradlew :app:bundleRelease       # Signed Google Play AAB
```

## GitHub Actions Manual Release (All Architectures)

The workflow at `.github/workflows/release-apk.yml` is triggered manually (`workflow_dispatch`) and builds:

- Per-ABI APKs: `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`
- A `universal` APK
- A Google Play `release.aab` bundle (for `release` variant)
- `SHA256SUMS.txt` checksums attached to the GitHub Release

### Setup Signing Secrets (for permanent Release signing)

In GitHub → **Settings → Secrets and variables → Actions**, add:

- `KEYSTORE_BASE64`: base64-encoded contents of your `my-upload-key.jks` keystore (`base64 -w0 my-upload-key.jks`)
- `STORE_PASSWORD`: keystore password
- `KEY_PASSWORD`: upload key password (key alias: `upload`)

To run a release manually: open the **Actions** tab → select **Android Multi-ABI Release** → click **Run workflow**, enter the release tag (e.g. `v1.0.0`), `version_code`, and choose `release` or `debug`. For a quick test before configuring secrets, toggle `generate_temp_keystore_if_missing`.

