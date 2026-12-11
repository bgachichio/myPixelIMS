# CRITIC REPORT · myPixelIMS · Idea + Code (design) · HEAVY · 2026-12-11

**VERDICT: robust with fixes.** Build it as a narrow, honest, Kenya-first tool. It can remove the phone-side block on VoLTE, video calling and 5G NSA. It cannot make the network accept a feature the carrier has not switched on, and it cannot bring back RCS. Google can close the route in any monthly update.

**Top risk:** K6. With VoLTE on, Safaricom USSD fails, and USSD is how M-PESA is reached (Pixel IMS issue #517, Pixel 10 Pro, 2026-11-29). An enabler that breaks M-PESA does more harm than no enabler. myPixelIMS therefore sets USSD to the 3G/2G route by default on Kenyan SIMs, tests it after every apply, and undoes the change if the test fails.

Companion files: `build-sheet.md` (the design as maps), `mockup/index.html` (how it looks), `myPixelIMS - Red Team 2026-12-11.md` (security attack rounds 1 and 2).

---

## 1. Frame

| Line | Content |
|---|---|
| Target and type | Two bypasses, Pixel IMS by Kyujin Cho (`kyujin-cho/pixel-volte-patch`, v1.5.0, GPL-3.0) and IMS for Pixel (`svenuks/ImsForPixel`, v1.1.0, no licence file), plus the idea of a better app of our own, **myPixelIMS** |
| Claim | On a Pixel 9 Pro used in Kenya (Safaricom, Airtel, Telkom), a sideloaded app without root can turn on VoLTE, video calling, 5G and, where the carrier supports them, VoNR and Wi-Fi calling. It must survive reboots and monthly updates, never break M-PESA, USSD or emergency calls, and stay secure enough to pass Android 17 and Google Play's rules |
| Stakes | Brian's daily phone. A wrong carrier override can break calls, USSD (M-PESA) or emergency calling. It is reversible (overrides live in memory, and a reboot clears them), but the harm in the meantime can be real. The repo is public, so other Kenyan Pixel owners will install it too |
| Defect model | A defect is anything that (a) breaks calling, USSD, SMS or emergency calling; (b) claims a feature it cannot deliver; (c) lets another app, a network attacker or a compromised update gain shell-level power through our app; (d) leaks IMSI, ICCID, IMEI or phone numbers; (e) breaks a licence. **Trusted:** Android itself, the Pixel modem firmware, Shizuku as published by RikkaApps, Brian as the phone's owner. **Severity:** Critical, High, Medium, Low, after the six questions (`critic` §7.3) |
| Out of scope | Rooting, Magisk, kernel or partition changes; the carrier's network side (HSS, P-CSCF, ePDG, Jibe); phones other than Tensor Pixels |

---

## 2. Sources

| Rung | Source | Grade | Date |
|---|---|---|---|
| 1 Foundations | AOSP `CarrierConfigManager`, `ImsManager.isVolteEnabledByPlatform()` logic, as quoted in Pixel IMS README and issue #522 (android-17.0.0_r2) | B | 2026-12-02 |
| 1 | 3GPP: VoLTE (IMS over LTE) needs the network's IMS core to accept the subscriber; VoNR needs a 5G standalone core (Wikipedia, Voice over NR, summary of 3GPP) | C | read 2026-12-11 |
| 2 Consensus | Pixel IMS README.en.md, `CLAUDE.md`, troubleshooting guide, source (`BrokerInstrumentation.kt`, `InstrumentationStarter.kt`, `ConfigReapplier.kt`, manifest) | A (code read) | 2026-12-08 |
| 2 | IMS for Pixel README, manifest, `build.gradle`, `BrokerInstrumentation.kt`, `MainActivity.kt` | A (code read) | 2026-10-17 |
| 3 Frontier | Pixel IMS issue #398: `overrideConfig with persistent=true only can be invoked by system app` (A16 QPR2 Beta 3) | A (log) | 2025-10-16 |
| 3 | Pixel IMS issue #522: VoIMS opt-in column may keep basic VoLTE across reboots; read from source, **not tested on a device** | B | 2026-12-02 |
| 3 | Pixel IMS issue #517: USSD fails on Safaricom with VoLTE on; maintainer suggests `carrier_ussd_method_int` 2 or 0, untested | A (user report) | 2026-11-29 |
| 3 | Pixel IMS PR #499: shell identity through `UiAutomation.adoptShellPermissionIdentity()` from a Shizuku UserService, verified on Pixel 11 Pro XL, Android 17 | A | 2026-11-25 |
| 3 | Android Authority, "Pixel IMS broken by October update" and the fix that followed (`pixel-ims-broken-october-update-3606444`, `pixel-ims-update-fix-3606811`) | C | 2025-10 |
| 3 | Android Authority, Pixel VoLTE through GSMA NSX data: Pixel 11 and newer only, no plan for older phones (`google-pixel-volte-support-gsma-3717731`) | C | 2026 |
| 3 | Android Authority and Ostorlab on developer verification: first wave Brazil, Indonesia, Singapore, Thailand; global from 2027; ADB installs exempt | C | 2026 |
| 3 | Shizuku issues #2095, #2681: Android 17 authorised-apps list empty; permission still grantable from the app's settings | B | 2026 |
| 4 Dissent | tech-ish, Business Daily: RCS stopped on Safaricom, Airtel and Telkom; Safaricom says "It is not our service; it is Google's" and later advised customers to turn RCS off | C | 2025-11-13 |
| 4 | Kenya Talk thread on Tensor Pixels on Safaricom (anecdote) | D | about 2024 |
| 4 | Mascom International, Pixel network issues in Kenya (vendor post) | D | 2026-11 |
| 5 Base rates | Pixel IMS: 3,156 stars, 534 issues, **broken twice in 14 months** by Google (Oct 2025 persistent block, Android 17 hidden-API removal) | A | 2026-12-11 |
| 5 | Safaricom VoLTE live since June 2019 for approved devices (Safaricom press release; Capital FM) | B | 2019-06 |
| 5 | Airtel Kenya VoLTE live since 2023; calls to other Airtel numbers only, per its own page | B | 2023, read 2026-12-11 |

**Gaps.** No current (2025 to 2026) official source on Safaricom 5G SA, VoNR or Wi-Fi calling for imported phones: every claim about them below is marked **assumed** and has a test on Brian's phone. No Google statement on the October 2025 change. Equitel's MCC/MNC is from memory and is verified on the device before a preset uses it.

---

## 3. Knowledge map

| Layer | Item | Can it bend? |
|---|---|---|
| **0 Invariants** | (a) A process can never hold more power than the identity it runs as: shell cannot do what only a system app may (`persistent=true` is refused even to root). (b) An override held in memory dies with its process: `com.android.phone` restarts on every reboot, so every override must be written again. (c) Registration is a two-party handshake: the phone asks, the carrier's IMS core decides | Never |
| **1 Domain laws** | `isVolteEnabledByPlatform()` order: debug property, VoIMS opt-in, then device and carrier config and GBA. USSD over IMS needs the network to support it; otherwise it must fall back to the 2G/3G route. VoNR needs 5G SA. Wi-Fi calling needs the carrier's ePDG to accept the SIM | Rarely |
| **2 Regularities** | Safaricom accepts IMS registration from Pixels once the phone side is unlocked (#517 shows "Registered"). Google closes these routes about once a year. Carriers retire 2G/3G over time | With conditions |
| **3 Conventions** | Shizuku as the privilege broker; an embedded ADB client; Jetpack Compose; GitHub Releases; an in-app update check; an Expert Mode that edits any key | Freely: the deletion candidates |
| **4 Open questions** | Does the VoIMS opt-in survive a reboot on the Pixel vendor IMS stack? Is Safaricom 5G SA or VoNR live? Will Android 18 keep `UiAutomation.adoptShellPermissionIdentity()` for instrumentation started by shell? | Unknown: each gets a test, none is assumed |

```mermaid
%%{init: {'theme':'base','themeVariables':{'fontFamily':'Inter, system-ui, sans-serif','fontSize':'14px','primaryColor':'#F4F1EA','primaryBorderColor':'#8A8578','primaryTextColor':'#1F1D1A','lineColor':'#6B665C'}}}%%
flowchart LR
  classDef new fill:#DCEBE4,stroke:#2F6F57,stroke-width:2px;
  classDef ext fill:#E7EEF0,stroke:#4F6F7A;
  classDef assumed fill:#FFF4DC,stroke:#B7791F,stroke-dasharray:4 3;
  classDef risk fill:#FBE4E1,stroke:#B3392B,stroke-width:2px;
  U["Brian taps Apply<br/>1 tap, Kenya preset"]:::new ==>|"shell identity<br/>via Shizuku, 1 run"| O["overrideConfig, in memory<br/>dies with com.android.phone"]:::risk
  O ==>|"phone side unlocked<br/>VoLTE, ViLTE, NR NSA"| P["Pixel IMS stack<br/>Tensor G4 modem"]:::ext
  P ==>|"SIP REGISTER"| N["Carrier IMS core<br/>decides, not us"]:::ext
  N -->|"accepts: HD calls"| V["VoLTE registered<br/>Safaricom: yes in #517"]:::ext
  N -.->|"USSD over IMS<br/>not supported"| X["M-PESA USSD fails<br/>unless method 2"]:::risk
  N -.->|"no SA core seen"| R["VoNR: assumed absent"]:::assumed
  N -.->|"ePDG for imports?"| W["Wi-Fi calling: assumed absent"]:::assumed
  G["Google, monthly update"]:::risk -.->|"may close route<br/>2 breaks in 14 months"| O
  J["Jibe and carriers<br/>RCS off since 2025-11"]:::ext -.->|"no on-device fix"| P
```
**Reads as:** the app controls only the left half of one handshake; the carrier decides the rest, and Google can cut the first arrow. Source: Pixel IMS #398, #517, #522; tech-ish 2025-11-13; 2026-12-11.

**Skills map.**

| Discipline | Shown by Pixel IMS | Shown by IMS for Pixel |
|---|---|---|
| Android telephony internals (carrier config, IMS) | Strong | Medium |
| Android privilege model (instrumentation, shell identity) | Strong | Medium |
| Kenyan carrier behaviour (USSD, M-PESA, dual SIM) | Weak (moved to Discussions) | None |
| Secure Android engineering (backup, signing, exported parts, supply chain) | Medium | Weak |
| Safety engineering (rollback, emergency calls) | Weak | Weak |
| Licensing | Correct (GPL-3.0) | Broken (README says MIT, no LICENSE file) |
| Honest product copy | Good | Weak (overclaims) |

**Where a soft layer is treated as hard.** IMS for Pixel treats "Carrier Aggregation (LTE+)" as a feature it turns on; the key it sets (`lte_plus_threshold_bandwidth_khz_int = 0`) only changes when the status bar shows the LTE+ icon. Both apps treat "IMS Registered" as "calls work", but registration says nothing about USSD or emergency routing (Layer 1).

---

## 4. Steelman

Pixel IMS is the best rootless answer to a real problem: Google sells Pixels in about 30 countries, and everywhere else a Tensor Pixel ships with no carrier config, so it never asks for VoLTE even where the network would accept it. Kyujin Cho found the one lever that does not need root (carrier config overrides through shell identity), kept it working through two Google closures within weeks each time, moved from hidden APIs to the public `UiAutomation` route, added re-apply after reboot, a loop guard, crash reports with identifier masking, and unit tests. It is open source, on Google Play, and does not lie about what it does. IMS for Pixel's contribution is product sense: one APK, no second app, per-SIM toggles, a one-tap action and an honest note that changes are lost on reboot. **What we learnt:** the lever is narrow and fragile, the hard problems are now persistence, carrier-specific side effects and trust, not the override itself.

---

## 5. The case (idea mode)

| Case | What happens | Probability (12 months) |
|---|---|---|
| **Best** | Kenya preset gives Brian HD VoLTE and video calls on Safaricom, 5G NSA where Safaricom has it, M-PESA unaffected; the VoIMS opt-in keeps VoLTE through reboots; Kenyan Pixel owners find the repo and star it | 0.25 |
| **Base** | VoLTE and video work; USSD needs the CS route and is fine; after each reboot Shizuku starts itself on Wi-Fi and myPixelIMS re-applies within a minute; away from Wi-Fi after a reboot, calls fall back to 3G/2G until home; one Google update breaks it for 2 to 6 weeks until a fix | 0.55 |
| **Worst** | Google closes shell access to `overrideConfig` entirely (as it did for `persistent=true`), or Safaricom rejects non-approved IMS devices; the app shows "route closed on this build" and does nothing harmful | 0.20 |

**Kill criteria.** Stop building if (1) on Brian's phone, IMS does not register on Safaricom with the Kenya preset after three clean tries; or (2) USSD fails with every `carrier_ussd_method_int` value while VoLTE is registered; or (3) Android blocks shell from `overrideConfig` on the current Pixel 9 Pro build.

**Cheapest test that kills it first (30 minutes, before any build):** on the Pixel 9 Pro, install Shizuku and Pixel IMS 1.5.0, apply VoLTE plus `carrier_ussd_method_int = 2` on Safaricom, then dial `*144#` and `*334#`, make a call, check `*#*#4636#*#*`. If that passes, the core of myPixelIMS is proven and the rest is engineering.

---

## 6. Findings

Evidence: A = read in code or log, B = standard or source code quoted by a maintainer, C = press, D = anecdote (a lead only). Independence: these were found and verified in separate passes by the same agent; the security findings are re-attacked by a fresh agent in the red team file (round 2).

### 6.1 Connectivity in Kenya and other non-launch markets

| ID | Root cause | Mechanism | Evidence | Severity | Confidence |
|---|---|---|---|---|---|
| K1 | Google ships no carrier config for Kenyan carriers | `isVolteEnabledByPlatform()` sees no `carrier_volte_available_bool`, so the phone never asks for IMS; calls use 3G/2G (CSFB) | A (AOSP logic, both READMEs) | High | High |
| K2 | Same as K1 | On 2G a call stops data; HD voice and video calls are absent; call set-up is slower | B (3GPP CSFB behaviour) | Medium | High |
| K3 | Kenya's 2G/3G will be retired one day | A phone with no VoLTE then cannot call at all | C (regional pattern); no Kenyan date found | High when it comes | Low (date unknown) |
| K4 | No NR entries for Kenyan carriers in Pixel config | 5G icon never shows on Safaricom NSA cells | D (community reports) | Medium | Medium (assumed; test on device) |
| K5 | VoNR needs a 5G SA core | No evidence Safaricom runs SA for consumers; turning VoNR on can do nothing or cause failed set-ups | C (3GPP) + gap | Low | Medium |
| K6 | USSD over IMS not served on Safaricom | With VoLTE registered the phone sends USSD over IMS, gets an error: "Connection problem or invalid MMI code". M-PESA USSD fails | A (#517) | **Critical** | High |
| K7 | Emergency calls follow carrier config | An override that touches emergency keys could route 112 or 999 over IMS the network does not serve | B (AOSP domain selection) | Critical if touched | Medium |
| K8 | Pixels imported from the US keep carrier apps | Verizon or T-Mobile system apps push their own IMS settings and block registration | A (Pixel IMS troubleshooting) | Medium | High |
| K9 | Dual SIM and eSIM are common (Safaricom plus Airtel) | Each subscription needs its own override; IMS for Pixel invents a slot for eSIMs (see B12) | A | Medium | High |
| K10 | Reboot clears overrides; Shizuku and wireless debugging need Wi-Fi | After a reboot away from Wi-Fi, VoLTE stays off until the next Wi-Fi network | A (#398, Shizuku docs) | Medium | High |
| K11 | Google treats this route as a privilege-escalation hole | A monthly update can break the app without notice (October 2025, Android 17 hidden-API removal) | A + C | High | High |
| K12 | Wi-Fi calling needs the carrier's ePDG to accept the SIM | Toggle shows on, calls do not go over Wi-Fi in flight mode | A (Pixel IMS troubleshooting) | Low | Medium (assumed for Kenya) |
| K13 | RCS in Kenya runs on Google's Jibe, switched off for Kenyan carriers from late 2025 | No carrier config key can make Jibe serve the number | C (tech-ish, Business Daily) | Medium (cannot be fixed by us) | High |
| K14 | Developer verification for sideloaded apps, global from 2027 | An unregistered app may be blocked from install by package installer on certified devices; ADB installs are exempt | C | Medium | Medium |

### 6.2 The two bypasses

| ID | App | Root cause | Mechanism | Evidence | Severity | Confidence |
|---|---|---|---|---|---|---|
| B1 | Both | Privilege comes from shell identity and hidden APIs | Any closure by Google stops the app; a crash can bring down `com.android.phone` (it did in #398) | A | High | High |
| B2 | Pixel IMS | Expert Mode writes any carrier config key | A user can change emergency or SMS keys and break emergency calls without warning | A (source) | High | High |
| B3 | Pixel IMS | Update check calls the GitHub API | Needs `INTERNET`; a network attacker cannot inject code, but the app leaks that it is installed, and the permission widens what a compromised library could do | A | Low | High |
| B4 | Pixel IMS | Compiled against a third-party patched `android.jar` | A modified jar at build time is a supply-chain path into the APK | A (README) | Medium | Medium |
| B5 | Pixel IMS | `allowBackup="true"` | Excludes cover overrides and reports; future files are backed up by default | A | Low | High |
| B6 | Pixel IMS | Depends on Shizuku | Shizuku has its own Android 17 bugs (#2095, #2681); one more app to trust | B | Low | High |
| B7 | Pixel IMS | No carrier presets; USSD fix only through Expert Mode, untested | A Kenyan user turning VoLTE on breaks M-PESA and does not know why | A (#517) | High | High |
| B8 | IMS for Pixel | No LICENSE file (README claims MIT) | By default, all rights reserved: we may not copy its code | A (GitHub API 404 on licence) | High (legal) | High |
| B9 | IMS for Pixel | Release build signed with the debug config, minify off | Updates cannot be trusted to come from one stable key; no shrinking of reflection-heavy code | A (`build.gradle`) | Medium | High |
| B10 | IMS for Pixel | ADB private key kept as `kadb_private_key.pem` in `filesDir`, with `allowBackup="true"` | Any code in the app process (a compromised library) can use it for shell access whenever wireless debugging is on; the key can travel in a device-to-device transfer | A (`MainActivity.kt` line 117, manifest) | **High** | High |
| B11 | IMS for Pixel | Every feature on by default, including Wi-Fi calling roaming and `carrier_volte_provisioning_required_bool=false` | Turns on features the carrier does not serve; claims "Carrier Aggregation" when only the icon threshold changes | A | Medium | High |
| B12 | IMS for Pixel | eSIM with `simSlotIndex = -1` is mapped to an invented slot | `resetIms(slotIndex)` may reset the wrong SIM's IMS | A (`getActiveSimTargets`) | Medium | High |
| B13 | IMS for Pixel | Background loop opens ADB shell sessions to poll | Battery drain; a comment says it waits for the result while the command runs with `nohup ... &` | A | Low | High |
| B14 | IMS for Pixel | Two ADB libraries (`adblib` 1.3, `kadb` 2.1.1) | More code with shell reach; `adblib` is old | A | Low | High |
| B15 | Both | No automatic rollback | If service is lost after an apply, the user must find the app and undo it, or reboot | A | High | High |
| B16 | Both | "Registered" read as "working" | Registration does not test USSD, SMS or emergency routing | A | High | High |

**Confirmed 30 · unproven 0 · rejected 2.** Rejected: (R1) "the instrumentation in IMS for Pixel can be started by any app": only shell or root can start instrumentation, so no; (R2) "Pixel IMS's exported boot receiver lets any app trigger a re-apply": it only acts on protected broadcasts, and a re-apply only writes the user's own stored choices.

---

## 7. Hardening: the myPixelIMS design

Each row removes a root cause. These rows are the requirements in `build-sheet.md`.

| ID | Principle | Smallest fix in myPixelIMS | Test | Variants | Re-attack result | Residual risk |
|---|---|---|---|---|---|---|
| K6, B7, B16 | Fail-safe default; test first | Kenyan SIMs get `carrier_ussd_method_int = 2` (CS only); after apply, a guided USSD check (`*144#` balance, free) runs, and if it fails the app tries `0`, then rolls the USSD key back and says so | T7: dial `*144#` and `*334#` with VoLTE registered | Airtel `*131#`, Telkom; SMS delivery check | Holds if the Pixel stack honours the key; if not, the rollback leaves VoLTE off for that SIM and says why | Key ignored on some builds: then VoLTE must stay off on that SIM |
| K7, B2 | Least privilege; deny by default | No free-form key editor. An allowlist of 23 keys behind 11 controls (listed in `build-sheet.md` M5 and §6; 18 before red team round 2, 16 after it, 23 after the feature-parity check), typed and range-checked; emergency, SMS and APN keys are blocked in code | T5: unit test rejects any key off the list | Keys that arrive in a future preset file | A preset cannot add a key; the list is compiled in | An allowed key could still have a side effect we have not seen; the safety net (next row) covers service loss |
| B15, K11 | Negative feedback; graceful degradation | **Safety net:** after every apply, watch service state for 90 s; if voice service is lost, or IMS fails to register within 60 s, clear our overrides for that SIM and notify | T8: force a bad override in a test build, check auto-revert under 95 s | Phone process crash during apply | The net runs in our process; if `com.android.phone` crashes, overrides are cleared by the crash itself | A failure that appears after 90 s is not caught; the user has one-tap Undo and a quick settings tile |
| K10 | Redundancy and diversity | Re-apply on Shizuku start, boot, `CARRIER_CONFIG_CHANGED`, with a loop guard (3 tries, 30 s apart, per boot per SIM). Option: Shizuku "start on boot" through wireless debugging, so a reboot on Wi-Fi needs no tap. **Experiment E1:** the VoIMS opt-in route from #522, off by default, behind a test | T9: reboot on Wi-Fi, VoLTE back with no tap within 120 s; E1 result logged | Phone process restart without reboot | Holds on Wi-Fi; off Wi-Fi it degrades to 3G/2G calls and a notification | Away from Wi-Fi after a reboot, no VoLTE until Wi-Fi (unless E1 works) |
| B10, B14, B3 | Delete; least privilege | **No embedded ADB client and no `INTERNET` permission.** Shizuku is the only privilege path; the app holds no shell credential. No update check in the app: Obtainium or the GitHub page handles updates | T2: `aapt dump permissions` shows no INTERNET; T3: grep finds no socket code | Libraries that add INTERNET through manifest merge | Manifest merge check in CI fails the build if INTERNET appears | Shizuku itself must be trusted (it is open source and widely used) |
| B4 | Delete | No patched `android.jar`. Hidden calls go through a small `compileOnly` stub module written in this repo, plus reflection with capability checks | T4: build on a clean SDK | Future hidden calls | Stub module is reviewed code, about 60 lines | Stub signatures can drift; the capability check turns drift into "unsupported", not a crash |
| B5, B9 | Fail-safe defaults | `allowBackup="false"`, data extraction rules exclude everything; release signed with Brian's own release key (v2 and v3 schemes), R8 on | T6: `apksigner verify --print-certs` matches the published fingerprint | Debug builds | CI refuses to publish an APK whose certificate differs | Key loss: documented backup of the keystore |
| B8 | Law | GPL-3.0-or-later, crediting Kyujin Cho's Pixel IMS; no code from IMS for Pixel, ideas only | T1: licence header check | Bundled fonts and icons (OFL, Apache 2.0) | Clean | GPL obliges source with every binary: the repo is public, so met |
| B11, K5, K12, K13 | Honest status | Every feature row carries a tag: **Works in Kenya**, **Depends on carrier**, **Needs 5G SA**, **Icon only**, **Cannot fix on phone** (RCS) | T10: copy review against this report | New features | Copy reviewed in critic round 2 | None |
| B12, K9 | Correctness | Work by `subscriptionId` and the real `simSlotIndex`; never invent a slot; reset IMS per subscription | T11: eSIM plus physical SIM on Brian's phone | Two eSIMs | Holds | None known |
| K8 | Guided fix | Health check lists foreign carrier apps found on the phone and shows the exact `pm disable-user` step; runs only on Brian's tap, with a confirm | T12 | Factory reset | Holds | User may disable a needed app: the step names each package first |
| K14 | Reversibility | Register the package name for developer verification before 2027; install by `adb install` (exempt) as fallback | Checked on the Developer Console | Future rule changes | Holds | Rules may change |
| K11 | Fail visible | A capability probe runs at start: if Google closed the route, the app says so in one sentence and does nothing | T13: mock a `SecurityException` | Android 18 | Holds | The app stops working until a new route exists |

Order of work by severity removed per hour: K6 safety net and USSD preset (stroke of the pen), allowlist, no-INTERNET, backup and signing, then re-apply and E1 (needs a plan and a device).

---

## 8. Coverage ledger

| Family | Status | Findings or reason |
|---|---|---|
| Logic | applied | "Registered means working" (B16); "LTE+ enabled" equivocation (B11) |
| Mathematics | applied | Loop guard bounds (3 tries, 30 s); safety-net window 90 s; break rate 2 in 14 months (K11) |
| Physics | applied | In-memory override decays with its process (Layer 0 b, K10) |
| Natural sciences | applied | Opposition evolves: Google closes each route (K11, B1) |
| Systems | applied | Two-party handshake; USSD side effect is a second-order effect of VoLTE (K6); single point of failure in Shizuku (B6) |
| Economics and incentives | applied | Google's incentive is to sell Pixels where it supports them (NSX for Pixel 11 only); carriers' incentive to approve devices; RCS backend withdrawn (K13) |
| Evidence | applied | Kenya 5G and Wi-Fi calling claims graded D or gap, marked assumed |
| Human | applied | A user cannot tell why M-PESA broke (B7); everything-on defaults (B11) |
| Operations and engineering | applied | Rollback, re-apply, polling cost (B13, B15) |
| Security | applied | STRIDE in `myPixelIMS - Red Team 2026-12-11.md`; B10, B4, B3, B5 here |
| Time | applied | 2G/3G retirement (K3); developer verification 2027 (K14); Android 18 unknown |
| Ethics, law and reputation | applied | Licence (B8); a public repo that breaks M-PESA or emergency calls would harm strangers (K6, K7); Kenya Data Protection Act 2019: no personal data leaves the phone |
| Legibility | applied | Every change shown as a diff before apply; the app shows its signing fingerprint |

---

## 9. Notes (style, kept out of the findings)

- IMS for Pixel's README uses many emoji and superlatives; our copy will be plain.
- Pixel IMS's UI is a long toggle list; ours leads with one status and one action.

## 10. Honest limits of "passes Android 17, Android 18 and Google Play"

- **Android 17 (API 37):** target it, test on Brian's phone. The route works on Android 17 today (PR #499 verified).
- **Android 18:** it does not exist yet. We build to every published rule and keep the probe in K11, but no one can certify an app against an unreleased OS. Saying otherwise would be a false claim.
- **Google Play:** we meet the technical requirements (target API within a year, 16 KB page support, no restricted permissions, a "no data collected" Data safety form, privacy policy). Pixel IMS is on Play, so the category is allowed today. We are not publishing to Play (Brian is sideloading); listing it would need his developer account and a review we do not control.

**NEXT STEP:** run the 30-minute kill test in §5 on the Pixel 9 Pro with Pixel IMS 1.5.0 before writing code; its result decides the USSD default.
