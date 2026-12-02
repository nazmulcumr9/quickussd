# QuickDial USSD (Android APK)

Automated Direct & Multi-Step USSD Dialer with Smart Word Extraction, Encrypted Saved PIN, and Manual PIN Popup Overlay.

## How to Build the APK on GitHub
1. Create a new repository on GitHub.
2. Upload/extract all files from this ZIP directly into the repository root (make sure `.github/workflows/build-apk.yml` is included).
3. Go to the **Actions** tab in your GitHub repository.
4. Click the **Build Android APK** workflow run -> wait ~2 minutes -> download **QuickDial-USSD-APK** from the **Artifacts** section.
5. Unzip and install `app-debug.apk` on your Android phone.

## First-Time Setup on Phone
1. Open **QuickDial USSD** -> tap **Settings** (gear icon).
2. Tap **Enable Accessibility Service** -> turn on **QuickDial USSD Engine**.
3. Tap **Allow Popup Over Apps** (needed if you use Manual PIN/Reply Popup).
4. Optionally save your encrypted PIN and adjust reply delay (default `800ms`).
