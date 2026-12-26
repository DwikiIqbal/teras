<p align="center">
  <img src="assets/teras-banner.svg" alt="Teras — AI-Assisted Personal Finance & Productivity Hub" width="100%" />
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-E8743B?style=flat-square" alt="License: Apache 2.0" /></a>
  <img src="https://img.shields.io/badge/Android-API%2029%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android API 29+" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin & Jetpack Compose" />
  <img src="https://img.shields.io/badge/Backend-FastAPI%20%2B%20SQLite-009688?style=flat-square&logo=fastapi&logoColor=white" alt="FastAPI" />
  <img src="https://img.shields.io/badge/Tests-449%20Unit%20Tests-557F61?style=flat-square" alt="449 Unit Tests" />
</p>

**Teras** is a self-hosted Android **Personal Finance & Productivity Hub** built with Jetpack Compose and FastAPI. It tracks spending passively by reading transaction notifications and receipts (strictly read-only — zero payment access), organizes tasks, Keep-style notes, and multi-page scanned PDFs, and ties every daily workflow together through a **contextual 1-tap AI Agent** — plus optional touch-first Remote Desktop and Homelab Server monitoring.

---

<p align="center">
  <img src="assets/teras-showcase.svg" alt="Teras Siluet Studio UI Showcase" width="100%" />
</p>

---

## Why Teras?

Most personal finance apps demand tedious manual entry or hand over bank credentials to third-party aggregators. Meanwhile, tasks, notes, scanned documents, and AI assistants live in five separate apps that never share context.

Teras keeps everything on **your own server** with four design guarantees:
- **Zero manual logging** wherever an Android payment notification or receipt exists.
- **Strictly read-only** toward financial apps — it reads notifications, never transfers money.
- **Contextual AI, not another blank chatbox** — invoke the Agent 1-tap directly from your spending summary, tasks, notes, or PDF documents.
- **Expressive & accessible UI** — *Siluet Studio v3* with 13 dual-mode Light/Dark palettes, a native 2D HSV Color Box, guaranteed **WCAG AA (≥ 4.5:1)** contrast, and a toggle back to *Klasik (v2)* anytime.

---

## Key Features

### 1. Passive Personal Finance (`Ringkasan`, `Duit`, `Investasi`, `Target`)
- **Read-only notification & receipt capture:** Offline-first Room outbox syncs transaction notifications and shared receipt screenshots to your server automatically.
- **Smart categorization & transfers:** Auto-categorizes transactions, remembers merchant corrections, and separates own-wallet transfers from true spending.
- **Budgets, goals & portfolio:** Half-sun spending arc, monthly category limits, savings targets, quick type filters (`Semua` / `Keluar` / `Masuk` / `Transfer`), and a consolidated Investment portfolio hero.

### 2. Daily Productivity & Archive (`Tugas`, `Catatan`, `Arsip`)
- **Tasks (`Tugas`):** Aggregates deadlines from LMS (Moodle Security Key / iCal) and natural-language quick entries with urgent/active/done summary tiles and source filters.
- **Keep-style Notes (`Catatan`):** Full-screen mobile note & checklist editor with live pastel/dark color canvas, inline `+ Item daftar`, labels, pin/archive, auto-save on back, and 2-column grid/list toggle.
- **PDF Document Scanner (`Arsip`):** ML Kit multi-page scanner, nested folder tree, folder search, and built-in PDF viewer.

### 3. Contextual 1-Tap AI Agent (`Agent`)
Invoke your self-hosted Agent directly from daily screens:
- **Ringkasan → `Briefing`:** Daily priority briefing combining open deadlines, budget pace, and laptop status.
- **Duit → `Analisis periode ini`:** Period spending/income summary & top categories sent straight to Agent.
- **Tugas → `Bantu kerjakan di Agent`:** Passes task details into an Agent session.
- **Catatan → `Olah di Agent`:** One-tap *Ringkas*, *Rapikan teks*, or *Jadi daftar tugas* from the note toolbar.
- **Arsip PDF → `Rangkum`:** Summarize scanned documents from the viewer.
- Native Compose **Markdown & code-block renderer** with one-tap Copy, session Pin/Rename/Delete, and inline **risk-gated tool approvals**.

