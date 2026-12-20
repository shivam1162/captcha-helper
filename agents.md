# Catcha (`CaptchaHelper`) — Technical & Agent Reference

Concise technical guide for working on this repository. Keep this file updated whenever architecture, storage, or CI/CD behavior changes.

---

## 1. Project Overview

- **App Name (Launcher):** `catcha`
- **Package / Application ID:** `com.hamara.helper`
- **Purpose:** Companion Android `AccessibilityService` app for **हमारे शिक्षक (Hamare Shikshak)** (`co.median.android.jrejze`) to assist elderly, partially blind, and differently-abled teachers with login.
- **Target App:** `co.median.android.jrejze` — a Median.co (GoNative) Android WebView wrapper loading `https://shikshak.educationportal3.in/`. Its login form HTML/CSS/JS is served remotely at runtime, not bundled inside the target APK.
- **Constraint:** Keep the official target app completely unmodified.

---

## 2. Tech Stack & Build Configuration

| Setting | Value | File |
|---|---|---|
| AGP | `8.2.2` | `build.gradle.kts` |
| Kotlin | `1.9.22` (`jvmTarget = "17"`) | `build.gradle.kts`, `app/build.gradle.kts` |
| Gradle | `8.5` (wrapper generated in CI) | `gradle/wrapper/gradle-wrapper.properties`, `.github/workflows/build.yml` |
| JDK | `17` (Temurin in CI) | `app/build.gradle.kts`, `.github/workflows/build.yml` |
| `compileSdk` / `targetSdk` | `34` | `app/build.gradle.kts` |
| `minSdk` | `24` (Android 7.0) | `app/build.gradle.kts` |
| Dependencies | `androidx.core:core-ktx:1.12.0`, `androidx.appcompat:appcompat:1.6.1`, `com.google.android.material:material:1.11.0` | `app/build.gradle.kts` |
| Gradle flags | `android.useAndroidX=true`, `android.nonTransitiveRClass=true`, `kotlin.code.style=official` | `gradle.properties` |

### Dynamic Versioning & Release Shrinking (`app/build.gradle.kts`)
- `versionCode` reads `-PappVersionCode` (defaults to `1`).
- `versionName` reads `-PappVersionName` (defaults to `"1.0.0"`).
- `resourceConfigurations += listOf("en")` removes unused non-English library translations.
- `buildTypes.release`:
  - `isMinifyEnabled = true` (R8 code shrinking & optimization)
  - `isShrinkResources = true` (strips unused drawables/resources)
  - `signingConfig` uses a persistent `release` keystore when `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` are set, and falls back to `signingConfigs.getByName("debug")` otherwise (producing a directly installable APK without requiring secrets).
  - Uses `proguard-android-optimize.txt` + `app/proguard-rules.pro` (minimal; AAPT2 and AndroidX consumer rules handle manifests/views automatically).

---

## 3. Repository Structure

```
.
├── .github/workflows/build.yml          # Automated versioned release APK CI & GitHub Release
├── .gitignore                           # Ignores build outputs, IDE files, local.properties, local/
├── README.md                            # User-facing overview, setup, and release docs
├── agents.md                            # This technical reference
├── build.gradle.kts                     # Root plugin versions (AGP 8.2.2, Kotlin 1.9.22)
├── settings.gradle.kts                  # Single module (:app), Google + Maven Central repos
├── gradle.properties                    # AndroidX & non-transitive R flags
├── gradle/wrapper/gradle-wrapper.properties
└── app/
    ├── build.gradle.kts                 # App module config, release shrinking, dynamic version props
    ├── proguard-rules.pro               # Custom R8 rules placeholder
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/hamara/helper/
        │   ├── MainActivity.kt              # Setup UI, service status/pause toggle, credential form
        │   ├── CredentialHelper.kt          # CredentialStore + CredentialAutofillHelper
        │   └── CaptchaAccessibilityService.kt # AccessibilityService entry point
        └── res/
            ├── layout/activity_main.xml # ScrollView dark Material layout (status + credentials + battery cards)
            ├── mipmap-*/                # Launcher icons (mdpi through xxxhdpi, standard + round)
            ├── values/                  # colors.xml, strings.xml, themes.xml
            └── xml/accessibility_service_config.xml
```

- `local/` is gitignored and reserved for local reference assets (never commit it).

---

## 4. App Architecture & Components

