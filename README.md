# EMPTY WORLD — Android app 0.6

EMPTY WORLD is an Android experiment with one autonomous AI researcher living in a simulated laptop in a basement powered by solar panels. Gemini is the reasoning engine, not the agent's identity.

## Current release: 0.6

### UI redesign
- Unified dark graphite / matte black Material 3 theme with restrained amber accents.
- Redesigned experiment home, experiment creation dialog, setup flow, settings, agent console, and Linux package catalog.
- Added safe-area insets, Android resize-on-keyboard behavior, scrollable creation form, rounded graphite cards, and subtle Compose transitions.
- Added Material navigation icons and a consistent typography and shape system.
- MAX remains a fictional app inside the AI's virtual computer and is not a separate AI or standalone experiment screen. The same agent model reads human messages from its local inbox and can reply from the computer.

### API and security
- API-key authentication is sent in the `x-goog-api-key` header rather than query strings.
- The app fetches the model catalog from the real Gemini API and filters models advertising `generateContent`.
- API validation checks the selected model against that catalog and performs a real small generation request before saving the key.
- Error handling preserves provider HTTP status and gives specific guidance for 400/401/403/404/429/5xx responses.
- Removing a key also deletes the experiment-specific Android Keystore alias.
- The model selector is dynamic; model IDs and context/output limits come from the provider response rather than a fixed UI list.

### Build
- Android `versionCode = 10`, `versionName = 0.6`.
- On-device verification is still required. A successful CI build does not prove WebView, PRoot, package installation, or API access on a physical phone.

## Known limitations
- Google account quota totals (RPM/TPM/RPD) are not available through the public Gemini Developer API used here; the app must not invent them.
- Continuous background execution after Android kills the process or the user force-stops the app is not guaranteed.
- The virtual solar battery is an in-world resource estimate, not a physical sensor.
- Linux is Debian userspace running over the Android host kernel through PRoot, not a full virtual machine.

## Model and quota discovery

The setup flow requests `GET /v1beta/models`, filters for models advertising `generateContent`, lets the user select an actual model ID from the returned catalog, and reads `inputTokenLimit` and `outputTokenLimit`. It then sends a tiny `generateContent` test request. The model list is refreshed against the user's API key and is not a hardcoded catalog. A model appearing in the model list alone does not guarantee that a project can generate with it, so the live probe is also required.

The Gemini Developer API does not provide a universal account quota balance or a supported endpoint exposing every project's RPM, TPM, and RPD limits to this app. Therefore:
- advertised model context/output limits are shown as model capabilities, not account quotas;
- actual usage is counted from response `usageMetadata` when present;
- daily step/token totals are app-side measurements;
- the 8 RPM guard is a conservative local throttle, not Google's quota;
- 429/503 responses trigger a wait/retry policy.

The daily 200,000-token virtual energy allowance is reset at local midnight. Historical cumulative input/output totals remain stored separately.

## Autonomous behavior

The single agent can read public HTTP(S) pages in Android WebView, choose the next URL, compare observations, and save private notes locally. It can use:
- `/status` — inspect local resources;
- `/save` — save the current observation privately;
- `/sleep HH:mm` — persist a sleep/wake time;
- `/help` — show the agent command list.

The agent is not told the explanation for the environment and must not treat missing content as proof of a disappearance. It may not log into accounts, submit forms, send messages, publish comments, make purchases, download executables, or modify remote websites.

## Android lifecycle limitation

Automatic continuation works while the experiment screen/process is active. The app stores its intent and state and resumes when the user opens the experiment again. This is not a promise of an always-running background agent: Android may stop the process, and force-stop prevents automatic restart. A dedicated foreground service or scheduled WorkManager design is a separate future task and must follow Android background-execution rules.

## Local Linux environment (v0.4)\n\n- The app builds a native Android arm64 PRoot engine from pinned PRoot/talloc sources in GitHub Actions; native libraries are packaged into the APK.\n- On first use, the phone downloads the Debian stable arm64 root filesystem into the app-private EMPTY WORLD directory and extracts it locally.\n- Commands are executed by Debian `/bin/sh` through PRoot on the phone CPU, using the Android host kernel. This is a rootless Linux userspace, not a VM and not a separate Linux kernel.\n- The current screen is a command runner (one command per execution), not yet a fully interactive PTY terminal or graphical desktop.\n- Linux rootfs download requires internet; extracted filesystem and files remain in app-private phone storage. The installer checks the shared 35 GiB quota before/during download.\n- The rootfs is a minimal Debian base. The installer now offers three package profiles and an optional APT catalogue; package installation has not yet been runtime-tested on a physical phone.\n\n## Platform and storage

Target device: Android, including Samsung Galaxy A34. EMPTY WORLD's 35 GiB storage allowance is an app-private quota, not extra physical storage. The real browser is Android System WebView. Private notes are local and are not posted to websites.

## Roadmap

### V1 — one AI
- [x] One agent with persistent research log and private notes.
- [x] Real public-web browser.
- [x] API model discovery and resource accounting.
- [x] Automatic research loop and local rate pacing.
- [ ] Reliable background execution and scheduled wake-up.
- [ ] Full persistent structured research memory.
- [x] Local Debian arm64 rootfs installer and PRoot command runner (initial console; not a full desktop).
- [x] Initial local MAX simulator and virtual messenger prototypes (not full social/messaging systems).
- [ ] Full 35 GiB quota enforcement for every downloaded/extracted file.

