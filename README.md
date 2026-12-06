<p align="center">
  <img src="docs/assets/logo.png" width="112" height="112" alt="PennyMere logo">
</p>

<h1 align="center">PennyMere</h1>

<p align="center">
  <b>Know where every rupee goes, before it's gone.</b><br>
  A free money tracker for Android that catches your UPI payments, warns you before bills, and works offline.
</p>

<p align="center">
  <a href="https://pennymere.pages.dev"><b>Website</b></a> ·
  <a href="https://github.com/itripathiharsh/LedgerFlow/releases/download/v2.3.0/PennyMere-v2.3.0.apk"><b>Download the APK</b></a> ·
  <a href="#help-and-feedback"><b>Help &amp; feedback</b></a>
</p>

<p align="center">
  <img alt="Version" src="https://img.shields.io/github/v/release/itripathiharsh/LedgerFlow?label=version&color=02595A">
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-10B981">
  <img alt="Price: free" src="https://img.shields.io/badge/price-free-10B981">
  <img alt="Works offline" src="https://img.shields.io/badge/works-offline-02595A">
</p>

<p align="center">
  <img src="docs/assets/screens/home.jpg" width="200" alt="Home screen with net worth and payments to review">
  <img src="docs/assets/screens/forecast.jpg" width="200" alt="Forecast of where the month is heading">
  <img src="docs/assets/screens/spending.jpg" width="200" alt="Spending by category">
  <img src="docs/assets/screens/split.jpg" width="200" alt="Splitting a bill with friends">
</p>
<p align="center"><sub>Screens show sample data.</sub></p>

---

## Why PennyMere

Most money apps want your bank login or your SMS. PennyMere needs neither. It keeps your money on your phone, notices the payments you make, and asks you once before saving them.

- **Catches your payments.** Pay with any UPI app and PennyMere picks it up from the payment alert, suggests a category, and waits for one tap to confirm.
- **Warns you before it's too late.** Card bills, EMIs, premiums, subscriptions and SIPs, with reminders before they're due.
- **Shows where your month is heading.** A forecast of your balance after the bills, so you know early if it's going to be tight.
- **Finds repeating charges.** Subscriptions and SIPs are spotted for you, with an offer to remind you before the next one.
- **Splits bills.** Split with friends, then pay or ask for money through your UPI app or a QR code.
- **Shopping lists with voice.** Say "2 kg atta and a bread" and it's on the list. Turn the list into an expense when you're done.
- **Budgets and challenges.** Set limits per category and take on spending challenges.
- **Widgets.** Check your balance and add an expense from the home screen.
- **English and Hindi.** Reminders can speak Hinglish, Hindi or English, with a sense of humour or plain.

## Private by design

- **No bank login.** PennyMere never asks for bank passwords or connects to your bank.
- **No SMS access.** Payment detection reads payment alerts on the phone only, and only if you turn it on.
- **Works offline.** Everything works without internet. It's only used for currency rates, update checks, optional cloud sync and an anonymous daily usage count.
- **Anonymous usage count.** Once a day the app sends its version, language and Android version with a random id, so we know how many people use it. Never your name, email, money or records. Turn it off in Settings → Privacy and security.
- **Your backups, your folder.** Automatic copies go to a folder you pick, with an optional password.
- **App lock.** Fingerprint or PIN, and one tap to hide amounts when someone's looking.

## Download

PennyMere is free, with no account to create. It needs Android 8.0 or newer.

**[Download PennyMere](https://github.com/itripathiharsh/LedgerFlow/releases/download/v2.3.0/PennyMere-v2.3.0.apk)** (`v2.3.0`), also on the [website](https://pennymere.pages.dev).

1. Open the link on your Android phone and download the APK.
2. Allow installing apps from your browser when Android asks.
3. Open PennyMere. New versions arrive inside the app: you'll be asked before anything installs.

Already using LedgerFlow? PennyMere is the same app with a new name. Update from inside the app and everything stays as it was.

<details>
<summary>Release details and checksum</summary>

| | |
| --- | --- |
| Version | `2.3.0` (`versionCode: 24`) |
| APK File Size | `7,691,518` bytes (~`7.34 MiB`) |
| APK SHA-256 | `b19ab4a7359c90ed4170954f630a92d9c83679265a342552005a6b8a550564d0` |
| Signing certificate SHA-256 | `40413065bb787030d0bdc97f3afda5c9e3017b2adb5ec07fc502e376defb02a0` |
| App ID | `com.ledgerflow.app` |

Every in-app update is checked against this signing certificate and the file's SHA-256 before it installs. To check a download yourself:

```bash
sha256sum PennyMere-v2.3.0.apk
# Expected: b19ab4a7359c90ed4170954f630a92d9c83679265a342552005a6b8a550564d0
```

All versions: [Releases](https://github.com/itripathiharsh/LedgerFlow/releases).

</details>

## Help and feedback

Found a bug, have an idea, or a question? Email **[harsh.tripathi.cs@gmail.com](mailto:harsh.tripathi.cs@gmail.com)**.

In the app, open **Settings → Help & feedback**. It starts the email for you with your app version and phone model filled in, so the problem is easier to fix.

## For developers

How the app, backend and sync are built, and how to run them locally: [DEVELOPMENT.md](DEVELOPMENT.md). How releases are made: [WORKFLOW.md](WORKFLOW.md).

---

<p align="center"><sub>© 2026 PennyMere</sub></p>