### `AndroidManifest.xml`
- `android:allowBackup="false"` — prevents credentials/prefs from being backed up off-device.
- Declares `android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (so the app can ask Android to exempt it from Doze/battery killing). No `INTERNET` or other runtime permissions requested.
- Declares:
  - `.MainActivity` (`exported="true"`, `MAIN` / `LAUNCHER`)
  - `.CaptchaAccessibilityService` (`exported="true"`, `permission="android.permission.BIND_ACCESSIBILITY_SERVICE"`, metadata pointing to `@xml/accessibility_service_config`).

### `accessibility_service_config.xml`
- `android:packageNames="co.median.android.jrejze"` — OS only delivers events from Hamare Shikshak.
- `android:accessibilityEventTypes="typeWindowStateChanged|typeWindowContentChanged"`
- `android:accessibilityFlags="flagDefault|flagIncludeNotImportantViews|flagRetrieveInteractiveWindows"`
- `android:canRetrieveWindowContent="true"`

### `MainActivity.kt` & `activity_main.xml`
- Theme: `Theme.MaterialComponents.NoActionBar`, dark background (`#0A0A0A`), card background (`#181818`), accents `#E50914` (inactive/pause), `#00E676` (active/save), `#FFB300` (paused).
- Root layout is a `ScrollView` (`fillViewport="true"`) so inputs remain accessible on smaller screens and when the keyboard is open.
- **Service Control Card (`cardControl`):**
  - Checks active state via `AccessibilityManager.getEnabledAccessibilityServiceList(FEEDBACK_ALL_MASK)`.
  - Reads/writes `is_paused` boolean in `SharedPreferences("captcha_helper_prefs")`.
  - Inactive → opens `Settings.ACTION_ACCESSIBILITY_SETTINGS`.
  - Active/Paused → hides `btnEnableService` and shows a large `SwitchMaterial` toggle (`switchMasterToggle` in `layoutMasterToggle`, `1.8×` scale with crisp separate label `tvMasterToggleLabel`) that toggles `is_paused` and refreshes card stroke/status colors; secondary link opens system accessibility settings.
- **Saved Credentials Card (`cardCredentials`):**
  - `etUsername` and `etPassword` (`TextInputEditText` inside outlined `TextInputLayout`; password uses `textVisiblePassword|textNoSuggestions` so it stays visible without a toggle icon).
  - On `onCreate`, pre-fills `etUsername` and `etPassword` independently from `CredentialStore.getSavedUsername(this)` / `getSavedPassword(this)`.
  - On `SAVE CREDENTIALS`, saves whichever fields are provided (requiring at least the enabled field(s)) via `CredentialStore.saveCredentials(...)`, and **intentionally keeps both fields populated** (password is not cleared from the UI).
  - Includes two compact `SwitchMaterial` toggles (`switchAutofillUsername`, `switchAutofillPassword`, both ON by default) persisted in `credential_helper_prefs`; each field is autofilled only when its toggle is ON.
- **Keep Alive / Battery Card (`cardBattery`):**
  - Checks `PowerManager.isIgnoringBatteryOptimizations(packageName)` on every `onResume()`.
  - Shows **ALLOW UNRESTRICTED** button when optimized (launches `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` with fallback to `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` / App Info), plus an App Info shortcut (`ACTION_APPLICATION_DETAILS_SETTINGS`) for OEM-specific Autostart / battery settings.

### `CredentialStore` (`CredentialHelper.kt`)
- Singleton `object` using plain app-private `SharedPreferences` (`"credential_helper_prefs"`, `Context.MODE_PRIVATE`).
- **Keys:** `username`, `password`.
- Also removes legacy keys (`enc_username`, `enc_password`) from an earlier Android Keystore build whenever saving or clearing.
- **Intentional design decision:** Credentials are stored unencrypted inside app-private storage (with `allowBackup="false"`) per owner requirement. Do not re-add Keystore encryption unless explicitly requested.

### `CredentialAutofillHelper` (`CredentialHelper.kt`)
- Instantiated in `CaptchaAccessibilityService` with `TARGET_PACKAGE`.
- Forcefully enforces saved credentials while the service is active (not paused):
  1. Verifies `rootNode.packageName?.toString() == targetPackage`.
  2. Throttles tree scans to `250 ms` (`SCAN_THROTTLE_MS`) and applies a `600 ms` per-field write cooldown (`WRITE_COOLDOWN_MS`).
  3. Collects visible, enabled editable nodes (`isEditable` or class name containing `EditText`) and recycles non-kept nodes on API <33.
  4. Strictly matches login screens: requires **exactly 1** password field (`isPassword`, password `inputType`, or hint/description containing `"password"` / `"पासवर्ड"`) with at least 1 preceding non-password editable node, and aborts via `hasNonLoginIndicator` if a short visible label/description/hint indicates a logged-in screen (`Logout`, `Sign Out`, `लॉग आउट`) or a reset/OTP screen (`new password`, `confirm password`, `enter otp`, `verify otp`, `नया पासवर्ड`, `कन्फर्म पासवर्ड`, `ओटीपी दर्ज`, `ओटीपी सत्यापित`) — intentionally excluding `पासवर्ड रीसेट` / `reset password` since that button appears on the login screen itself.
  5. Picks the preceding node matching username keywords (`user`, `id`, `email`, `mobile`, `code`, `employee`, `यूज़र`, `आईडी`, `नाम`, etc.), falling back to the nearest preceding non-password field.
  6. Checks `autofill_username` / `autofill_password` toggles and loads `getSavedUsername` / `getSavedPassword` independently only after confirming a login screen is visible.
  7. **Username:** whenever effective text (ignoring API 26+ `isShowingHintText` and text equal to `hintText`) differs from the saved username, clears existing text first and writes the saved username.
  8. **Password:** replaces on first sighting of the login screen or if the saved password changed (`lastEnforcedPassword != expectedPassword`), whenever empty, whenever unmasked text differs, or whenever masked text length differs from the saved password. Caps consecutive empty-after-write retries (`MAX_EMPTY_AFTER_WRITE = 2`) to prevent loops on WebViews that hide password text completely.
  9. `forceSetNodeText` clears existing text (`""`) first when non-empty, writes via `ACTION_SET_TEXT`, and falls back to `ACTION_FOCUS` + select-all (`ACTION_SET_SELECTION`) + `ACTION_SET_TEXT`. Never logs credential values.
  10. Resets screen state when leaving the login screen.

