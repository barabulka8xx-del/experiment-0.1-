# EMPTY WORLD — Android app 0.69

EMPTY WORLD V1 is an Android experiment with **one AI agent** operating a simulated computer. Gemini is the model engine, not a second agent identity. V2 and multi-agent interaction are outside this release.

## Release identity

- `versionName = 0.69`
- `versionCode = 11`
- Android: minSdk 26, targetSdk 35, compileSdk 35
- Build: Gradle 8.9, Java 17, Android NDK 29.0.14206865
- Linux runtime: Debian arm64 userspace through PRoot on the Android host kernel; this is not a full virtual machine.

## Setup flow

The onboarding flow has three numbered screens:

1. **Required base Linux installation.** Select one of the target profiles (~250 MB, ~500 MB, ~1 GB). This step cannot be skipped before a base Debian environment is installed. If Debian already exists, the installer reuses it and does not download the root filesystem again.
2. **Optional Linux tools and materials.** Shown after every newly installed base profile, including the extended profile. Packages include Python 3/pip, Git, Nano/Vim, C/C++ build tools, Node.js/npm, htop, zip/unzip, and network utilities. APT dry-run is available before confirming a package install. The user can skip optional materials.
3. **Readiness diagnostics.** Shows installation state, ABI, available RAM, free device storage, measured rootfs size, installed packages, network state, and current quota accounting. The diagnostic can be skipped after the base environment is installed.

The setup-complete flag prevents the onboarding gate from blocking later launches. On upgrade from any pre-0.69 release, the three screens are shown once as a migration walkthrough; an already-installed Debian rootfs is reused. After completing that walkthrough, future launches skip it. Settings can reopen screens 1–3 without removing the installed Debian environment. The 250/500/1000 MB values are targets, not guaranteed measurements of the actual downloaded and installed sizes.

## Gemini API and credentials

- API keys are encrypted with AES-GCM using an Android Keystore key.
- Requests authenticate with the `x-goog-api-key` header. The key is never inserted into the agent prompt.
- `ApiBroker` centralizes Gemini model discovery, validation, chat, and agent-generation HTTP requests. Agent generation uses the common GenerateContent request schema without optional `thinkingConfig` or JSON MIME parameters that are not accepted by every listed model; the parser accepts plain JSON or fenced JSON. `ApiProvider` defines the provider boundary for future adapters; only Gemini is implemented in this release.
- The app requests the live `GET /v1beta/models` catalogue, filters for `generateContent`, reads model context/output limits, and performs a real test generation before accepting the selected model. There is no fixed Gemini model ID fallback.
- Actual agent and ordinary-chat token usage is read from response `usageMetadata` when present and counted in the shared local resource meter.

Google's public Gemini Developer API does not expose a universal account quota balance or guaranteed RPM/TPM/RPD limits to this app. Therefore:
- 200,000 tokens/day is a local virtual resource budget, not a Google quota.
- 8 requests/minute is a local throttle, not a Google RPM limit.
- Model input/output token limits are model capabilities, not account quotas.
- Google RPM/TPM/RPD account limits remain unknown unless Google exposes them through a supported account-specific interface.

## Agent, commands, and local memory

V1 has one agent. The virtual PC, research loop, local messenger, and MAX inbox use the same selected model; no second AI agent is created.

Supported agent commands:
- `/status` — inspect local resource state.
- `/save` — save the current observation as a private note.
- `/stop` — stop the current research loop without closing the app.
- `/help` — show command help.
- `/sleep HH:mm` or `/sleep проснуться в 7 утра` — save the current thought/task state and enter a timed in-app sleep state.

Unknown commands are written to the local journal rather than silently executed. Android may stop the process, and a force-stopped app cannot guarantee an automatic wake-up. The in-app timer is not a guarantee of exact background execution or scheduled wake-up while the process is absent.

The virtual solar battery is an in-world estimate derived from the local token budget. It is not a measurement of the phone battery or real solar panels.

## Public browser and local annotations

The app uses Android System WebView for public HTTP(S) pages. Agent/browser navigation rejects non-HTTP(S) schemes, disables downloads, blocks non-GET WebView requests, and disables page form controls/submission in the rendered page. These are application-level restrictions, not a hardened security sandbox against every possible site script or WebView exploit. Do not use this browser for accounts, purchases, form submissions, publishing, or other authenticated actions.

Agent notes are stored locally by URL and displayed in red with an explicit “not sent to the site” label. They are not posted as comments or annotations to the remote website.

## MAX and messenger

MAX is a fictional application inside the virtual computer, not a separate agent. Incoming human messages are stored in the local MAX inbox and made available to the same agent. The interface includes clearly labelled fictional local profiles and sample feed entries. These demo profiles/feed entries are not real accounts and are not published to any service.

The ordinary chat transcript is local to the experiment. Before sending, local system diagnostics are excluded and adjacent user/model turns are merged to satisfy Gemini's alternating conversation schema. Responses use the selected Gemini model through the API broker.

## Linux storage and package management

- Debian rootfs is downloaded and extracted into app-private storage.
- APT package operations use an allowlist. The onboarding and profile catalogues support a real `apt-get -s install` dry-run before package installation.
- The 35 GiB quota counts the `empty-world` app-private tree and the app cache directory. Linux command output temporary files are placed under `empty-world/tmp`.
- SharedPreferences metadata (including some note and journal strings) is not part of filesystem byte counting, so this is not yet a byte-perfect quota over every Android storage mechanism.
- A real free-space check is performed before the rootfs installation starts.

PRoot provides Debian userspace over the Android kernel; it is not a separate Linux kernel or a full hardware virtual machine.

## Archive boundary and known incomplete V1 work

The story's historical boundary is 12 December 2025, but this app release does **not** yet contain a populated, verified historical web archive or a complete provenance-separated archive ingestion pipeline. Live public pages are not automatically historical archive records. The agent prompt does not provide a prewritten explanation for the world's condition.

Other work still requiring implementation or device validation:
- A complete archive repository that separates verified human material dated on/before 2025-12-12 from AI notes and activity traces.
- A more complete MAX application with persistent fictional profiles, navigation, and user-editable local feed data.
- Stronger enforcement of browser read-only behavior against all possible site-specific script flows.
- Byte accounting for SharedPreferences-backed notes/journal data and every Android storage surface.
- A reliable scheduled wake/background service compliant with Android background execution limits.
- Real-device testing of Debian installation, PRoot command execution, APT dry-run/install, WebView restrictions/geolocation behavior, storage accounting, and Gemini network access.

## Verification policy

A successful Gradle/CI build proves compilation and packaging only. It does not prove runtime behavior on a Samsung Galaxy A34 or any other physical device. Physical-device validation must be reported separately from CI results.

## Repositories

- Application source: https://github.com/barabulka8xx-del/experiment-0.1-
- Concept/specification (read-only for application work): https://github.com/barabulka8xx-del/Idea

The Idea repository is not modified by this project.
