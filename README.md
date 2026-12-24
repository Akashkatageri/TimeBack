# Timeback

**Timeback** is a privacy-first, offline native Android app (Android 10+) that tracks foreground app sessions using `UsageStatsManager`, tracks **Today**, **This Week**, and **This Month** usage on the home tab, enforces a **Social Media App Lock** (excluding WhatsApp) with non-pasteable displayed sentence challenges, Chrome web nudges, and shared hourly limits, provides compact Glance widgets, builds 5-card monthly/annual recaps, and supports **automatic OTA updates** from GitHub Releases.

## Install on Another Android Device

1. Open the **Releases** page on GitHub: `https://github.com/Akashkatageri/TimeBack/releases`
2. Download the latest `Timeback-v*.apk` asset onto your Android device and tap it to install (allow **Install unknown apps** when prompted).
3. Launch **Timeback**, grant **Usage Access** when prompted (or set it up later while configuring **App Lock**), and manage social restrictions directly from the dedicated **App Lock** tab.

## Social App Lock Setup (Sideloaded APK Notes)

Inside Timeback → **App Lock** tab:
1. App Lock is **always enforced** (there is no global off switch, biometrics, or paste bypass). Pick which apps to lock (**Select apps to lock** — search and check any installed apps; also toggleable directly from **Apps → App Details**).
2. Enable **Accessibility Guard** and **Display over other apps**.
   - On Android 13–17 sideloaded APKs, if the Accessibility switch is grayed out: tap **Open App Info** → **⋮ menu (top right)** → **Allow restricted settings**, then return and enable **Timeback App Lock Guard**.
3. Pick your shared rolling hourly cap (**5 min / hr** or **10 min / hr**) across **Instagram**, **Facebook**, **Reddit**, **X (Twitter)**, **YouTube** (`Shorts only` / `Full app` / `Off`), plus any extra selected apps and optional **Experimental Chrome Social Guard** (`instagram.com`, `facebook.com`, `reddit.com`, `x.com`, `youtube.com/shorts`). **WhatsApp** is permanently excluded.
4. Unlocking an intercepted app requires a **10s mindful wait**, **typing the displayed challenge sentence manually with pasting disabled** (no biometrics), and selecting **2m / 5m / 10m** before entering.
5. *(Google Play notice: Timeback runs strictly locally for personal sideloaded use and never stores screen text or URLs. If distributing publicly via Google Play, add prominent user disclosure and declare the [Google Play Accessibility API policy](https://support.google.com/googleplay/android-developer/answer/10964491) justification.)*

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
