<p align="center">
  <img src="assets/teras-banner.svg" alt="Teras — Personal Life Command Center for Android" width="100%" />
</p>

<p align="center">
  <a href="https://github.com/DwikiIqbal/teras/releases/download/v1.1.0/teras-v1.1.0.apk"><img src="https://img.shields.io/badge/Download%20APK-v1.1.0-E8743B?style=for-the-badge&logo=android&logoColor=white" alt="Download APK v1.1.0" /></a>
  <a href="https://dwikiiqbal.github.io/teras/"><img src="https://img.shields.io/badge/Live%20Guide-GitHub%20Pages-231E1B?style=for-the-badge" alt="Live Guide & Gemini API Key Walkthrough" /></a>
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-E8743B?style=flat-square" alt="License: Apache 2.0" /></a>
  <img src="https://img.shields.io/badge/Android-API%2029%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android API 29+" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin & Jetpack Compose" />
  <img src="https://img.shields.io/badge/Mode-No--Server%20%2B%20Self--Hosted-557F61?style=flat-square" alt="No-Server + Self-Hosted" />
</p>

**Teras** is an open-source Android **Personal Life Command Center** built with Jetpack Compose. It brings together personal finance (`Duit`), tasks (`Tugas`), Google Keep-style notes (`Catatan`), multi-page PDF document scanning (`Arsip`), a contextual AI Agent (`Agent`), and a touch-first Windows **Remote Desktop** — all inside one calm *Siluet Studio* interface.

