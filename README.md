# Timeback

**Timeback** is a privacy-first, offline native Android app (Android 10+) that tracks foreground app sessions using `UsageStatsManager`, separates intentional use from distractions (including per-visit overrides), provides 2×1 and compact top-distractions Glance home screen widgets, turns each month and year into a 5-card personal recap story, and supports **automatic OTA updates** from GitHub Releases.

## Install on Another Android Device

1. Open the **Releases** page on GitHub: `https://github.com/Akashkatageri/TimeBack/releases`
2. Download the latest `Timeback-v*.apk` asset onto your Android device and tap it to install (allow **Install unknown apps** when prompted).
3. Launch **Timeback**, grant **Usage Access** when prompted (or explore **Demo mode** first), and optionally set your distracting apps and daily budget.

## Automatic OTA Updates

Inside Timeback → **Settings** → **App Updates (OTA)**:
- Enable **Auto-download updates (OTA)** to check `github.com/Akashkatageri/TimeBack` Releases automatically in the background via WorkManager and download newer `.apk` updates into private cache.
- When an update finishes downloading, a 1-tap **Install** banner appears on **Today** and in **Settings** (or tap **Check for updates** anytime to check manually).
- You can also edit the GitHub `owner/repo` update source inside **Settings**.

### Signing Note for In-Place OTA Upgrades

Android requires consecutive APK updates to share the same signing certificate. To publish signed OTA updates automatically via GitHub Actions:
1. Add these repository secrets under **Settings → Secrets and variables → Actions**:
   - `TIMEBACK_KEYSTORE_BASE64`
   - `TIMEBACK_KEYSTORE_PASSWORD`
   - `TIMEBACK_KEY_ALIAS`
   - `TIMEBACK_KEY_PASSWORD`
2. Tag and push a release (`git tag v1.0.1 && git push origin v1.0.1`). GitHub Actions will build `Timeback-v1.0.1.apk`, attach it to the GitHub Release, and installed Timeback apps with OTA auto-download enabled will fetch it automatically.