### 4. Siluet Studio v3 & Native 2D Color Box
- **13 curated dual-mode Light & Dark combos** across *Editorial*, *Earthy*, and *Modern*.
- **Native 2D HSV Color Box** (zero third-party picker dependencies) with live WCAG contrast badge — pick any single accent to synthesize harmonious Light & Dark themes, or customize all 4 color slots manually.

### 5. Bonus Companion Tools
- **Remote Desktop (`Remote Layar`):** Gesture touchpad (tap click, hold right-click, 2-finger scroll & pinch-zoom), clipboard sync, file transfer, sticky modifiers, and `Space` / shortcut keys over Tailscale.
- **Homelab Server Monitor:** CPU/RAM/disk/service controls tucked cleanly inside `Pengaturan`.

---

## Architecture

```mermaid
flowchart LR
    subgraph Android["Android App (Kotlin · Jetpack Compose · Material 3)"]
        NL["Notification Listener\n(Read-Only + Outbox)"]
        UI["Siluet Studio UI\nDuit · Tugas · Catatan · Arsip · Agent"]
        RD["Remote Desktop\nTouchpad + WebSocket VNC"]
    end

    subgraph Server["Self-Hosted Backend (FastAPI · SQLAlchemy · SQLite)"]
        API["REST & SSE API\n(Bearer Token Auth)"]
        GATE["Fail-Closed Agent Gate\n(Workspace Containment + Approvals)"]
        DB["SQLite + PDF Storage"]
    end

    subgraph Laptop["Optional Laptop Companion (Python)"]
        COMP["Tailscale VNC Proxy + Heartbeat"]
    end

    NL -->|HTTPS| API
    UI -->|HTTPS / SSE| API
    API --> DB
    API --> GATE
    RD -->|Tailscale WSS| COMP
    COMP -->|Heartbeat| API
```

---

## Quick Start

### Prerequisites
- **Android:** JDK 17, Android SDK 35
- **Server:** Docker & Docker Compose (or Python 3.11+)
- **Network:** HTTPS reverse proxy (e.g., `tailscale serve`)

### 1. Run the Self-Hosted Server
```bash
cd server
cp .env.example .env
# Edit .env and set PP_API_TOKEN and optional keys
docker compose up -d --build
```

### 2. Build & Test the Android App
```bash
cd android
./gradlew testDebugUnitTest assembleDebug
```
The debug APK is generated at `android/app/build/outputs/apk/debug/app-debug.apk`. Install it on your device, grant Notification Access (read-only), and enter your HTTPS server URL + Bearer token in Onboarding.

---

## Security & Privacy

- **Read-only financial design:** Only parses notifications from an explicit allowlist; zero banking credentials or transfer actions.
- **Fail-closed Agent tool gate ([`server/app/agent/gate.py`](server/app/agent/gate.py)):** Workspace path containment enforced on both reads and writes; destructive shell commands, external actions, and unknown tools always require explicit approval.
- **Encrypted local token storage:** Android Keystore (`KeystoreSecretStore`), `android:allowBackup="false"`, and optional Biometric/PIN app lock.
- See [SECURITY.md](SECURITY.md) for reporting vulnerabilities.

---

## Documentation & Contributing

- [DESIGN.md](DESIGN.md) — Siluet Studio v3 color tokens, typography, and component rules
- [PRODUCT.md](PRODUCT.md) — Product positioning, module map, and principles
- [CONTRIBUTING.md](CONTRIBUTING.md) — Local workflow, testing, and PR guidelines

---

## License

Licensed under the **Apache License 2.0** — see [LICENSE](LICENSE) for details.
Built by [Dwiki Iqbal Khadafi](https://www.linkedin.com/in/dwiki-iqbal-khadafi-a9b801246).