> **New in v1.1.0 — Works Straight on Your Phone (Zero Server Needed!)**
> Download [**`teras-v1.1.0.apk`**](https://github.com/DwikiIqbal/teras/releases/download/v1.1.0/teras-v1.1.0.apk), tap **"Mulai Tanpa Server"**, and use every on-device feature privately right away. Zero connection to any developer server, zero ads, zero trackers.
>
> - **Interactive Download & Setup Guide:** [https://dwikiiqbal.github.io/teras/](https://dwikiiqbal.github.io/teras/)
> - **2-Minute Free Gemini API Key Guide (BYOK):** [https://dwikiiqbal.github.io/teras/#gemini-key](https://dwikiiqbal.github.io/teras/#gemini-key)
> - **Windows Remote Desktop Setup Guide:** [https://dwikiiqbal.github.io/teras/#remote-desktop](https://dwikiiqbal.github.io/teras/#remote-desktop)

---

<p align="center">
  <img src="assets/teras-showcase.svg" alt="Teras Siluet Studio UI Showcase" width="100%" />
</p>

---

## Two Ways to Run Teras

You can pick either mode on first launch and switch anytime in **Settings (`Pengaturan`)**:

| Feature | Mode 1: On-Device Only (No Server) | Mode 2: Self-Hosted Server (Docker + Tailscale) |
| --- | :---: | :---: |
| **Setup time** | **10 seconds (install APK & go)** | ~10 min (`docker compose up`) |
| **Personal Finance (`Duit`)** — manual, quick-text (`"kopi 25rb"`), budgets, goals, investments, charts | **Yes (local JSON)** | **Yes (SQLite)** |
| **Auto-Capture Payment Notifications** (read-only, optional) | **Yes (on-device parser)** | **Yes (server parser + rules)** |
| **Tasks (`Tugas`)** with natural-date quick add | **Yes** | **Yes (+ Moodle/iCal auto-sync)** |
| **Keep-style Notes & Checklists (`Catatan`)** | **Yes** | **Yes** |
| **ML Kit PDF Scanner & Nested Folders (`Arsip`)** | **Yes (saved in phone storage)** | **Yes (saved on server)** |
| **Contextual AI Agent (`Agent`)** — Briefing, Duit Analysis, Tasks, Notes | **Yes (BYOK Free Gemini API Key)** | **Yes (24/7 Server Agent + Cron + Approvals)** |
| **Windows Remote Desktop** (Touchpad, Pinch-Zoom, `Space` & shortcuts, Clipboard, File Transfer) | **Yes (Direct via Tailscale / LAN)** | **Yes (1-tap from Home & Agent)** |
| **13 Light/Dark Palettes + 2D HSV Color Box + App Lock** | **Yes** | **Yes** |
| **Homelab Server Monitor & Receipt OCR** | — | **Yes** |

---

## Quick Start (No Server Required)

1. **Download the APK:** grab [`teras-v1.1.0.apk`](https://github.com/DwikiIqbal/teras/releases/download/v1.1.0/teras-v1.1.0.apk) from [GitHub Releases](https://github.com/DwikiIqbal/teras/releases/tag/v1.1.0) (Android 10+ / API 29+).
2. **Launch Teras** and tap **`Mulai Tanpa Server`** on the welcome screen.
3. *(Optional)* **Activate AI Agent for Free (BYOK):**
   - Open [Google AI Studio](https://aistudio.google.com/apikey), sign in with Google, and click **Create API key**.
   - Paste the key (`AIza...`) into the **Agent** tab or **Settings → Gemini API Key**.
   - Your key is encrypted with **AES-256-GCM in Android Keystore** and sent *only* directly from your phone to `generativelanguage.googleapis.com`.
   - Full visual walkthrough: [dwikiiqbal.github.io/teras/#gemini-key](https://dwikiiqbal.github.io/teras/#gemini-key).
4. *(Optional)* **Enable Payment Auto-Capture:** open **Settings → Notification access** and grant read-only access to Teras.

---

## Remote Desktop Setup Guide (Windows Laptop)

Teras ships with a full touch-first **Remote Desktop** viewer (gesture touchpad, hold right-click, 2-finger scroll, pinch-to-zoom, sticky `Ctrl`/`Alt`/`Shift`, dedicated **`Space`**, `Esc`, `Tab`, arrow keys, clipboard sync, and 100 MB file transfer). It works **with or without a Docker server**:

1. **Install [Tailscale](https://tailscale.com/download)** (free) on your Windows laptop and Android phone, logged into the same account.
2. **Run the one-time setup script** in an elevated PowerShell inside [`laptop-agent/`](laptop-agent/):
   ```powershell
   cd laptop-agent
   .\install_laptop.ps1 -LaptopSecret "choose-a-strong-secret" -VncToken "choose-a-vnc-token"
   ```
   This installs TightVNC hardened strictly to `127.0.0.1` (loopback-only, never exposed to Wi-Fi/internet) plus the authenticated WebSocket relay (`teras_laptop_agent.py`).
3. **Expose private TLS inside your own tailnet:**
   ```powershell
   & "C:\Program Files\Tailscale\tailscale.exe" serve --bg --https=8790 http://127.0.0.1:8790
   ```
4. **Connect from Teras:**
   - **No-Server Mode:** go to **Settings → Remote Desktop Laptop (Langsung)**, enter `wss://<your-laptop>.<your-tailnet>.ts.net:8790/vnc` and your `VncToken`, then tap **Buka Remote Desktop**.
   - **Self-Hosted Server Mode:** your laptop automatically sends heartbeats and appears 1-tap on **Ringkasan** and **Agent**.

Full visual guide: [dwikiiqbal.github.io/teras/#remote-desktop](https://dwikiiqbal.github.io/teras/#remote-desktop).

---

## Self-Hosted Server Setup (Optional)

If you want multi-device SQLite storage, automated LMS syncing, 24/7 Agent Crons, and homelab monitoring:

```bash
cd server
cp .env.example .env
# Edit .env and set PP_API_TOKEN (and optional keys)
docker compose up -d --build
```

Expose port `8000` over HTTPS (for example via `tailscale serve`), then open Teras → **Settings → Server** and enter your `https://` URL and Bearer token.

---

## Build From Source

```bash
# Android (JDK 17 + Android SDK 35)
cd android
./gradlew testDebugUnitTest assembleRelease

# Backend (Python 3.11+)
cd server
pip install -r requirements.txt
pytest
```

---

## Security & Privacy Guarantees

- **100% self-owned open source:** The published APK contains **zero** hardcoded developer servers, Tailscale hostnames, accounts, analytics, or telemetry. Every byte stays on your phone or your own server.
- **Strictly read-only finance design:** Reads notifications only from an explicit allowlist; zero bank credentials and zero transfer capability.
- **Android Keystore encryption:** Both server tokens, BYOK Gemini API keys, and direct VNC tokens are AES-256-GCM encrypted in `KeystoreSecretStore`, with `android:allowBackup="false"` and optional Biometric/PIN App Lock.
- **Fail-closed Agent tool gate ([`server/app/agent/gate.py`](server/app/agent/gate.py)):** Workspace path containment enforced on both reads and writes; destructive or unknown tools require explicit user approval.
- See [SECURITY.md](SECURITY.md) for reporting vulnerabilities.

---

## Documentation & License

- [Live Website & Setup Guides](https://dwikiiqbal.github.io/teras/)
- [DESIGN.md](DESIGN.md) — Siluet Studio v3 color tokens, typography, and component rules
- [PRODUCT.md](PRODUCT.md) — Product positioning, module map, and principles
- [CONTRIBUTING.md](CONTRIBUTING.md) — Local workflow, testing, and PR guidelines
- Licensed under **Apache License 2.0** — see [LICENSE](LICENSE).
- Created by [Dwiki Iqbal Khadafi](https://www.linkedin.com/in/dwiki-iqbal-khadafi-a9b801246).
