# BUILD SHEET: myPixelIMS v1.0 (sideloaded Android app)
Tier           : L
Stores data    : yes
Integrations   : 3
Status         : draft
Owner          : Brian Gachichio Karanja

*Tier L because the app borrows shell identity (through Shizuku) to change how Brian's phone registers with his carrier, and a mistake can break calls, M-PESA USSD or emergency calling. Companion files: `myPixelIMS - Critic Report 2026-12-11.md` (why each decision), `myPixelIMS - Red Team 2026-12-11.md` (rounds 0 to 5, fixes folded in here), `mockup/index.html` (how it looks). Nothing is built until Brian signs this sheet and the mock-up.*

## 1. Preflight

```
BUILD PREFLIGHT
Project        : myPixelIMS (package org.gachichio.pixelims), public repo bgachichio/myPixelIMS
Shape          : native mobile (builder §2.1.1 exception, Kotlin + Compose; a PWA cannot reach telephony)
Runs on        : Pixel 9 Pro (Tensor G4), Android 17; also any Tensor Pixel on Android 14 or later
Data engine    : app-private files (upstream `OverrideSet` format) + SharedPreferences (no database, no DataStore)
New deps       : 8 direct coordinates, listed in full: androidx.core, androidx.activity-compose, androidx.lifecycle-viewmodel-compose, compose ui and material3 (one BOM), Shizuku api and provider 13.1.5, HiddenApiBypass 6.1; 0 network libraries; `rikka.shizuku` and HiddenApiBypass referenced only from the `:privileged` module
Permissions    : POST_NOTIFICATIONS, RECEIVE_BOOT_COMPLETED, FOREGROUND_SERVICE + FOREGROUND_SERVICE_SPECIAL_USE (with the `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` manifest property), WAKE_LOCK, USE_FULL_SCREEN_INTENT (checked with `canUseFullScreenIntent()`, ongoing high-priority notification as fallback), READ_PHONE_STATE (runtime), CALL_PHONE (runtime, required for a Kenya preset: USSD check); never INTERNET, never SEND_SMS, never QUERY_ALL_PACKAGES (package visibility by `<queries>` for Shizuku and the named foreign carrier packages only)
Languages      : English and Kiswahili (strings reviewed by Brian before release)
Target SDK     : 37 (Android 17); minSdk 34; capability probe decides, not the version number
Closed tools   : Google Android OS, GitHub (repo, Actions, Releases)
RAM ceiling    : 80 MB PSS on the phone (target, F15); Lenovo build under -Xmx3g (F1)
Lenovo RAM     : [x] 3867 MB available (F1)
App slug       : mypixelims
VM footprint   : none - handset only
Coexistence    : [x] not applicable, no VM tenant
Isolation      : [x] writes only its own app sandbox; changes to telephony are in memory and cleared by a reboot (no persistent telephony write anywhere in v1.0)
Mock-up + plan : [ ] shown to Brian 2026-12-11, awaiting sign-off
Diagrams       : [ ] this sheet, checker clean, awaiting signature
designer.md    : READ - expansive palette approved by Brian ("no need to strictly stick to my brand green")
developer.md   : READ - G0 and G1 below
DEPLOY.md      : [ ] written at build (release = signed APK on GitHub Releases)
Commit gate    : [ ] pre-commit + gate.yml + release.yml, actions pinned by SHA
Visuals        : [ ] adaptive + monochrome icon, logo, social card, screenshots from the real app
Analytics      : exempt in writing: zero egress (no INTERNET permission; nothing leaves the phone)
Frontend gate  : not applicable (no browser-shipped artefact)
House lines    : [ ] Copy and Decide lines in CLAUDE.md
Handover packet: [ ] at build
Licence        : GPL-3.0-or-later (derived from Pixel IMS by Kyujin Cho); no code from IMS for Pixel
```