### V2 — outside V1 scope
- Multiple independent AIs, their interactions, and a shared virtual network.

## Repositories

- App: https://github.com/barabulka8xx-del/experiment-0.1-
- Concept documentation: https://github.com/barabulka8xx-del/Idea

Only the app repository is used for application code. The Idea repository is documentation and is not modified by this release.


## Release 0.45 implementation notes

- [x] Three Linux setup choices are shown: minimal (~250 MB target), standard (~500 MB target), and extended (~1 GB target). These are estimates, not guaranteed download sizes.
- [x] Every base profile install proceeds to the optional Linux materials screen, including the extended profile.
- [x] The optional catalog includes Python, pip, Git, Nano, Vim, C/C++ build tools, Node.js/npm, htop, and archive utilities. Packages are installed from Debian APT repositories; APT resolves dependencies.
- [x] The profile screen displays Linux readiness diagnostics: installation state, device ABI, available RAM, app-partition free space, network connectivity, and measured Debian rootfs size.
- [x] Browser notes and agent notes now use the same local preference store, so agent notes can be seen in the browser UI for matching URLs.
- [x] Added local MAX-style simulator and local messenger prototypes. Their messages are fictional/local and are not sent to real services.
- [x] Agent command list includes `/status`, `/save`, `/sleep HH:mm`, and `/help`. A separate user pause control is available; the agent has no `/stop` command.
- [ ] MAX still needs realistic fictional profiles, feeds, and navigation; current implementation is a minimal local message/feed prototype.
- [ ] Messenger is currently a local transcript prototype; it is not yet connected to the autonomous agent as a live two-way conversation.
- [ ] Linux package catalogue does not yet display exact per-package download/install sizes before confirmation; APT reports dependency and size calculations during installation.
- [x] Profile catalogue supports installing optional packages, updating Debian packages, and removing selected optional packages through an allowlisted APT package set.
- [ ] The three profile size targets have not yet been verified on a physical Android device. Network installation and PRoot package installation still require on-device testing.
- [ ] Full app-wide 35 GiB quota enforcement, including every cache, preference, and temporary file, still needs a centralized storage layer.
- [ ] Scheduled wake-up and reliable continuous background operation are not guaranteed; Android lifecycle limitations remain.
- [ ] Full structured research memory, real-world battery/solar telemetry, and a graphical Linux desktop are not implemented.

Version 0.45 is a functional prototype increment, not a claim that every item in the full Idea specification is complete or device-tested.


## Release 0.47 — Android UI redesign

- Replaced the previous root screen with a dark Jetpack Compose / Material 3 interface using the EMPTY WORLD amber accent palette, system sans typography, and monospace technical values.
- Added a three-stage first-run flow: Debian base profile selection (250 / 500 / 1000 MB targets), optional APT packages, and readiness check.
- Added bottom navigation for Experiment and Settings, with internal views for PC observation, local messenger transcript, fictional MAX simulation, and activity journal.
- Added API model ID selection; API validation and agent requests use the selected Gemini model ID rather than a single fixed model constant.
- Added settings sections for encrypted API-key storage, Linux package management, 35 GiB experiment quota, and environment diagnostics.
- UI uses a StateFlow-backed UiState holder and applies status/navigation bar insets to the primary flows.
- Telemetry labels the solar-powered laptop battery as a virtual world estimate; it is not physical battery or solar-panel telemetry.
- The PC observation view is read-only. The existing autonomous agent runtime remains a separate implementation and Android lifecycle/background limitations still apply.
- This release is a UI and integration increment. It does not claim on-device verification of Debian installation, API access, or agent behavior. The GitHub Actions build is the compilation check.

Version 0.47 retains V1 scope: one AI agent. Multi-agent/V2 functionality is not included.


### v0.47 command update



## Release 0.48 — multiple isolated experiments and in-computer MAX

- Added an experiment registry and a two-item root navigation: Experiments / Settings.
- Creating each experiment requests its own Google AI Studio API token and Gemini model ID, validates access, and stores the key in an experiment-specific Android Keystore alias and encrypted preferences.
- Each experiment receives a separate app-private Linux Debian rootfs directory, preferences, model configuration, research log, browser state, and messenger state.
- MAX is intended as an installed fictional messenger inside the virtual PC, not a separate agent or standalone simulator. Incoming human-authored messages must be passed to the same agent model that operates the PC; no second AI identity is created.
- V1 remains a single AI per experiment. Experiments are separate isolated instances, not multiple agents collaborating in one world.
- Compilation and physical-device validation are tracked separately; no claim of on-device testing is made.


## Release 0.6 — visible onboarding update

- App version is now 0.6 (Android versionCode 10), so the installed build can be distinguished from 0.58.
- The setup wizard is shown once after upgrading to this flow, even when Debian is already installed; existing Linux files are preserved and are not downloaded again.
- The flow separates base profile selection, Linux status/installation, and optional tools. The optional package installation screen is only shown when optional downloads are selected.
- Linux terminal surfaces use the shared matte graphite palette instead of the previous blue-green neon colors.
- This release is still an incremental UI pass. It does not claim that every screen has received a complete redesign or that physical-device behavior has been verified.
