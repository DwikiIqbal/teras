# Security Policy

## Security Model
Teras is designed as a single-user, self-hosted personal system:
- The Android client is **strictly read-only** toward financial apps (NotificationListenerService allowlist only; zero transfer or payment capabilities).
- API authentication uses HTTPS + Bearer token stored via Android Keystore (`KeystoreSecretStore`), with `android:allowBackup="false"`.
- Agent tool execution is **fail-closed** (`server/app/agent/gate.py`): reads and writes outside `WORKSPACE_ROOT`, destructive shell commands, external actions, and unknown tools always require explicit human approval.

## Reporting a Vulnerability
Please **do not** open a public GitHub issue for security vulnerabilities.
Instead, use **GitHub Private Vulnerability Reporting** (`Security → Advisories → Report a vulnerability`) on this repository, with:
- Affected component (`android/`, `server/`, or `laptop-agent/`)
- Steps to reproduce or proof of concept
- Potential impact

You can expect an initial response within 7 days.
