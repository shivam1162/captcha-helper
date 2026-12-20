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
  - `isShrinkResources = true` (strips unused drawables/resources, including duplicate unused PNGs)
  - `signingConfig = signingConfigs.getByName("debug")` (produces a directly installable APK without requiring a GitHub keystore secret)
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
        │   ├── CredentialStore.kt           # Plain app-private SharedPreferences storage
        │   ├── CredentialAutofillHelper.kt  # Login-screen detection & username/password autofill
        │   └── CaptchaAccessibilityService.kt # AccessibilityService entry point
        └── res/
            ├── drawable/                # cat_logo.png (used); cat.png & ic_cat_header.png (unused duplicates)
            ├── layout/activity_main.xml # ScrollView dark Material layout (status card + credentials card)
            ├── mipmap-*/                # Launcher icons (mdpi through xxxhdpi, standard + round)
            ├── values/                  # colors.xml, strings.xml, themes.xml
            └── xml/accessibility_service_config.xml
```

- `local/` is gitignored and reserved for local reference assets (never commit it).

---

## 4. App Architecture & Components

### `AndroidManifest.xml`
- `android:allowBackup="false"` — prevents credentials/prefs from being backed up off-device.
- No `INTERNET` or other runtime permissions requested.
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
  - Active/Paused → toggles `is_paused` and refreshes card stroke/status colors; secondary link opens system accessibility settings.
- **Saved Credentials Card (`cardCredentials`):**
  - `etUsername` and `etPassword` (`TextInputEditText` inside outlined `TextInputLayout`; password has `endIconMode="password_toggle"`).
  - On `onCreate`, pre-fills **both** `etUsername` and `etPassword` from `CredentialStore.getCredentials(this)`.
  - On `SAVE CREDENTIALS`, validates non-empty fields, saves via `CredentialStore.saveCredentials(...)`, and **intentionally keeps both fields populated** (password is not cleared from the UI).
  - On `CLEAR SAVED`, clears `CredentialStore` and both inputs; button is visible only when credentials are saved.

### `CredentialStore.kt`
- Singleton `object` using plain app-private `SharedPreferences` (`"credential_helper_prefs"`, `Context.MODE_PRIVATE`).
- **Keys:** `username`, `password`.
- Also removes legacy keys (`enc_username`, `enc_password`) from an earlier Android Keystore build whenever saving or clearing.
- **Intentional design decision:** Credentials are stored unencrypted inside app-private storage (with `allowBackup="false"`) per owner requirement. Do not re-add Keystore encryption unless explicitly requested.

### `CredentialAutofillHelper.kt`
- Instantiated in `CaptchaAccessibilityService` with `TARGET_PACKAGE`.
- Safety & scoping checks:
  1. Verifies `rootNode.packageName?.toString() == targetPackage`.
  2. Enforces a 3.5-second cooldown (`FILL_COOLDOWN_MS = 3500L`) **only after** a fill succeeds (so initial page-load events before inputs exist don't consume the cooldown).
  3. Loads `CredentialStore.getCredentials(context)`; returns early if unset.
  4. Collects editable nodes (`isEditable` or class name containing `EditText`) that are both `isVisibleToUser` and `isEnabled`. Requires `>= 2` nodes.
  5. Requires a password field (`isPasswordField`) at index `>= 1` so autofill only triggers on login screens, not post-login forms:
     - Checks `node.isPassword`
     - Checks `node.inputType` variation bits (`TYPE_TEXT_VARIATION_PASSWORD`, `TYPE_TEXT_VARIATION_WEB_PASSWORD`, `TYPE_TEXT_VARIATION_VISIBLE_PASSWORD`, `TYPE_NUMBER_VARIATION_PASSWORD`)
     - Fallback checks `hintText` (API 26+) and `contentDescription` for `"password"` or `"पासवर्ड"`.
  6. Picks the nearest preceding non-password editable node as `usernameNode`.
  7. Fills each field independently only if empty (`text` empty, or API 26+ `isShowingHintText == true`).
  8. Uses `ACTION_SET_TEXT`; if that returns `false`, retries after `ACTION_FOCUS`. Never logs credential values.

### `CaptchaAccessibilityService.kt`
- Entry point for accessibility events from `co.median.android.jrejze`.
- Early-returns if `event == null`, `is_paused == true` in `captcha_helper_prefs`, `event.packageName != TARGET_PACKAGE`, or `rootInActiveWindow == null`.
- Calls `credentialAutofillHelper.tryFillCredentials(this, rootNode)` and then runs the existing `processScreen(rootNode)` logic.

### `SharedPreferences` Files
| File Name | Keys | Purpose |
|---|---|---|
| `captcha_helper_prefs` | `is_paused` (Boolean) | Pause/resume toggle shared between `MainActivity` and `CaptchaAccessibilityService` |
| `credential_helper_prefs` | `username`, `password` (String) | Saved login credentials (`enc_*` legacy keys cleaned up on write/clear) |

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
- **Signing rotation in CI:** Because `buildTypes.release` uses `signingConfigs.getByName("debug")` and GitHub Actions runners generate a fresh debug keystore per run, installing a newer CI-built APK over an older one on a phone may require uninstalling first if signatures differ. For seamless in-place upgrades, configure a persistent release keystore in GitHub Secrets.
- **Node recycling:** Accessibility tree traversal (`getChild(i)`) does not call `recycle()`; this is a no-op on API 33+ and harmless on modern devices, though worth noting for API 24–32.
- **Duplicate drawables:** `app/src/main/res/drawable/cat.png` and `ic_cat_header.png` are byte-identical unused copies of `cat_logo.png`; R8 resource shrinking strips them from release APKs automatically.
