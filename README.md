# ScreenTime Guard — Fire TV Stick Parental Control

Automatically tracks YouTube watching time on your Amazon Fire TV Stick and blocks it after **1 hour** (configurable) until a parent approves more time **strictly from their phone over home Wi-Fi** — no PIN is ever shown or entered on the TV screen.

## Features

- **YouTube auto-detected** (`com.amazon.firetv.youtube`, `com.google.android.youtube.tv`, YouTube Kids, SmartTube) — plus toggle any other installed app from your phone.
- **Both Parents Supported (e.g. Mom & Dad):** Each parent gets their own named profile and separate PBKDF2 password, both phones stay signed in at the same time, and you can add the second parent with a **15-minute single-use invite code** (or directly). The TV banner and Activity log show who approved time (e.g., *"Mom added +30 minutes!"*).
- **Phone-Only Parent Approval (no PIN on TV):** After 1 hour, the TV displays a friendly *"Time's Up!"* lock screen with a QR code. Kids can press **"Ask Parent for More Time"** or **"Go to Home Screen"**, with no PIN pad on TV.
- **One-Tap Actions on Your Phone**: `+30 min`, `+1 hour`, `Unlock Rest of Day`, `Lock Now`, `Reset Session Timer`.
- **Anti-Bypass**:
  - Watch time & lock state persist across reboots/unplugging.
  - Optional **Protect Fire TV Settings** toggle prevents kids from force-stopping or uninstalling the app (with a temporary 10-minute parent unlock button).
  - Auto-starts on Fire TV reboot (`BootReceiver`).
  - Only counts time while the TV screen is awake (sleep mode doesn't burn watch time).
- **Extras**: 5-minute warning pill before lock, optional Bedtime Quiet Hours, optional Daily Max Cap, Activity Log.
- **Security**: Salted PBKDF2-HMAC-SHA256 password hashing, HttpOnly SameSite=Strict session cookies, CSRF tokens, rate limiting on wrong passwords, zero external cloud/servers.

---

## Option 1: Install via ADB (Recommended — Easiest & Grants Permissions Automatically)

1. On your Fire TV Stick, go to **Settings → My Fire TV → Developer Options** and enable **ADB Debugging**.
2. Find your Fire TV IP address at **Settings → My Fire TV → About → Network** (e.g., `192.168.1.42`).
3. Run the setup script from your computer on the same Wi-Fi:
   - **macOS / Linux**:
     ```bash
     chmod +x setup.sh
     ./setup.sh 192.168.1.42
     ```
   - **Windows**:
     ```bat
     setup.bat 192.168.1.42
     ```
4. Accept the *"Allow USB debugging?"* prompt on your TV (check **Always allow**).

---

## Option 2: Install Using the "Downloader" App on Fire TV

1. Install **Downloader by AFTVnews** from the Amazon Appstore on your Fire TV.
2. Enable **Settings → My Fire TV → Developer Options → Install Unknown Apps → Downloader (ON)**.
3. Host the compiled APK (`ScreenTimeGuard.apk`) at a direct HTTPS download URL (for example, a GitHub Release on your own account), then go to **https://go.aftvnews.com** and paste that URL to generate a short **5–6 digit Downloader code**.
4. Open **Downloader** on Fire TV, enter the short code (or full URL), click **Go**, then click **Install**.
5. Because Fire OS hides **Usage Access** and **Display Over Other Apps** toggles in some TV versions, run these two commands once from a computer (or mobile ADB app like *Bugjaeger*) so the app can detect YouTube and display the lock screen:
   ```bash
   adb connect <FIRE_TV_IP>:5555
   adb shell appops set com.screentime.firetv GET_USAGE_STATS allow
   adb shell appops set com.screentime.firetv SYSTEM_ALERT_WINDOW allow
   adb shell dumpsys deviceidle whitelist +com.screentime.firetv
   ```

---

## First-Time Pairing (Takes 30 Seconds)

1. Open **ScreenTime Guard** on your Fire TV Stick.
2. You'll see a **QR Code**, a local URL (like `http://192.168.1.42:8080`), and a **6-digit one-time setup code**.
3. On your phone (connected to the same home Wi-Fi), scan the QR code or open the URL.
4. Enter the 6-digit code and create your **Parent Password**.
5. Done! The setup code disappears permanently from the TV screen. Bookmark the phone URL so you can approve more time with one tap anytime.

---

## Building from Source

```bash
gradle assembleRelease
```

The signed APK is generated at `app/build/outputs/apk/release/app-release.apk`.