**G0 Secrets and identity:** PASS (planned). The release keystore is made on the Lenovo at `~/secrets/mypixelims/release.jks`, mode 600, never in git, with an offline copy Brian keeps. **It never goes to GitHub** (red team R1-3): CI builds an unsigned APK and an attestation, and `scripts/sign-and-publish.sh` on the Lenovo verifies, signs and uploads. The app holds no secret and no credential: it has no ADB key and no network access.
**G1 Necessity and design:** Q1 necessary: yes, Brian's Pixel 9 Pro has no VoLTE or 5G config for Safaricom and will not get Google's NSX route (Pixel 11 and newer only). Q2 this way: carrier config override through shell identity is the only rootless lever (critic §3); Shizuku instead of an embedded ADB client keeps the app free of any shell credential and of the network (M10). Q3 this long: about 4 working days; the floor is about 2 (fork Pixel IMS's broker, add the Kenya preset and safety net, skip the rest).

## 2. Facts

| Id | Fact | Value | Source | Date |
|---|---|---|---|---|
| F1 | Lenovo RAM available | 3867 MB of 7598 MB | `free -m` | 2026-12-11 |
| F2 | Build tools on the Lenovo | JDK 17.0.21.1; SDK platform android-36 only; build-tools 36.1.0; API 37 platform to install | `java -version`, `ls ~/Android/Sdk` | 2026-12-11 |
| F3 | Pixel IMS | v1.5.0, 2026-11-27, 3156 stars, GPL-3.0, Kotlin | GitHub API | 2026-12-11 |
| F4 | IMS for Pixel | v1.1.0, 2026-10-16, 111 stars, no LICENSE file (API 404) | GitHub API | 2026-12-11 |
| F5 | Persistent overrides | refused to non-system callers since A16 QPR2 Beta 3, 2025-10; root refused too | Pixel IMS #398, #522 | 2026-12-02 |
| F6 | USSD on Safaricom with VoLTE | fails ("invalid MMI code"); `carrier_ussd_method_int` 2 suggested, untested | Pixel IMS #517 | 2026-11-29 |
| F7 | VoIMS opt-in persistence | 1 route found in AOSP 17 source, 0 device tests | Pixel IMS #522 | 2026-12-02 |
| F8 | Shell identity route on Android 17 | works through `UiAutomation.adoptShellPermissionIdentity()` from a Shizuku UserService, verified Pixel 11 Pro XL | Pixel IMS PR #499 | 2026-11-25 |
| F9 | Breaks by Google | 2 in 14 months (2025-10 persistent block; Android 17 hidden-API removal) | Pixel IMS #398, #496 | 2026-12-11 |
| F10 | Brian's phone | Pixel 9 Pro, Android 17 (API 37) assumed; verify build and patch on the phone | assumption, to verify at T0 | 2026-12-11 |
| F11 | Kenyan network codes | Safaricom 639-02, Airtel 639-03, Telkom 639-07; read on the phone before a preset applies | ITU E.212 list (memory, verify on device) | 2026-12-11 |
| F12 | RCS in Kenya | off on Safaricom, Airtel and Telkom since about 2025-11 (Google Jibe) | tech-ish, Business Daily | 2025-11-13 |
| F13 | Developer verification | first wave 4 countries; global from 2027; `adb install` exempt | Android Authority, Ostorlab | 2026-12-11 |
| F14 | Disk free on the Lenovo | 134 GB | `df -h` | 2026-12-11 |
| F15 | App memory target | 80 MB PSS; Pixel IMS measured comparable class (Compose app) | target, measured at T14 | 2026-12-11 |
| F16 | APK size target | 8 MB or less (IMS for Pixel is about 23 MB with two ADB libraries) | IMS for Pixel README; target | 2026-12-11 |
| F17 | AOSP default USSD route | `carrier_ussd_method_int` = 0 (CS preferred); the #517 failure is the Pixel IMS stack using IMS anyway, so key 2 may not be honoured | AOSP CarrierConfigManager; Pixel IMS #517 | 2026-12-11 |
| F18 | Upstream feature surface | Pixel IMS touches 29 config keys plus a free key editor (`Moder.kt`); IMS for Pixel offers 9 features and 3 languages (README v1.1.0) | source files read | 2026-12-11 |

## 3. Maps

**Legend** (every map): green thick border = new, built here · warm grey = exists · blue-grey = external, outside our control · amber dashed = assumed, verified by a named test · red thick border = risk or trust boundary · `==>` = the critical path · `-.->` = optional, assumed or asynchronous.

### M1 Goal and cut line: VoLTE that never breaks M-PESA

```mermaid
%%{init: {'theme':'base','themeVariables':{'fontFamily':'Inter, system-ui, sans-serif','fontSize':'14px','primaryColor':'#F4F1EA','primaryBorderColor':'#8A8578','primaryTextColor':'#1F1D1A','lineColor':'#6B665C'}}}%%
flowchart LR
  classDef new fill:#DCEBE4,stroke:#2F6F57,stroke-width:2px;
  classDef ext fill:#E7EEF0,stroke:#4F6F7A;
  classDef assumed fill:#FFF4DC,stroke:#B7791F,stroke-dasharray:4 3;
  classDef risk fill:#FBE4E1,stroke:#B3392B,stroke-width:2px;
  C["Customer: Brian<br/>Pixel 9 Pro, Safaricom + Airtel"]:::ext ==>|"problem: 3G/2G calls,<br/>no HD voice, no 5G icon"| G["Goal: HD calls on 4G<br/>in 1 tap, USSD intact"]:::new
  subgraph IN["In v1.0 (cut line)"]
    A["Kenya preset<br/>VoLTE, video, 5G NSA"]:::new
    S["Safety net<br/>auto-undo in 90 s"]:::new
    U["USSD guard<br/>method 2, *144# check"]:::new
    R["Re-apply after reboot<br/>3 tries, 30 s apart"]:::new
  end
  subgraph OUT["Out of v1.0"]
    X["Free key editor<br/>0 keys outside list"]:::risk
    Y["Built-in ADB client<br/>no shell credential"]:::risk
    Z["RCS fix<br/>not possible on phone"]:::ext
  end
  G ==>|"delivers"| A
  A -->|"guarded by"| S
  A -->|"guarded by"| U
  A -->|"kept by"| R
  G -.->|"next: public users<br/>proof rung: own use"| P["Kenyan Pixel owners<br/>GitHub stars, issues"]:::assumed
```
**Reads as:** v1.0 does one job (HD calls in one tap) and spends its effort on not breaking M-PESA; the editor, the built-in ADB client and RCS are cut on purpose. Proof rung today: Brian's own use, no paying user (`brian` §9). Source: critic report §7, 2026-12-11.

### M2 Context: who touches it and where the boundary is

```mermaid
flowchart LR
  classDef new fill:#DCEBE4,stroke:#2F6F57,stroke-width:2px;
  classDef exists fill:#F4F1EA,stroke:#8A8578;
  classDef ext fill:#E7EEF0,stroke:#4F6F7A;
  classDef risk fill:#FBE4E1,stroke:#B3392B,stroke-width:2px;
  B["Brian<br/>owner, taps Apply"]:::ext ==>|"UI, 1 tap"| M["myPixelIMS<br/>no INTERNET, 80 MB"]:::new
  subgraph PHONE["Phone trust boundary: shell-level power"]
    SZ{{"Shizuku 13.6<br/>shell uid, per-app grant"}}:::risk
    TP{{"com.android.phone<br/>carrier config, IMS"}}:::exists
  end
  M ==>|"binder: start broker<br/>allowlisted args only"| SZ
  SZ ==>|"shell identity<br/>overrideConfig, in memory"| TP
  TP ==>|"SIP REGISTER over LTE"| N{{"Carrier IMS core<br/>Safaricom 639-02"}}:::ext
  O["Other apps on phone<br/>untrusted"]:::risk -.->|"4 exported, each guarded<br/>none can write"| M
  GU{{"Google monthly update"}}:::ext -.->|"may close route<br/>2 in 14 months"| TP
  GH{{"GitHub Releases<br/>signed APK, SHA-256"}}:::ext -.->|"install via browser<br/>or Obtainium"| M
```
**Reads as:** the only door to shell-level power is Shizuku's per-app grant; myPixelIMS exports only 4 guarded components, none of which can start a write, and talks to no server (F9 break rate shown on the Google edge). Source: Pixel IMS PR #499, critic report §6, 2026-12-11.

### M3 Containers and deployment: what runs where, under which ceiling

```mermaid
flowchart TB
  classDef new fill:#DCEBE4,stroke:#2F6F57,stroke-width:2px;
  classDef exists fill:#F4F1EA,stroke:#8A8578;
  classDef ext fill:#E7EEF0,stroke:#4F6F7A;
  classDef risk fill:#FBE4E1,stroke:#B3392B,stroke-width:2px;
  subgraph APP["App uid u0_aXXX, holds the Shizuku grant = full shell, 80 MB PSS"]
    UI["Compose UI + ViewModels<br/>no Shizuku reference"]:::new
    NET["Check run: Verify FGS or job<br/>wake lock 120 s max"]:::new
    BR["Broker instrumentation, NO_RESTART<br/>2 permissions, uid-wide, 10 s"]:::risk
  end
  subgraph SH["Shizuku server, shell uid"]
    US["UserService, daemon false<br/>3 fixed methods, exits at 120 s"]:::risk
  end
  subgraph SYS["System"]
    PH["com.android.phone<br/>overrides in RAM"]:::exists
  end
  subgraph BUILD["Build and release"]
    CI["GitHub Actions<br/>unsigned APK + attestation"]:::ext
    KS["Release key on Lenovo<br/>mode 600, never on GitHub"]:::risk
  end
  UI -->|"start: apply presetId"| NET
  NET ==>|"bind for 1 run, then unbind"| US
  US ==>|"startInstrumentation<br/>UiAutomationConnection"| BR
  BR ==>|"overrideConfig per subId<br/>23 keys max"| PH
  CI -->|"Brian runs sign-and-publish.sh<br/>verify, sign v2+v3, upload"| KS
```
**Reads as:** honestly stated (red team round 4, S4-1 to S4-3): once Brian taps "Allow all the time", the app's uid can reach full shell through Shizuku, so the real boundary is the code that can touch the binder. That code is one small `:privileged` module (no Compose, no AndroidX, no third-party code but Shizuku-API and HiddenApiBypass), which binds the UserService only for one check run and unbinds after it. The Shizuku binder itself is pushed to the app's `ShizukuProvider` when the process starts and lives as long as the process (Shizuku-API has no way to drop it), so the control is that no other module can reference it. The UserService runs with `daemon(false)`, has exactly 3 fixed methods (`startBroker(presetId, subId)`, `readImsState(subId)` read-only, active subIds only, `debugOff()`) and exits itself at 120 s whatever happens. The broker keeps upstream's `INSTR_FLAG_NO_RESTART` (a separate process would force-stop the package and kill the safety net), adopts 2 named permissions, which apply to the whole uid for at most 10 s, and identifier APIs are lint-banned everywhere. The signing key never leaves the Lenovo. Source: Pixel IMS `CLAUDE.md` §2a and `InstrumentationStarter.kt`, 2026-12-08; Shizuku-API `UserServiceArgs` (daemon defaults to true); AOSP ShellDelegate (matches on uid), 2026-12-11.

### M4 State machine: one SIM's life

```mermaid
stateDiagram-v2
  [*] --> Stock: SIM detected, 0 overrides
  Stock --> Reviewing: tap Apply, diff shown
  Reviewing --> Applying: confirm
  Applying --> Verifying: broker done under 10 s
  Verifying --> Active: IMS read registered, USSD answered
  Verifying --> RolledBack: 90 s after Apply, failed or unknown
  Active --> Checked: Brian confirms call in, call out, SMS
  Active --> RolledBack: Brian taps Something failed
  Active --> Lost: reboot or phone restart
  Checked --> Lost: reboot or phone restart
  Checked --> RolledBack: daily USSD fails twice
  Lost --> Applying: Shizuku up, job allowed, 3 per boot
  Lost --> Waiting: cap, in a call, no Shizuku, no job
  Waiting --> Applying: Shizuku up or Brian taps the notice
  Waiting --> Stock: Undo
  Checked --> Stock: Undo, 1 tap
  RolledBack --> Stock: clear confirmed, reason shown
  RolledBack --> Owed: Shizuku gone, clear failed
  Owed --> Stock: clear retried when Shizuku arrives, or any restart
```
**Reads as:** rollback starts no later than 90 s after Apply whatever is still pending, and "unknown" counts as failed; automatic checks give Active, only Brian's own call and SMS test gives Checked; every state has a way out, and every failure lands on Stock with the stored set deleted first, so a rollback can never trigger its own re-apply (S4-7). If Shizuku is gone at rollback, a separate clear-owed marker (it never feeds a re-apply) keeps the SIM in Owed: Home and Health say "Not undone yet: restart the phone" until a retried clear or a restart removes it (F5-5). The 90 s covers the automatic steps only; Brian's call check has no timer. If a call is active when rollback is due, the Verify foreground service stays up (no wake lock), and the clear runs within 15 s of hang-up (F5-4). Source: critic report §7 (K6, B15, K10); red team round 4 (C4-4, S4-7, S4-10), 2026-12-11.

### M5 Data: what is stored and how it relates

```mermaid
erDiagram
  SIM_PROFILE ||--o| OVERRIDE_SET : "has 0 or 1 active"
  OVERRIDE_SET ||--|{ OVERRIDE_VALUE : "holds 1 to 23"
  ALLOWED_KEY ||--o{ OVERRIDE_VALUE : "constrains"
  SIM_PROFILE ||--o{ APPLY_EVENT : "logs last 50"
  SIM_PROFILE {
    int subId PK
    int carrierId
    string mccMnc "639-02"
    string matchRule "subId + carrierId + MCC/MNC, no ICCID"
  }
  OVERRIDE_SET {
    int subId FK
    string preset "kenya-safaricom, upstream file format"
    long appliedAtMs
  }
  OVERRIDE_VALUE {
    string key FK
    string typedValue
  }
  ALLOWED_KEY {
    string key PK "compiled in, 23 rows"
    string type "bool, int, int[]"
    string range
  }
  APPLY_EVENT {
    long atMs
    string outcome "active, rolled back"
    string reason "voice lost 90 s; USSD pass or fail, never its text"
  }
```
**Reads as:** the app stores only what it needs to re-apply and explain itself; no IMSI, ICCID, IMEI, number or USSD reply is stored, and the key list is code, not data. Source: this design, 2026-12-11.

**The 23 allowed keys** (everything else is refused in code, **inside the broker on every path**, with types and value ranges; stored sets are re-checked against the current list on load): `carrier_volte_available_bool`, `editable_enhanced_4g_lte_bool`, `enhanced_4g_lte_on_by_default_bool`, `carrier_volte_provisioning_required_bool`, `carrier_vt_available_bool`, `carrier_wfc_ims_available_bool`, `editable_wfc_mode_bool`, `carrier_default_wfc_ims_enabled_bool`, `carrier_nr_availabilities_int_array` (values 1 NSA, 2 SA only), `vonr_enabled_bool`, `vonr_setting_visibility_bool`, `carrier_supports_ss_over_ut_bool`, `carrier_ussd_method_int` (2 CS only; 0, 1 and 3 are refused: 0 is the default under which #517 failed, so a retry with it proves nothing, C4-5), `show_ims_registration_status_bool`, `lte_plus_threshold_bandwidth_khz_int` (0 to 100000), `show_4g_for_lte_data_icon_bool`; added for parity (all off by default, under Advanced): `carrier_default_wfc_ims_roaming_enabled_bool`, `editable_wfc_roaming_mode_bool`, `carrier_wfc_supports_wifi_only_bool`, `show_wifi_calling_icon_in_status_bar_bool`, `carrier_cross_sim_ims_available_bool` (Backup calling: tagged "uses the other SIM's data", opt-in only), `hide_lte_plus_data_icon_bool`, `always_show_data_rat_icon_bool`. Never allowed: `hide_enhanced_4g_lte_bool` (hides Android's own switch, Brian's way out). **11 controls write 22 of these keys, and every preset also sets `show_ims_registration_status_bool`** (C4-8). 5G is one control with three states (carrier default, which writes nothing, NSA, NSA and SA), because both write `carrier_nr_availabilities_int_array`. Each control owns a fixed key set (§6), so a user never sets a key on its own. `overrideConfig` merges; the only removal is a full clear, so turning a control off clears this SIM and re-applies the rest, as one broker run. Dependent controls stay disabled until their parent is on (VoNR needs 5G SA; Wi-Fi calling abroad needs Wi-Fi calling). The review sheet is generated from the same table the broker uses, so its count can never differ from what is written (S4-9). **Blocked by name, even if a later list adds them:** every key containing `emergency`, `ecbm`, `sms`, `mms`, `apn`, `carrier_app`, `privilege`, `certificate`.

**Kenya presets** (applied only when the SIM's MCC/MNC matches, F11):

| Preset | VoLTE | Video | 5G | VoNR | Wi-Fi calling | USSD method | Notes |
|---|---|---|---|---|---|---|---|
| Safaricom 639-02 | on | on | NSA on, SA off | off | off | 2 (3G/2G only) | 8 keys; check code `*144#` (in the compiled table); check after apply; key 2 may not be honoured (F17), so the check decides |
| Airtel 639-03 | on | off | NSA on, SA off | off | off | 2 | 7 keys; check code `*131#`, confirmed on Brian's phone in T0 before the preset ships, else not offered; VoLTE on-net only (Airtel's own page) |
| Telkom 639-07 | not offered | | | | | | no verified USSD check code yet, so no preset (F5-7); manual controls with the tag "USSD not checked" |
| Any other SIM | off | off | off | off | off | carrier default | manual controls; verdict is IMS only, tagged "USSD not checked" in the review sheet |

### M6 Sequences: each integration with its failure path

**I1 Apply (Shizuku and telephony).**

```mermaid
sequenceDiagram
  autonumber
  participant U as Brian
  participant A as myPixelIMS
  participant S as Shizuku UserService
  participant B as Broker (shell identity)
  participant P as com.android.phone
  U->>A: Apply Kenya preset (SIM 1)
  A->>A: start Verify foreground service, deadline t+90 s
  A->>S: bind (daemon false), startBroker(subId, presetId)
  S->>B: startInstrumentation, NO_RESTART, 10 s kill
  B->>B: check allowlist, no call, no ECBM, slot = getSlotIndex
  B->>P: overrideConfig(subId, bundle, persistent=false)
  B->>P: resetIms(slot), then drop shell identity
  A->>S: readImsState(subId) every 5 s, up to 60 s
  S-->>A: registered, not registered or unknown
  A->>P: sendUssdRequest(preset check code) with CALL_PHONE, 20 s
  alt registered and USSD answered (text discarded)
    A->>S: unbind UserService
    A-->>U: Active, then step 4: call in, call out, SMS
  else failed or unknown, or t+90 s reached
    A->>S: write clear-owed marker, delete stored set, startBroker(subId, CLEAR)
    A-->>U: Rolled back, reason shown
  end
```
**Reads as:** the whole check runs in a foreground service with one deadline: by 90 s after Apply it is Active or rolling back. IMS registration is read through the UserService's one read-only method, because a sideloaded app cannot read it itself (`ImsMmTelManager` needs a privileged permission, S4-4, C4-1); "unknown" rolls back with "could not verify". `resetIms` takes the slot, worked out inside the broker, while the IMS read takes the subId (S4-12, F5-1, upstream's own comment: a slot passed as a subId reports the other SIM). The broker refuses to write during a call or emergency callback mode, read inside its window with the adopted privileged permission; if that read fails it writes nothing. Active asks Brian for a real call and SMS test, because registration alone does not prove calls work. If Shizuku is gone at rollback, a full-screen alert (or its fallback) says how to turn 4G calling off by hand. Source: Pixel IMS PR #499 and #517, `Moder.kt` `resetIms`, 2026-11-29; Android `ImsMmTelManager` reference, 2026-12-11.

**I2 Re-apply after reboot.**

```mermaid
sequenceDiagram
  autonumber
  participant O as Android boot
  participant Z as Shizuku
  participant A as myPixelIMS
  participant P as com.android.phone
  O->>A: BOOT_COMPLETED, receiver checks the action
  A->>A: start Verify FGS (exempt start), or expedited job
  O->>Z: home Wi-Fi, start on boot
  Z-->>A: binder received inside the run
  A->>P: read live config and call state per subId
  alt overrides missing, no call, ids match
    A->>Z: startBroker(subId, presetId), 1 of 3 this boot
    A->>Z: readImsState, then USSD check, roll back if it fails
    A->>Z: debugOff(): adb_wifi_enabled 0, after the re-apply
    A-->>O: quiet notification "VoLTE back on, USSD checked"
  else no Wi-Fi, no Shizuku, or no job allowed
    A-->>O: notification "Tap to turn HD calls back on"
  end
```
**Reads as:** a reboot on Wi-Fi restores VoLTE and re-checks USSD with no tap in about 120 s, then turns wireless debugging off (after the re-apply, so a Shizuku that falls with debugging cannot cost the re-apply, C4-6). Only BOOT_COMPLETED may start the foreground service; a later trigger (Shizuku arriving late, a phone-process restart) runs as an expedited JobScheduler job. The job posts "Tap to turn HD calls back on" before it writes and cancels it only after a verdict; if Android stops the job first, `onStopJob` starts the clear path and the notice stays; if the job cannot be scheduled, the notice alone appears and nothing is written (S4-13, C4-3, F5-2). The reapplier ignores CARRIER_CONFIG_CHANGED for 30 s after its own write, and the receiver drops any intent whose action is not one of its 3 (forged sends do not use up the cap). Nothing is written during a call or in emergency callback mode. Source: Pixel IMS `ConfigReapplier`, 2026-12-08; Android background start rules; Shizuku start-on-boot docs, 2026-12-11.

**I3 Release and install (GitHub).**

```mermaid
sequenceDiagram
  autonumber
  participant D as Brian (Lenovo)
  participant G as GitHub Actions
  participant R as GitHub Releases
  participant F as Pixel 9 Pro
  D->>G: push signed tag v1.0.0 on main (ruleset, signed commits)
  G->>G: test, lint, CodeQL, OSV, gitleaks, 15 min max
  G->>G: assembleRelease (unsigned) + attestation
  D->>G: verify attestation digest = local signed tag, every commit signed
  D->>R: sign-and-publish.sh: signed APK + SHA-256
  D->>F: first install: adb install after apksigner check
  F->>R: updates over HTTPS (Obtainium or Chrome)
  alt same signing key as installed
    F-->>D: installed
  else mismatch
    F-->>D: refuse: do not install
  end
```
**Reads as:** CI builds and attests, Brian signs on the Lenovo with a key GitHub never holds, and the phone refuses an update signed by anything else. Source: GitHub artifact attestation docs; Android APK signature scheme v2/v3, 2026-12-11.

### M7 Threat and trust: one row per trust boundary, each with a test

| Boundary | Asset | Attacker | Abuse path | Control | Test |
|---|---|---|---|---|---|
| Other apps to myPixelIMS | Shell-level telephony control | A malicious app on the phone | Calls an exported component to make our broker apply its own keys (confused deputy) | Exactly 4 exported: launcher activity, QS tile (`BIND_QUICK_SETTINGS_TILE`, status only), `ShizukuProvider` (Shizuku's own guard), boot receiver (checks `intent.action` against its 3 protected actions itself and returns otherwise; forged sends do not count against the cap; re-applies a stored preset id only); broker takes a subId plus exactly one of: a `presetId`, an 11-control mask (5G as three states), or `CLEAR`; it turns them into keys from the compiled control table and validates them there; never a key list | T15: `adb shell am start/broadcast` fuzz from a test app, including explicit intents with no or a wrong action (0 attempts, cap still 3); manifest lint |
| Shizuku to broker | Shell identity | A second app granted Shizuku, or a look-alike Shizuku | Starts our instrumentation with its own arguments | Broker accepts only a `presetId` from a compiled list and an integer subId that is active now; any other argument aborts with 0 writes; app refuses to Apply if Shizuku's signing certificate is not RikkaApps' SHA-256 (advisory only: the binder can come from any shell or root process, so this proves the package, not the server) | T16: forged `am instrument` args, expect abort and 0 writes; T32: mismatched certificate blocks Apply |
| App uid to full shell | Every shell permission (settings, pm, telephony) | A bug or a compromised dependency anywhere in the app | Uses the Shizuku grant (full shell for the whole uid, any time) or the uid-wide adopted permissions | Only the `:privileged` module (no Compose, AndroidX or third-party code but Shizuku-API and HiddenApiBypass) references `rikka.shizuku`; the Shizuku binder lives as long as the process (pushed by `ShizukuProvider`), so the control is the lint rule, not a dropped binder; UserService `daemon(false)`, exactly 3 fixed methods, self-exit at 120 s; broker adopts only `MODIFY_PHONE_STATE` and `READ_PRIVILEGED_PHONE_STATE` through `adoptShellPermissionIdentity(String...)` for at most 10 s (uid-wide, stated); upstream's `startDelegateShellPermissionIdentity(uid, null)` fallback deleted; identifier APIs lint-banned; dependencies pinned by checksum; Setup says in words that "Allow all the time" gives the app shell | T25: static check: no `startDelegateShellPermissionIdentity`, no class outside `:privileged` references `rikka.shizuku`, the UserService has exactly 3 methods; `am force-stop` mid-run leaves no uid-2000 process from our APK after 15 s; hung broker's identity gone at 10 s with the Verify service still alive; T31: exemption list test; T38: lint fails on `getImei`, `getSubscriberId`, `getIccId` |
| Broker to com.android.phone | Calls, USSD, emergency calling | A bad preset, a typo, a future key | Writes a key that breaks emergency or SMS routing, or turning VoLTE on moves SMS and 112 onto IMS as a side effect | 23-key allowlist with types and ranges, checked in the broker; blocked-name list; emergency keys never written; copy says 112 and SMS may travel over 4G once VoLTE is on; Health shows the live emergency domain and SMS-over-IMS values, read through the UserService, under "Not tested", never as a pass; rollback by 90 s after Apply | T5 unit tests on names and values; T8 forced-failure test; T7 calls and SMS; T23 emergency config |
| Supply chain to APK | Code that runs in the uid that holds shell | A compromised dependency, wrapper or build step | Malicious code in a library reaches the Shizuku grant | 8 direct coordinates (only Shizuku-API and HiddenApiBypass in `:privileged`), pinned with Gradle dependency verification (SHA-256); wrapper validation; no patched `android.jar`; actions pinned by SHA; Dependabot; OSV-Scanner; CodeQL | T17: CI fails on a changed checksum or wrapper |
| GitHub workflows to secrets | The release pipeline | A fork's pull request, a leaked token | Runs code with repo secrets, or tags a malicious commit for release | No signing secret on GitHub at all; no `pull_request_target`; `permissions: read-all`; `v*` tags protected by a ruleset; signed commits required on `main`; the sign script checks every commit since the last release with `git verify-commit` against an allowed-signers file kept on the Lenovo, outside the repo, and signs only when the attestation's source digest equals a signed tag Brian made and verified locally on `main`, pinned `--signer-workflow` and `--source-ref` | T30: workflow lint (zizmor) in CI; T29: sign script refuses an unattested APK, a tag not made by Brian, and a tag over an unsigned commit |
| GitHub Releases to phone | Brian's phone | An attacker with Brian's GitHub token, or a fake repo | Publishes a look-alike APK | Signed on the Lenovo with a key GitHub never holds; **first install by `adb install` from the Lenovo after `apksigner verify --print-certs`**, not from a browser; fingerprint in README, release notes and gachichio.org (two systems); the app's About computes its own fingerprint at runtime and labels it "for updates"; Android refuses updates from another key; branch protection on `main` | T6: `apksigner verify --print-certs`; T18: install a test APK signed with another key, expect refusal; T29: sign script refuses an unattested APK |
| Wi-Fi network to the phone | `adbd` while wireless debugging is on | Anyone on the same Wi-Fi | Probes the open debugging port (paired keys only) | After the re-apply, the UserService's fixed `debugOff()` method (one command: `settings put global adb_wifi_enabled 0`) turns wireless debugging off with no tap; Health warns while it is on; the app advises home Wi-Fi only but cannot enforce it, and says so | T26: unattended reboot, `adb_wifi_enabled` back to 0 within 120 s, Shizuku still up |
| Screen to Brian | The decision to apply | An overlay app | Hides the review sheet so a tap lands on Apply | `filterTouchesWhenObscured` on Apply and Undo; the tile shows status and opens the app, it has no action | T28: overlay test app, tap is dropped |
| App storage to backup | IMSI-linked identifiers, override history | Anyone with a device transfer or cloud backup | Reads stored data off the phone | `allowBackup=false`; data extraction rules exclude all, cloud backup and `<device-transfer>` alike; no ICCID or other identifier stored (SIM matched by subId + carrierId + MCC/MNC) | T19: `adb shell bmgr backupnow` produces nothing; a device-transfer extraction of the package is empty |
| Logs and reports | IMSI, ICCID, IMEI, numbers, USSD replies | Anyone Brian shares a report with | Identifiers or a balance in a shared log | No identifiers logged (lint rule); R8 strips debug logs; USSD reply text never kept; diagnostics export masks by pattern only (no privileged reads), preview before save, no network | T20: unit test on the masker with real-format fake values |
| Persistence | The "restart undoes it" escape hatch | The app itself | A persistent telephony write would survive a restart and an uninstall | No persistent write in v1.0: experiment E1 (VoIMS opt-in) removed, proposal P4 (S4-5) | T40: grep finds no `setVoNrEnabled`, `setAdvancedCallingSettingEnabled` or `persistent=true` |
| Google update to the route | The app's usefulness | Google closing the route | A `SecurityException` or a missing method crashes the phone process | Capability probe before any write; every hidden call wrapped; failure shows "closed on this build" and writes nothing | T13: mocked `SecurityException` and `NoSuchMethodError` |
| Calls in progress to the broker | A live call, the 112 callback window | Any re-apply, rollback or Undo | `resetIms` drops a VoLTE call or blocks a 112 callback | No write or `resetIms` while any call is active (`TelephonyCallback` call state) or the phone is in emergency callback mode (read by the broker inside its window; a failed read means 0 writes); retry when it ends. The earlier "30 min after 112" rule is withdrawn: no permission the app holds can see the number dialled (S4-6, C4-2) | T33: start a call on either SIM, trigger a re-apply, call survives, write happens after hang-up; T39: broker with the ECBM read stubbed to fail writes 0 keys |

**Reads as:** 14 boundaries, each with a control and a test; the one that matters most is row 3, stated plainly: the Shizuku grant is full shell for the app's uid, so the defence is how little code can touch it. Then a malicious tagged release (rows 6 and 7). Residual risk Brian accepts at sign-off: with VoLTE on, 112 may first try 4G, and the app may not change emergency keys (it shows the live values). Source: red team rounds 1, 2 and 4, 2026-12-11.

### M8 Failure and rollback: what breaks, how we know, how we return

```mermaid
flowchart TD
  classDef new fill:#DCEBE4,stroke:#2F6F57,stroke-width:2px;
  classDef risk fill:#FBE4E1,stroke:#B3392B,stroke-width:2px;
  classDef exists fill:#F4F1EA,stroke:#8A8578;
  A["Apply on SIM 1<br/>foreground, deadline 90 s"]:::new ==>|"watch"| W{"Voice and IMS<br/>registered?"}:::new
  W ==>|"yes"| U{"USSD *144#<br/>answers?"}:::new
  U ==>|"yes"| OK["Active<br/>call + SMS check asked"]:::new
  U -->|"no answer in 20 s"| RB["Delete stored set, then<br/>clear our keys for this SIM"]:::risk
  W -->|"no, unknown, or<br/>t+90 s reached"| RB
  RB -->|"notify reason"| ST["Stock carrier config<br/>3G/2G calls work"]:::exists
  P["Phone restart after write<br/>3 re-applies per boot max"]:::risk -->|"cap reached, auto off"| ST
  G["Route closed by update<br/>probe fails"]:::risk -->|"0 writes"| ST
  OK -.->|"Undo, failed call or SMS<br/>daily USSD fails twice"| RB
```
**Reads as:** every failure ends at the carrier's stock settings, where calls still work on 3G/2G; the worst outcome is "no VoLTE", never "no calls". If Shizuku is gone when RB must run, the app raises a full-screen alert: "turn 4G calling off in Settings, or restart the phone" (a restart always clears the overrides, because v1.0 makes no persistent write). The daily check runs only with the screen off, the device idle and no call, so it never collides with Brian's own M-PESA session; one failure retries 15 min later, two roll back (S4-8). Source: critic report §7; red team round 4, 2026-12-11.

### M9 Budget: memory, size and time against their ceilings

| Item | Budget | Ceiling | Measured by |
|---|---|---|---|
| APK size | 6 MB | 8 MB (F16) | `ls -l` on the release APK, CI step |
| App memory, UI open | 60 MB PSS | 80 MB (F15) | `dumpsys meminfo org.gachichio.pixelims` |
| Broker run (permissions adopted) | 3 s | 10 s | log timestamps, T14 |
| UserService bound (one run) | 40 s | 120 s, self-exit | log timestamps, T25 |
| Apply to verdict | 30 s typical | 90 s hard deadline, every retry included; if a call is active, within 15 s of hang-up | T7, T8 worst-case timing log |
| Re-apply after reboot on Wi-Fi | 60 s | 120 s | T9 |
| Battery: background work | 0 polling while idle; IMS read every 5 s only during a check; 1 USSD check a day, idle only | 1 partial wake lock, 120 s max, only during a check | `dumpsys batterystats` after 24 h |
| Runtime dependencies | 8 direct coordinates | 8 | CI step counts declared direct dependencies in the version catalogue, fails above 8 |
| Build effort | 32 h | 40 h | session log |
| Cost | KES 0 | KES 0 (GitHub free tier, public repo) | GitHub billing page |

**Reads as:** the app is small and quiet: shell identity is held for seconds, nothing polls while idle, and the whole build costs nothing but time. Source: F1, F15, F16, 2026-12-11.

### M10 Options and decisions

| Decision | Option | For | Against | Chosen |
|---|---|---|---|---|
| Privilege path | **A. Shizuku (as Pixel IMS)** | No shell credential in our app; no INTERNET; start-on-boot gives no-tap reboots on Wi-Fi; mature | Second app; Android 17 Shizuku bugs (authorised list) | **Yes** |
| | B. Built-in ADB client (as IMS for Pixel) | One app | App holds a standing shell credential (B10); needs INTERNET and mDNS; more code with shell reach; same Wi-Fi limit after reboot | No in v1.0; revisit only with a Keystore-held, non-exportable key (proposal P1 below) |
| | C. Root / Magisk | Persistent through reboot | Breaks Play Integrity (banking, M-PESA app); out of scope | No |
| Code base | **Fork Pixel IMS (GPL-3.0), cut to purpose** | Proven broker, re-applier, tests; licence allows it | Large app; many features we delete | **Yes**, with credit |
| | Clean build | Smaller | Re-learns two years of fixes | No |
| | Copy IMS for Pixel | Simple | No licence: not allowed | No |
| Key editing | **Compiled allowlist (23 keys, values ranged, 11 controls)** | Cannot break emergency or SMS by mistake | Advanced users want more | **Yes** (they can use Pixel IMS) |
| Updates | **GitHub Releases + Obtainium, no in-app check** | Zero egress; Obtainium verifies the signing key | Manual unless Obtainium is installed | **Yes** |
| Release signing | **On the Lenovo, key never on GitHub** | A stolen token cannot ship a trusted update | Brian runs one script per release (about 2 min) | **Yes** (red team R1-3) |
| | Sign in CI with secrets | No manual step | Secrets theft = trusted malicious update to every install | No |
| | In-app GitHub check | Convenient | Needs INTERNET (B3) | No |
| Persistence | **Re-apply on Shizuku start only** | Works today; a restart stays a clean way back | No-tap only on Wi-Fi | **Yes** (E1 VoIMS opt-in moved to proposal P4: a persistent write removes the escape hatch, S4-5) |
| Hidden API access | **Own `compileOnly` stub module + HiddenApiBypass** | No third-party jar at build time | We maintain about 60 lines of stubs | **Yes** |
| UI | **Compose + Material 3, own palette** | Native, accessible, dynamic type | Larger than Views (about 2 MB) | **Yes** |
| Shell boundary | **Upstream `INSTR_FLAG_NO_RESTART`, one `:privileged` module** | Keeps the safety net alive; honest about uid-wide reach | No process isolation | **Yes** (a separate `:broker` process would force-stop the package, S4-3, C4-7) |
| APK weight | **8 direct coordinates, about 6 MB** | Small attack surface | Fewer conveniences | **Yes** (IMS for Pixel ships about 23 MB) |

**Reads as:** each choice removes a finding from the critic report; the one real trade (one app versus no shell credential) went to safety. Source: critic report §6 and §7, 2026-12-11.

### M11 Test map: what proves each acceptance criterion

| Id | Acceptance criterion | Test | Gate |
|---|---|---|---|
| T0 | Kill test passes on Brian's phone before code (critic §5) | Pixel IMS 1.5.0 + `carrier_ussd_method_int=2`, call, `*144#`, `*334#` | Before build |
| T1 | GPL-3.0 headers and credits present | `reuse lint` | CI |
| T2 | No INTERNET permission | `aapt2 dump permissions` in CI, fail if present | CI |
| T3 | No socket or HTTP code | grep for `Socket`, `URL(`, `HttpURLConnection`, `okhttp` | CI |
| T4 | Builds on a clean SDK with no patched jar | CI on a fresh runner | CI |
| T0b | Spike before the build: UserService read of IMS state and the ECBM read work as shell on Android 17; the broker under NO_RESTART leaves the Verify service alive | throwaway build on the phone | Before build |
| T5 | Allowlist rejects 100% of keys outside the 23, every blocked name and every out-of-range value (USSD 0, 1 and 3); presets never emit 0; every offered preset has a check code | JVM unit tests | CI |
| T6 | Release certificate matches the published SHA-256 | `apksigner verify --print-certs` | Release |
| T7 | VoLTE registers on Safaricom; `*144#` and `*334#` work; a call out, a call in, an SMS each way and an M-PESA STK prompt work on each SIM; Airtel to Safaricom (off-net) call recorded; Apply blocked without CALL_PHONE | manual on the Pixel 9 Pro, 3 runs | Device |
| T8 | Rollback starts by 90 s after Apply with every timeout hit (or within 15 s of hang-up when a call spans the deadline); with Shizuku stopped, Home shows "Not undone yet", never Stock, and a restart clears the owed marker; app in the background and screen off; IMS read stubbed to unknown rolls back with "could not verify"; with Shizuku stopped, the full-screen alert shows, and with `USE_FULL_SCREEN_INTENT` revoked the fallback notification shows; no rollback timer runs during step 4 | debug build forces each failure; stopwatch log | Device |
| T9 | Reboot on Wi-Fi restores VoLTE and re-runs the USSD check with no tap within 120 s; a forced USSD failure after reboot rolls back | 3 reboots | Device |
| T10 | Every feature row carries a true honesty tag | copy review against the critic report | Review |
| T11 | eSIM plus physical SIM each apply to the right subscription, and `resetIms` hits only that SIM's slot (a call on SIM 2 survives an Apply on SIM 1); an Apply on SIM 2 with SIM 1 registered and SIM 2 not rolls back (the read is by subId) | Safaricom eSIM + Airtel physical | Device |
| T12 | Foreign carrier apps listed, step shown, nothing disabled without confirm | test on a phone with `com.verizon.*`, else unit test | Device |
| T13 | Route closed: app writes nothing and says so | mocked `SecurityException` | CI |
| T14 | Memory under 80 MB, broker under 10 s | `dumpsys meminfo`, logs | Device |
| T15 | Exactly 4 exported components; none can trigger a write | fuzz app + manifest lint listing the exact set | CI + device |
| T16 | Forged broker arguments (unknown flag, out-of-range mask, two of preset, mask and CLEAR at once), and a stored set holding a blocked key, all write 0 keys | `am instrument` with bad args; tampered `OverrideSet` file + reboot | Device |
| T17 | Changed dependency checksum fails CI | tamper test in a branch | CI |
| T18 | Update signed with another key is refused | install test APK | Device |
| T19 | Backup produces no data | `bmgr backupnow` | Device |
| T20 | Masker removes identifiers | JVM unit test | CI |
| T21 | After Undo or rollback, 0 re-apply attempts in the next 5 minutes (the CARRIER_CONFIG_CHANGED loop is closed) | `logcat` after a forced rollback | Device |
| T22 | Accessibility: TalkBack reads every control; 200% font; contrast 4.5:1 | Accessibility Scanner + manual | Device |
| T23 | No emergency key written; the live emergency domain-selection and SMS-over-IMS values are recorded before and after Apply and shown in Health under "Not tested" (no test call to 112) | `dumpsys carrier_config` diff + screenshot | Device |
| T24 | M-PESA app, Safaricom app and Brian's banking apps open with developer options on and wireless debugging off | manual | Device |
| T25 | Broker adopts exactly 2 permissions; no `startDelegateShellPermissionIdentity`; only `:privileged` references `rikka.shizuku`, with 0 third-party deps beyond Shizuku-API; UserService has exactly 3 methods, `daemon(false)`, and no uid-2000 process of ours 15 s after `am force-stop` mid-run; hung broker stopped at 10 s by an in-process watchdog that drops the shell identity and calls `finish()`, never by killing the process (it shares the process with the safety net) | static check + unit test + device | CI + device |
| T26 | After an unattended reboot, wireless debugging is off within 120 s, only after the re-apply, and Shizuku stays running | 3 reboots, log order | Device |
| T27 | Auto re-apply stops after 3 per boot, including a crash 70 s after each write | debug build fault injection | Device |
| T28 | Taps through an overlay on Apply are dropped | overlay test app | Device |
| T29 | Sign script refuses an unattested APK, a genuinely attested APK built from a tag Brian did not sign, and a signed tag over an unsigned commit | tampered APK; test tags on a branch | Release |
| T30 | Workflows pass zizmor; no `pull_request_target`; read-all default | CI | CI |
| T31 | Hidden-API exemptions limited to 4 prefixes | unit test | CI |
| T32 | A Shizuku with a different signing certificate blocks Apply (advisory control, see M7) | test APK | Device |
| T33 | A call in progress survives a re-apply; the write happens after hang-up | trigger re-apply mid-call | Device |
| T34 | The Verify foreground service starts from BOOT_COMPLETED on Android 17 and survives screen-off; a late Shizuku (Wi-Fi joined 10 min after boot) and `am crash com.android.phone` each re-apply through an expedited job within 120 s, or post "Tap to turn HD calls back on" if the job is refused; a job force-stopped at 60 s leaves either a clear or the notice, never VoLTE on with nothing shown, with no `ForegroundServiceStartNotAllowedException` | 3 reboots, screen off; late Wi-Fi; phone crash | Device |
| T35 | Daily USSD check runs as a platform `JobScheduler` job (no WorkManager), only with the screen off, idle and no call; one failure retries in 15 min, two roll back and notify | debug clock + forced failures | Device |
| T36 | Each of the 11 controls writes exactly its key set; turning one off leaves the other overrides byte-identical after the clear and re-apply; the review sheet's keys equal the broker bundle for every preset; dependent controls are disabled until their parent is on | JVM unit test over the control table | CI |
| T37 | Every screen in mock-up v4 exists in the build with the same motion tokens and every control has a destination; every blocked state (Shizuku stopped, a permission denied, certificate mismatch, route closed, waiting for a call, clear owed) shows the Home "Blocked" card with its reason and one action; edge-to-edge and predictive back work; all motion off under "Remove animations" | screenshot walk + `animator_duration_scale 0` | Device |
| T38 | Lint fails on `getImei`, `getSubscriberId`, `getIccId` anywhere | lint rule | CI |
| T39 | Broker with the call-state or ECBM read stubbed to fail writes 0 keys | unit test | CI |
| T40 | No persistent telephony write in the code | grep for `persistent=true`, `setVoNrEnabled`, `setAdvancedCallingSettingEnabled` | CI |

**Reads as:** 42 tests (T0, T0b, T1 to T40), 16 gated automatically in CI; T0 and T0b run on Brian's phone before any code, and the 3 that matter most after that (T7 USSD, T8 safety net, T23 emergency) run before release. Source: this sheet, 2026-12-11.

## 4. Release and install plan (GitHub to Brian's phone)

1. **Repo.** Public `bgachichio/myPixelIMS`, GPL-3.0-or-later, `main` protected (signed commits required, required status checks on). Files: `app/`, `hidden-api-stubs/`, `docs/build-sheet.md` (this sheet), `docs/critic-report.md`, `docs/red-team.md`, `SECURITY.md`, `PRIVACY.md` ("collects nothing; no network permission"), `README.md` with install steps and the signing fingerprint, `CLAUDE.md` with the two house lines.
2. **CI** (`.github/workflows/gate.yml` on every push, `release.yml` on a `v*` tag; tags protected by a ruleset, and only a signed tag Brian made on `main` is ever signed): ktlint, unit tests, the T2 and T3 permission and socket checks, CodeQL, OSV-Scanner, gitleaks, zizmor, wrapper validation, Gradle dependency verification; the release job builds an **unsigned** APK and a build provenance attestation. On the Lenovo, `scripts/sign-and-publish.sh v1.0.0` downloads it, runs `gh attestation verify`, checks every commit since the last release with `git verify-commit` against the Lenovo's allowed-signers file, signs (v2 + v3) with the offline key, runs `apksigner verify`, and uploads the signed APK and its SHA-256 with `gh release upload`.
3. **Install on the Pixel 9 Pro (one time, from the Lenovo).** Turn on USB debugging, plug the phone in, run `scripts/install-first.sh v1.0.0`: it downloads the APK, runs `apksigner verify --print-certs` against the fingerprint in the repo, then `adb install`. (A browser install is possible, but a look-alike APK could print the real fingerprint in its own About, so the Lenovo check is the trusted path.) Install Shizuku from Google Play, start it with wireless debugging, and turn on its "Start on boot" option. Open myPixelIMS, grant Shizuku, tap **Apply Kenya preset**.
4. **Updates.** Obtainium (optional) watches the GitHub repo and refuses an APK signed with another key. Or repeat step 3; Android keeps the data because the key matches.
5. **Developer verification (before 2027).** Register the package name `org.gachichio.pixelims` and the signing key in the Android Developer Console (free, limited-distribution account). If it is not done in time, `adb install` from the Lenovo still works (exempt, F13).

## 5. Proposals for Brian (not in v1.0 unless he says so)

| # | Proposal | Why |
|---|---|---|
| P1 | One-app mode: a built-in ADB client whose key lives in Android Keystore, non-exportable, used only during a run | Removes the Shizuku install; costs INTERNET (localhost) and more shell-reaching code |
| P2 | Publish on Google Play | Reaches more Kenyan Pixel owners; needs Brian's Play developer account. Treat as unlikely to pass: HiddenApiBypass and a shell broker sit badly with Play's Device and Network Abuse policy, `specialUse` needs a Console declaration and video, and `USE_FULL_SCREEN_INTENT` is limited to calling and alarm apps |
| P3 | More languages (beyond English and Kiswahili, in v1.0) | Welcome by pull request; each needs a native reviewer |
| P4 | "Keep VoLTE through restarts" (VoIMS opt-in, was E1) | Would remove the reboot gap, but it is a persistent write that survives a restart and maybe an uninstall; needs its own threat row, a clear-on-Undo path and the copy "a restart no longer undoes this" |
| P5 | Opt-in "emergency over 3G/2G first" | Would lower the 112-over-4G risk, but means writing an emergency key, which v1.0 blocks by name; needs its own threat row |

## 6. Feature parity (Pixel IMS v1.5.0 and IMS for Pixel v1.1.0)

Every feature of both apps, and every other Pixel feature people ask to unlock, with what myPixelIMS does about it. Source: `Moder.kt` and both READMEs (F18), 2026-12-11.

| Feature | Pixel IMS | IMS for Pixel | myPixelIMS switch (keys written) | Default |
|---|---|---|---|---|
| 4G calling (VoLTE) | yes | yes | 4G calling (`carrier_volte_available_bool`, `editable_enhanced_4g_lte_bool`, `enhanced_4g_lte_on_by_default_bool`, `carrier_volte_provisioning_required_bool` false) | On, Kenya preset |
| Video calls (ViLTE) | yes | no | Video calls (`carrier_vt_available_bool`) | On, Safaricom |
| 5G NSA and SA | yes | yes | 5G: carrier default (no override), NSA, or NSA and SA (`carrier_nr_availabilities_int_array` 1, 2) | NSA |
| 5G calling (VoNR) | yes | yes | 5G calling (`vonr_enabled_bool`, `vonr_setting_visibility_bool`) | Off |
| Wi-Fi calling | yes | yes | Wi-Fi calling (`carrier_wfc_ims_available_bool`, `editable_wfc_mode_bool`, `carrier_default_wfc_ims_enabled_bool`, `carrier_wfc_supports_wifi_only_bool`, `show_wifi_calling_icon_in_status_bar_bool`) | Off |
| Wi-Fi calling abroad | yes | yes | Wi-Fi calling abroad (`carrier_default_wfc_ims_roaming_enabled_bool`, `editable_wfc_roaming_mode_bool`) | Off |
| Backup calling (cross-SIM) | yes | no | Backup calling (`carrier_cross_sim_ims_available_bool`) | Off, tagged |
| Call forwarding over IMS (UT) | yes | yes | Call forwarding over 4G (`carrier_supports_ss_over_ut_bool`) | Off |
| LTE+ / 4G+ indicator | yes (`hide_lte_plus_data_icon_bool` only) | yes (threshold) | 4G+ icon (`hide_lte_plus_data_icon_bool` false, plus `lte_plus_threshold_bandwidth_khz_int` 0 from IMS for Pixel) | Off |
| 4G label, data icon | yes | no | Show "4G" (`show_4g_for_lte_data_icon_bool`, `always_show_data_rat_icon_bool`) | Off |
| IMS status in Settings | yes | no | always on with a preset (`show_ims_registration_status_bool`) | On |
| USSD route | no | no | USSD via 3G/2G (`carrier_ussd_method_int` 2) | On, locked for a preset |
| Dual SIM and eSIM | yes | yes | per subscription, chips on Home | yes |
| Live status | yes (shell read) | yes (polling) | IMS state read through the UserService during checks only; Home shows the last check and its time; call state by `TelephonyCallback` | yes |
| One-tap restore | yes | yes | Undo all on this SIM | yes |
| Re-apply after restart | yes | no | yes, with the USSD re-check | On |
| Languages | 5 | 3 | English, Kiswahili | system |
| **Not carried over** | | | | |
| Free key editor and config dump | yes | no | no: one wrong key can break 112 or SMS; Pixel IMS stays available for experts | |
| IMS user-agent string | yes | no | no: a free string sent to the carrier, an identity spoof surface | |
| Adding APNs (`allow_adding_apns_bool`) | yes | no | no: data routing, outside this app's job | |
| SS over CDMA | yes | no | no: no CDMA network in Kenya, so it would be dead code | |
| Cross-SIM on opportunistic data | yes | no | no: needs an opportunistic subscription Kenyan SIMs do not have | |
| Wi-Fi calling name format index | yes | no | no: cosmetic, and the index list differs by build, so no safe range | |
| In-app update check | yes | no | no: needs INTERNET; Obtainium or Releases instead | |
| Built-in ADB client | no | yes | no: a standing shell credential in the app (proposal P1) | |
| **Locked Pixel features outside carrier config** | | | | |
| RCS chats | | | cannot: switched off at Google's end in Kenya; shown in Health | |
| Call recording, Call Screen, Hold for Me, Direct My Call, Call Notes | | | cannot: region-locked by Google server flags; changing them needs root (Play Services data), which breaks Play Integrity and M-PESA | |
| Satellite SOS | | | cannot: needs Google and carrier agreements per country | |
| Visual voicemail | | | cannot: a carrier service, not a phone setting | |

**Reads as:** every carrier-config feature of both apps is here as one of 11 controls, off unless it can work in Kenya; what is left out is either unsafe (free editor, user agent, APNs), dead in Kenya (CDMA, opportunistic data), or not a phone setting at all (RCS and the region-locked Google features).