### `CaptchaAccessibilityService.kt`
- Entry point for accessibility events from `co.median.android.jrejze`.
- Early-returns if `event == null`, `is_paused == true` in `captcha_helper_prefs`, `event.packageName != TARGET_PACKAGE`, or `rootInActiveWindow == null`.
- Calls `credentialAutofillHelper.tryFillCredentials(this, rootNode)` and then runs the existing `processScreen(rootNode)` logic.

### `SharedPreferences` Files
| File Name | Keys | Purpose |
|---|---|---|
| `captcha_helper_prefs` | `is_paused` (Boolean) | Pause/resume toggle shared between `MainActivity` and `CaptchaAccessibilityService` |
| `credential_helper_prefs` | `username`, `password` (String), `autofill_username`, `autofill_password` (Boolean) | Saved login credentials & per-field autofill toggles (`enc_*` legacy keys cleaned up on write) |

---

## 5. CI/CD & Release Pipeline (`.github/workflows/build.yml`)

- **Triggers:**
  - `push` to `main` / `master` (ignores `*.md` and `**/*.md` so docs-only commits do not trigger builds)
  - `push` of tags matching `v*` (`paths-ignore` is not evaluated on tag pushes)
  - `workflow_dispatch`
- **Checkout:** `actions/checkout@v4` with `fetch-depth: 0` (required to read all git tags).
- **Automatic Iterative Versioning:**
  - Tag push (`refs/tags/v*`): uses the pushed tag verbatim (`RELEASE_TAG=${GITHUB_REF_NAME}`).
  - Branch push / manual run: reads latest `v[0-9]*.[0-9]*.[0-9]*` tag (`git tag -l ... --sort=-v:refname | head -n1`) and increments `PATCH` (`v1.0.0` → `v1.0.1` → `v1.0.2` …). Defaults to `1.0.0` if no semver tag exists.
  - Computes `APP_VERSION_CODE = MAJOR * 10000 + MINOR * 100 + PATCH`.
- **Build & Artifact Naming:**
  - Generates wrapper (`gradle wrapper --gradle-version 8.5`) and runs `./gradlew assembleRelease -PappVersionCode=... -PappVersionName=... --stacktrace --no-daemon`.
  - Uses `mv` (not `cp`) to rename `app-release.apk` → `app/build/outputs/apk/release/catcha_${RELEASE_TAG}.apk` so only one APK exists.
  - Uploads **only** `catcha_v1.x.x.apk` to both:
    - Workflow Artifact (`Hamara-Captcha-Helper-APK`)
    - GitHub Release Assets (`Catcha Helper ${RELEASE_TAG}` via `softprops/action-gh-release@v2`).
- **Loop prevention:** Tags created by `GITHUB_TOKEN` do not re-trigger workflows.
- **Tip for workflow-only edits:** Include `[skip ci]` in the commit message when editing `.github/workflows/build.yml` or docs alongside non-`.md` files if you don't want a release build triggered.

---

## 6. Local Development & Known Gotchas

- **Building locally:** Requires JDK 17, Android SDK 34, and either Android Studio or Gradle 8.5 (`gradlew` is not checked into git; CI generates it on the fly).
- **Signing rotation in CI:** If GitHub Secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) are configured, CI decodes the persistent keystore into `$RUNNER_TEMP/release.keystore` for consistent in-place upgrades and deletes it afterward. Without those secrets, CI falls back to ephemeral debug signing (which may require uninstalling before installing a newer build).
- **Node recycling:** Accessibility tree traversal (`getChild(i)`) does not call `recycle()`; this is a no-op on API 33+ and harmless on modern devices, though worth noting for API 24–32.
