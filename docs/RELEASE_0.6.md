# EMPTY WORLD 0.6 — release notes

## Interface

- App-wide matte graphite visual system with layered translucent panels, soft blurred ambient lighting, warm metallic accents, restrained borders, and depth shadows.
- Animated background light drift, animated setup-stage transitions, animated profile selection, and slide/fade transitions between the computer and settings sections.
- Redesigned experiment launcher with a dedicated hero area and glass-style experiment cards.
- Reorganized experiment settings into four focused sections: AI & API, Linux, storage, and system diagnostics.
- Restyled the agent console, browser monitor, Debian terminal, and package catalogue to use the shared visual system.

## First-run setup

- The mandatory sequence remains: choose base profile (about 250 / 500 / 1000 MB), install or continue with Debian, then choose optional tools.
- The optional package stage can be skipped. APT installation is shown only when packages are selected.
- Incomplete setup always returns to the first stage. An existing Debian rootfs is detected and reused instead of downloaded again.
- No extra mandatory readiness screen was added.

## API

- The current provider integration is Google AI Studio / Gemini.
- Model discovery uses the live Gemini API. The selected model is validated with a real request before a new experiment is created or an API key is saved.
- Settings now have a dedicated API section for key management, live model discovery, model selection, connection validation, and displaying input/output context limits returned by the model API.
- Provider RPM/TPM/RPD account quotas are not exposed by this endpoint and are not fabricated by the app.

## Verification boundary

GitHub Actions builds the Android debug APK and native PRoot arm64 component. A successful CI build confirms compilation and packaging only; it does not verify the UI on a physical phone, WebView geolocation, PRoot runtime behavior, or real APT package installation. Those still require device testing.
