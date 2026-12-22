# EMPTY WORLD — Android prototype 0.4

EMPTY WORLD is an Android experiment with one autonomous AI researcher living in a simulated laptop in a basement powered by solar panels. Gemini is the reasoning engine, not the agent's identity.

## Current release: 0.4

- [x] Android app version 0.4 (versionCode 4).
- [x] Gemini 3.5 Flash model ID: `gemini-3.5-flash`.
- [x] API setup calls the model-list endpoint, finds the exact model, reads its advertised input/output token limits, then sends a tiny generation probe to verify actual access.
- [x] API key remains encrypted with Android Keystore (AES-GCM).
- [x] Model response version and usage metadata are recorded when returned.
- [x] Daily input/output token totals and daily step count persist locally and roll over at local midnight.
- [x] Daily virtual energy budget: 200,000 tokens. This is an app-side safety budget, not Google's quota.
- [x] Local request pacing: maximum 8 app requests in a rolling minute; waits when the local guard is reached.
- [x] On HTTP 429/503, the agent pauses using the API retry hint when present (bounded to 10–300 seconds) and retries while the experiment remains active.
- [x] Research loop no longer stops after 30 steps; it can keep exploring until it sleeps, stops, exhausts the local daily budget, or encounters a non-retryable error.
- [x] Current URL, research log, private notes, sleep time, and auto-resume intent persist between screen/app openings.
- [x] Agent uses high reasoning effort for multi-step autonomous research.
- [ ] Guaranteed continuous background operation after Android kills the process or the user force-stops the app.
- [ ] Reading Google account/project quotas (RPM, TPM, RPD) directly from a supported public API.

## Model and quota discovery

The setup flow requests `GET /v1beta/models`, selects `gemini-3.5-flash` only when the model advertises `generateContent`, and reads `inputTokenLimit` and `outputTokenLimit`. It then sends a tiny `generateContent` test request. A model appearing in the model list alone does not guarantee that a project can generate with it, so the live probe is also required.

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
- `/stop` — stop the loop.

The agent is not told the explanation for the environment and must not treat missing content as proof of a disappearance. It may not log into accounts, submit forms, send messages, publish comments, make purchases, download executables, or modify remote websites.

## Android lifecycle limitation

Automatic continuation works while the experiment screen/process is active. The app stores its intent and state and resumes when the user opens the experiment again. This is not a promise of an always-running background agent: Android may stop the process, and force-stop prevents automatic restart. A dedicated foreground service or scheduled WorkManager design is a separate future task and must follow Android background-execution rules.

## Local Linux environment (v0.4)\n\n- The app builds a native Android arm64 PRoot engine from pinned PRoot/talloc sources in GitHub Actions; native libraries are packaged into the APK.\n- On first use, the phone downloads the Debian stable arm64 root filesystem into the app-private EMPTY WORLD directory and extracts it locally.\n- Commands are executed by Debian `/bin/sh` through PRoot on the phone CPU, using the Android host kernel. This is a rootless Linux userspace, not a VM and not a separate Linux kernel.\n- The current screen is a command runner (one command per execution), not yet a fully interactive PTY terminal or graphical desktop.\n- Linux rootfs download requires internet; extracted filesystem and files remain in app-private phone storage. The installer checks the shared 35 GiB quota before/during download.\n- The rootfs is a minimal Debian base. Additional tools can be installed later with `apt`; package installation has not yet been runtime-tested on a physical phone.\n\n## Platform and storage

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
- [ ] MAX simulator and virtual messenger.
- [ ] Full 35 GiB quota enforcement for every downloaded/extracted file.

### V2 — outside V1 scope
- Multiple independent AIs, their interactions, and a shared virtual network.

## Repositories

- App: https://github.com/barabulka8xx-del/experiment-0.1-
- Concept documentation: https://github.com/barabulka8xx-del/Idea

Only the app repository is used for application code. The Idea repository is documentation and is not modified by this release.
