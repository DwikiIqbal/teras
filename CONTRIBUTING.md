# Contributing to Teras

Thank you for your interest in contributing to **Teras**!

## Development Setup

### Android (`android/`)
- JDK 17 (`JAVA_HOME`) and Android SDK 35
- Run all unit tests and build a debug APK:
  ```bash
  cd android
  ./gradlew testDebugUnitTest assembleDebug
  ```

### Backend (`server/`)
- Python 3.11+
- Install dev dependencies and run tests:
  ```bash
  cd server
  python -m venv .venv
  source .venv/bin/activate  # or .venv\Scripts\activate on Windows
  pip install -e ".[dev]"
  pytest -q
  ```

## Guidelines
- Follow the design tokens and contrast requirements (`WCAG >= 4.5:1`) documented in [DESIGN.md](DESIGN.md).
- Never commit real credentials, `.env` files, Tailscale hostnames, or real bank/personal transaction data. Use synthetic fixtures only.
- Keep pull requests focused and include unit tests for new behavior or bug fixes.
