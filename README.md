# Catcha — Accessibility Login Helper for Hamare Shikshak

**Catcha** is a lightweight Android accessibility companion app designed to help elderly, partially blind, and differently-abled teachers sign in more easily to the **हमारे शिक्षक (Hamare Shikshak)** app (`co.median.android.jrejze`).

Instead of struggling to type long IDs and passwords on a small mobile keyboard every morning, a family member or caregiver can configure the teacher's credentials once. Whenever the Hamare Shikshak login screen opens, Catcha automatically fills in the saved **Username / ID** and **Password** fields—keeping the official Hamare Shikshak app completely untouched and up to date.

---

## Key Features

- **Effortless Login Assistance:** Automatically fills the saved Username / ID and Password fields on the Hamare Shikshak login screen, reducing typing errors and daily friction.
- **Built for Accessibility:** Simple, high-contrast dark interface with large buttons, clear color-coded status indicators (`ACTIVE`, `PAUSED`, `INACTIVE`), and always-visible credential fields for easy checking.
- **One-Tap Pause & Resume:** Easily pause or resume the accessibility helper directly from the home screen without going into system settings.
- **Strictly Scoped:** The Accessibility Service only listens to `co.median.android.jrejze` and only fills empty fields when a login screen (password field + preceding username field) is detected.
- **Lightweight Release Builds:** Built with R8 code minification and resource shrinking for a small APK footprint.
- **Original App Untouched:** Works alongside the official Play Store version of Hamare Shikshak without modifying it.

---

## Requirements

- **Android 7.0 (API 24)** or higher
- Official **हमारे शिक्षक (Hamare Shikshak)** app (`co.median.android.jrejze`) installed

---

## Download & Installation

1. Open the [Releases](https://github.com/shivam1162/captcha-helper/releases) page and download the latest versioned APK (`catcha_v1.x.x.apk`).
2. Install the APK on the Android device (allow **Install unknown apps** when prompted).
3. Open **catcha**.

---

## One-Time Setup

1. Under **SAVED LOGIN CREDENTIALS**, enter the teacher's **Username / ID** and **Password**.
   - Both fields remain populated and visible after saving so you can verify them anytime.
   - Use the **Username** and **Password** switches below **SAVE CREDENTIALS** to control which field(s) are autofilled.
2. Tap **SAVE CREDENTIALS**.
3. Tap **ENABLE SERVICE** to open **System Accessibility Settings**.
4. Find **catcha** in the list of installed services and toggle it **ON**.
5. Return to **catcha** and confirm the status shows **`STATUS: ACTIVE`** in green.

## Daily Use

1. Open the **हमारे शिक्षक (Hamare Shikshak)** app as usual.
2. Your saved Username / ID and Password are filled in automatically on the login screen.
3. Review the screen, complete any remaining verification step required by the app, and tap **Login**.

---

## Controls

| Control | Action |
|---|---|
| **ENABLE SERVICE** | Opens Android Accessibility Settings when the service is off |
| **ON / PAUSED toggle** | Large switch to pause (`STATUS: PAUSED`) or resume (`STATUS: ACTIVE`) the entire helper |
| **System Accessibility Settings** | Shortcut back to Android Accessibility Settings |
| **SAVE CREDENTIALS** | Saves the entered Username / ID and Password on the device |
| **Username / Password toggles** | Turn autofill ON or OFF individually for Username and Password |

---

## Privacy & Data Storage

- **No external servers:** Catcha does not request internet permission and does not send credentials anywhere.
- **Local storage:** Credentials are stored locally inside the app's private Android `SharedPreferences` (`android:allowBackup="false"`, so they are not backed up off-device). Note that credentials are stored unencrypted inside app-private storage, so keep the device locked with a screen lock.
- **Targeted access:** The Accessibility Service is restricted exclusively to `co.median.android.jrejze` via [accessibility_service_config.xml](app/src/main/res/xml/accessibility_service_config.xml).

---

## Building & Automated Releases

Releases are built automatically via GitHub Actions ([build.yml](.github/workflows/build.yml)):

- Every push to `main` / `master` (or manual dispatch) automatically increments the patch version from the latest `v*.*.*` tag (e.g., `v1.0.0` → `v1.0.1` → `v1.0.2`).
- Pushes of a manual tag matching `v*` build that exact version.
- Gradle runs `assembleRelease` with R8 minification, resource shrinking, and English-only resource filtering, outputting a single versioned APK asset (`catcha_v1.x.x.apk`).

To build locally with Android Studio or Gradle (JDK 17, Android SDK 34):

```bash
./gradlew assembleRelease
```

---

## License & Support

*(Add your licensing, pricing, and support/contact details here before distribution.)*
