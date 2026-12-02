# QuickDial USSD v2 (Android APK)

Hybrid Silent Direct & Multi-Step USSD Dialer with Smart Word Count Extraction, Encrypted Saved PIN, Manual PIN Popup, and Dialing Popup Hider.

## What's New in v2
- **Hide the Dialing Pop-up Screen (Settings):**
  - **Direct Dialers:** Uses `TelephonyManager.sendUssdRequest()` to grab the balance 100% silently in the background (no system popup, no Accessibility needed).
  - **Multi-Step Reply Dialers:** Displays a clean dark shield overlay over the system USSD dialog while automating replies/PINs, revealing only your custom PIN popup if manual input is configured.
- **Word Count Grabber:** Grabs **N consecutive words** before or after your anchor word (e.g., anchor `is` + After + `2` words on `"Your balance is 250.50 Tk"` returns `"250.50 Tk"`).
