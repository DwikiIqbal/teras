# Product — Teras

<!-- impeccable:product-schema 1 -->

## Positioning
**Teras: AI-Assisted Personal Finance & Productivity Hub** — a self-hosted Android companion app built for daily personal use first and architected cleanly for portfolio / open-source showcase.

- **Primary focus:** Zero-effort passive personal finance tracking + daily study/work productivity (tasks, notes, scanned document archive), connected together by a **contextual AI Agent**.
- **Power-user companion modules (bonus):** Real-time Laptop Remote Desktop (VNC/touchpad) & Homelab Server Monitor (kept neatly under Settings so core daily navigation stays calm and uncluttered).

## Platform & Stack
- **Android client:** Kotlin, Jetpack Compose, Material 3, Room, DataStore, OkHttp/Retrofit, ML Kit Document Scanner (`android/`).
- **Self-hosted backend:** Python FastAPI + SQLAlchemy/SQLite + contextual Agent bridge + optional Tailscale/VNC laptop daemon (`server/`, `laptop-agent/`).

## Users
- **Primary user (today):** Dwiki — IT student, Gen AI Engineer bootcamp participant, programming lab assistant, retail investor, and content creator who opens Teras in quick daily loops (morning check-in, after payments, between classes, and night review).
- **Secondary audience (portfolio / open-source):** Engineers, recruiters, and self-hosters evaluating real-world Android + FastAPI + AI Agent architecture.

## Module Map & Coherence Model
All features connect through a **4-Pillar + Contextual Agent** model:

1. **Passive Finance (`Ringkasan`, `Duit`, `Investasi`, `Target`, `Review`, `QuickCard`, `Scan Struk`)**
   - Reads financial notifications (read-only; never initiates payments) and receipt screenshots to log spending, income, and wallet transfers automatically.
   - Supports manual cash quick-entry, savings goals, spending limits, and portfolio tracking.
2. **Daily Desk & Knowledge (`Tugas`, `Catatan`, `Scan & Arsip PDF`)**
   - Syncs assignments/deadlines (LMS/calendar + manual tasks).
   - Full-screen Google Keep-style notes & checklists without external sync friction.
   - Multi-page PDF scanner with nested folder archive and viewer.
3. **Contextual AI Agent (`Agent`) — The Glue**
   - Not an isolated blank chat tab; acts as the unifying brain invoked 1-tap from every daily module:
     - **Ringkasan:** *Briefing hari ini* (deadlines + budget pace + laptop status).
     - **Duit:** *Analisis periode ini di Agent* (spending summary & top categories).
     - **Tugas:** *Bantu kerjakan di Agent* (unified from legacy `Hermes` naming).
     - **Catatan:** *Olah di Agent* (summarize, polish, or turn note into tasks).
     - **Arsip PDF:** *Rangkum dokumen di Agent* (from `ScanViewerScreen`).
4. **Power-User Companion Modules (Secondary)**
   - **Remote Layar & Pantau Laptop:** Quick-access laptop monitoring and touch-first remote desktop.
   - **Server Monitor:** Accessible via `Pengaturan` (not a primary tab) so home navigation stays focused.

## Design & Brand Commitments
- **Visual Direction:** *Siluet Studio (v3)* with switchable *Klasik (v2)* fallback (`DESIGN.md`), 13 dual-mode Light/Dark palettes, and native 2D HSV Color Box (`WCAG >= 4.5:1`).
- **Locked Brand Mark:** Arch-and-stairs geometric logo (`ic_teras_logo.xml`).
- **Anti-goals:** Not stiff, not bank-like, no noisy emoji icons, no unrequested bloat.

## Product Principles
- **Zero manual logging** wherever a notification or receipt exists.
- **Strictly read-only** toward money accounts; approval-gated for risky Agent actions.
- **One glance answers** *"am I on track this month?"*
- **Contextual AI over blank chatboxes:** bring the Agent to the user's data, not the other way around.
- **Clean boundaries for open-source:** unify naming (`Agent`), externalize personal defaults to profile settings, and keep bonus homelab modules non-intrusive.
