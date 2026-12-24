# myPixelIMS · Design critique and red team · 2026-12-11

Three passes on the build sheet (`build-sheet.md`) and the mock-up (`mockup/index.html`), as Brian asked: a critic review of the design and its security features (round 0), a red team attack (round 1), then a fresh red team by an agent that saw neither round's reasoning (round 2). Each confirmed finding was fixed in the sheet and the mock-up before the next round. Mode: code (red, blue and white teams) and image and design. Class: HEAVY.

**Defect model** (white team, held for all rounds): a defect is a way that (a) another app, a network attacker, a compromised dependency or a compromised release could gain shell-level telephony power or Brian's identifiers through myPixelIMS; (b) the app could break calls, USSD, SMS or emergency calling; (c) a screen could mislead. **Trusted:** Android, the modem, Brian, Shizuku as published by RikkaApps (but not a look-alike). **Out of scope:** malware that already has root or an accessibility service on the phone (it already owns the device).

---

## Round 0 · Critic review of the mock-up v1 and the build sheet v1

### Red (findings)

| ID | Where | Finding | Mechanism | Evidence | Severity |
|---|---|---|---|---|---|
| C0-1 | Mock-up S3, sheet M5 | The review sheet says USSD goes "IMS first → 3G/2G" | AOSP's default for `carrier_ussd_method_int` is 0 (CS preferred). The #517 failure is the Pixel IMS stack sending USSD over IMS anyway, so the label invents a "before" value and hides that key 2 may not be honoured | AOSP `CarrierConfigManager` default; #517 maintainer: "may not honour this key on every build" | High (misleads on the M-PESA risk) |
| C0-2 | Sheet M7 row 2 | Control "broker checks the caller is shell through Binder origin" cannot be built | The broker runs inside our own process, started by `startInstrumentation`; there is no Binder caller to check. Anyone who can start instrumentation is already shell or root | Pixel IMS `InstrumentationStarter.kt`, `INSTR_FLAG_NO_RESTART` | Medium (a control that does not exist) |
| C0-3 | Sheet M4, M8 | Safety net watches for "no service" | With VoLTE broken, the phone usually still has CS (3G/2G) service, so "no service" rarely fires. The real failure is "IMS registered but voice or USSD broken" | Layer 1 (critic §3); #517 shows Registered while USSD fails | High |
| C0-4 | Sheet M6 I1 | The automatic `*144#` check has no permission behind it | Sending USSD needs `CALL_PHONE`; the sheet never asked for it. Doing it inside the broker would hold shell identity for 10 to 20 s | Android `TelephonyManager.sendUssdRequest` docs | Medium |
| C0-5 | Sheet M5 | `iccidHash` stored to match a SIM after reboot | Reading ICCID needs privileged phone state (shell); it is more personal data than the job needs | Kenya Data Protection Act 2019 (data minimisation) | Low |
| C0-6 | Sheet I2, setup screen | Shizuku "start on boot" turns wireless debugging on at boot | While wireless debugging is on, `adbd` listens on the Wi-Fi network (paired keys only). On a café or hotel network that is attack surface left open all day | Shizuku docs; Android wireless debugging design | Medium |
| C0-7 | Whole design | Developer options and debugging left on | Some banking and payment apps refuse to run with developer options or debugging on | D (user reports, unverified for M-PESA and Kenyan banks) | Medium (unproven: test T24) |
| C0-8 | Mock-up S4 | "HD calls on" is clipped by the ring | The mono headline at 24 sp is wider than the inner circle (144 dp) | Screenshot, 2026-12-11 | Medium (legibility) |
| C0-9 | Mock-up S4 | The violet inner ring means "5G seen in the last hour" | Colour and arc length carry meaning the user cannot learn; the 5G row already says it (Deletion Test) | `designer` §2, §13 | Low |
| C0-10 | Mock-up S5 | "Works in Kenya" on VoLTE and video | Nobody has tested a Pixel 9 Pro on Safaricom yet (only a Pixel 10 Pro report); "works" is a claim the evidence does not reach | Critic report §2 | Medium (honesty) |
| C0-11 | Mock-up S5 | "Review 0 changes" looks tappable | A tonal button with nothing to do; should be disabled at 38% | `designer` §9.2, §18.9 | Low |
| C0-12 | Sheet F10 | Brian's Android version and patch are assumed | The whole route depends on the build | Critic report §5 | Medium (T0 settles it) |

### Blue (fixes applied)

| ID | Fix | Where |
|---|---|---|
| C0-1 | Review row now reads the live value from the phone and shows "carrier default → 3G/2G only", with an amber note: "Pixel may still use IMS; the check after Apply decides" | Mock-up S3, sheet M5 presets note |
| C0-2 | Control rewritten: the broker accepts only a preset id from a compiled list and an active subId; anything else aborts with 0 writes. The false "Binder origin" claim is deleted | Sheet M7 |
| C0-3 | Safety net now watches **voice registration** (CS or IMS voice) and **IMS registration**, and treats a failed USSD check as a failure; plus an optional guided test call to Safaricom customer care (100, free) | Sheet M4, M6, M8 |
| C0-4 | `CALL_PHONE` added as an optional runtime permission, asked on the review sheet ("to test USSD after applying"); the USSD response text is never stored or logged, only pass or fail. Without it, the app asks Brian to dial `*144#` himself and tap "It worked" | Sheet M5, M6, M7, preflight |
| C0-5 | ICCID dropped. A SIM is matched by subId + carrierId + MCC/MNC | Sheet M5 |
| C0-6 | After Shizuku starts, myPixelIMS offers to turn wireless debugging off (Shizuku keeps running); Health warns while it is on; setup says to trust only the home Wi-Fi network | Sheet M6 I2, M7, T26; mock-up S6 |
| C0-7 | Test T24 added: open M-PESA app, Safaricom app and Brian's banking apps with developer options on and wireless debugging off. Result recorded before release | Sheet M11 |
| C0-8, C0-9 | Ring holds only the icon and a one-word state; the headline sits under the ring; the violet ring is deleted | Mock-up S2, S4 |
| C0-10 | Tags now say what is known: "Safaricom offers it", "Airtel: calls to Airtel only", "Untested on Pixel 9 Pro" until T7 passes | Mock-up S5 |
| C0-11 | Disabled state at 38% when there is nothing to review | Mock-up S5 |
| C0-12 | Stays as T0 (first step on the phone) | Sheet M11 |

### White (rulings)

All 12 in. C0-7 is **unproven** (no source for M-PESA or Kenyan banking apps detecting debugging) and is kept as a test, not a defect. Round ends: every finding has a fix or a test.

---

## Round 1 · Red team on the revised sheet

Method: open search first, then STRIDE across each trust boundary in M2 and M7, then past bug shapes in the two source apps.

### Red (findings)

| ID | STRIDE | Finding | Mechanism | Evidence | Severity (after the six questions) |
|---|---|---|---|---|---|
| R1-1 | Elevation | The broker adopts **all** shell permissions | `adoptShellPermissionIdentity()` with no arguments gives the broker thread every shell permission (install packages, read logs, change secure settings) for the run. Any code in the process during that window inherits them | AOSP `UiAutomation` docs: the method has a `String... permissions` form | **High** (reach: any bug or bad dependency during the window; impact: shell power) |
| R1-2 | Elevation | The Shizuku UserService stays bound as shell | Pixel IMS keeps its UserService alive as shell uid to start the broker. Our code then runs as shell for as long as it is bound, not for 10 s | Pixel IMS `PrivilegedService.kt` design | Medium |
| R1-3 | Tampering | Release key held in GitHub secrets | Anyone who gets the repo's secrets (a leaked token, a bad workflow) can sign an update that installed phones accept, because the key matches | GitHub Actions threat model; `developer` G3 | **High** (irreversible for installed users) |
| R1-4 | Tampering | Pull-request workflows could reach secrets | A workflow on `pull_request_target` or a shared runner could leak secrets to a fork's code | GitHub security guidance | Medium (no PR workflow is planned, but nothing forbade it) |
| R1-5 | Tampering | Gradle wrapper jar can be swapped in a commit | `gradle-wrapper.jar` is binary; a changed jar runs on the build machine | Gradle wrapper validation guidance | Medium |
| R1-6 | Spoofing | First install trusts the README fingerprint, which a repo attacker can also change | Android protects updates (same key) but not the first install | TOFU model | Medium |
| R1-7 | Elevation | `HiddenApiBypass.addHiddenApiExemptions("L")` turns off hidden-API checks for the whole process | Any code in our process can then call any hidden API, wider than the 4 classes we need | Both source apps do this | Medium |
| R1-8 | Spoofing | A look-alike app named Shizuku | A fake "Shizuku" from a third-party site could run our instrumentation with its own arguments | Shizuku is often sideloaded | Low (allowlist limits the harm; a fake Shizuku already has shell) |
| R1-9 | Denial of service | Re-apply could crash-loop `com.android.phone` | A key that crashes the phone process would be re-applied on each `CARRIER_CONFIG_CHANGED`, up to 3 times per boot, then again next boot | Pixel IMS #398 crashed `com.android.phone` | Medium |
| R1-10 | Tampering (UI) | Tapjacking on Apply | An overlay could hide the review sheet so Brian taps Apply on something else | Android tapjacking class | Low (Android 12+ blocks most untrusted overlays) |
| R1-11 | Information disclosure | Debug logs in release | `Log.d` lines with subIds and config values reach logcat | Both source apps log freely | Low |
| R1-12 | Elevation | Quick settings tile as an apply path | A tile that applies without the review sheet skips the safety review | Pixel IMS tiles toggle VoLTE directly | Low |

### Blue (patches)

| ID | Patch | Test | Re-attack |
|---|---|---|---|
| R1-1 | Broker adopts only `MODIFY_PHONE_STATE`, `READ_PRIVILEGED_PHONE_STATE` and, for the wireless-debugging switch only, `WRITE_SECURE_SETTINGS`; drop in `finally`. A unit test fails if the call has no argument list | T25 | Window now carries 3 permissions, none that installs or reads logs: holds |
| R1-2 | UserService starts the broker and is unbound and destroyed after each run (`unbindUserService(remove = true)`); nothing stays as shell | T25 | Shell code lives under 10 s a run: holds |
| R1-3 | **Release signing moves to the Lenovo.** CI builds an unsigned release APK and an attestation; Brian runs `scripts/sign-and-publish.sh` locally, which verifies the attestation, signs with the offline key, verifies the signature and uploads with `gh release upload`. No signing secret exists on GitHub | T6, T29 | A stolen GitHub token can publish an APK, but Android refuses it as an update (wrong key) and the fingerprint check fails on first install: holds |
| R1-4 | No `pull_request_target`; `permissions: read-all` by default; the release workflow runs only on tags, in a protected environment | T30 (workflow lint) | Holds |
| R1-5 | `gradle/actions/wrapper-validation` in CI; wrapper checksum pinned | T17 | Holds |
| R1-6 | Fingerprint published in three places: README, the release notes and the myPixelIMS page on gachichio.org (a different system, deployed from the Lenovo); `gh attestation verify` documented | T6 | An attacker must change GitHub and gachichio.org: holds |
| R1-7 | Exemptions narrowed to the 4 prefixes the app process uses: `Landroid/app/IInstrumentationWatcher`, `Landroid/os/ServiceManager`, `Landroid/telephony/`, `Lcom/android/internal/telephony/` (until 2026-12-24 the code still exempted all of `Landroid/app/`) | T31 | Holds |
| R1-8 | App checks the Shizuku package's signing certificate against RikkaApps' published SHA-256 and warns on mismatch | T32 | Holds |
| R1-9 | Crash-loop breaker: if the subscription drops and returns twice within 2 min of our apply, auto re-apply is turned off for that SIM and Brian is told | T27 | Holds |
| R1-10 | `filterTouchesWhenObscured` on Apply and Undo | T28 | Holds |
| R1-11 | R8 strips `Log.v`, `Log.d`, `Log.i` in release; a lint rule bans identifiers in log calls | T20 | Holds |
| R1-12 | Tile shows status and opens the app; its only action is Undo (the safe direction) | T15 | Holds |

### White (rulings)

12 in, 0 out. R1-8 is ruled Low: a fake Shizuku already has shell, so our app is not the escalation path; the check is cheap, so it stays. Round ends: every finding patched and re-attacked.

---

## Round 2 · Fresh red team

Run by an independent agent that saw only the revised build sheet, the critic report's frame and the mock-up v2, not rounds 0 and 1, and was told to disprove each candidate before reporting. 15 findings survived; 8 candidates rejected.

### Red (findings)

| ID | Class | Finding | Severity | Confidence |
|---|---|---|---|---|
| R2-1 | Safety | The 90 s safety net and USSD check had nothing keeping them alive: no foreground service, no wake lock, so a cached app is frozen and the rollback never runs | High | High |
| R2-2 | Safety | Calls were never verified; "IMS registered" was read as "calls work" (incoming calls could silently go to voicemail) | High | Medium |
| R2-3 | Safety, misleading | VoLTE can move SMS (and M-PESA STK prompts) onto IMS as a side effect, untested, while the screen said "Never: SMS" | High | Medium |
| R2-4 | Tampering | Offline signing signs anything CI attests; a stolen token can tag a malicious commit and the script would sign it | High | High |
| R2-5 | Safety, misleading | "Emergency calling untouched" cannot be proven by a key diff; VoLTE changes how 112 is routed | High | Medium |
| R2-6 | Safety | The USSD guard was optional (a switch), skipped on re-apply, and never repeated | High | High |
| R2-7 | Elevation | Upstream's `startDelegateShellPermissionIdentity(uid, null)` fallback (all shell permissions) was never removed; adoption is per uid, not per thread; `WRITE_SECURE_SETTINGS` not needed | High | High |
| R2-8 | Misleading, safety | "Undone within 90 s" did not add up (worst case 150 s or more), and rollback had no path if Shizuku died | Medium | High |
| R2-9 | Tampering | Allowlist checked only on the UI path; re-apply passed key sets to the broker | Medium | High |
| R2-10 | Safety | `resetIms` could fire during a live call or the 112 callback window | Medium | Medium |
| R2-11 | Spoofing | On first install, a trojan can show the genuine fingerprint in its own About | Medium | High |
| R2-12 | Availability | Crash-loop breaker missed slower loops; "3 tries" ambiguous | Medium | Medium |
| R2-13 | Info disclosure | Wireless debugging came back at every boot and needed a tap to turn off; "home Wi-Fi only" was not enforceable | Medium | Medium |
| R2-14 | Safety | The allowlist allowed harmful values: USSD 1 and 3 (IMS routes), hiding Android's own 4G switch, cross-SIM calling | Low | High |
| R2-15 | Contradiction | "Only 2 exported" ignored the Shizuku provider and boot receiver; ICCID hash still in M7; masker needed privileged reads; tile copy disagreed; Shizuku check only warned | Low | High |

Rejected by the agent itself (with reasons): another app starting our instrumentation (only shell, root or system can); forged protected broadcasts; a fake Shizuku as a normal app (cannot hand our provider a binder); overlay tapjacking (covered); network or USSD-reply injection (no INTERNET, reply discarded); backup exfiltration (covered); developer verification (distribution risk, not a defect); test and boundary counts (checked, correct).

### Blue (patches, build sheet v3 and mock-up v3)

| ID | Patch | Test |
|---|---|---|
| R2-1 | Apply, verify and rollback run in a `specialUse` foreground service with one partial wake lock (120 s max); no service, no write | T8, T34 |
| R2-2 | After Active, a guided check: one call out, one in, one SMS; Home says "Check now" until Brian answers; "Something failed" undoes it; Airtel off-net tagged untested | T7, mock-up S9 |
| R2-3 | Copy: "Never written: emergency, SMS or APN settings. With 4G calling on, calls, SMS and 112 may travel over 4G"; SMS both ways and an STK prompt added to T7 | T7 |
| R2-4 | `v*` tags protected by a ruleset; the sign script signs only when the attestation's source digest equals a signed tag Brian made and verified locally on `main`; pinned signer workflow and source ref | T29 |
| R2-5 | Health shows "0 emergency settings written. 112 may try 4G first, then 3G/2G"; live emergency values recorded before and after | T23 |
| R2-6 | `CALL_PHONE` required for a Kenya preset (no check, no VoLTE); USSD re-checked after every re-apply and daily; "Checked" only after a real answer | T7, T9, T35 |
| R2-7 | Fallback deleted; adopt only `MODIFY_PHONE_STATE` and `READ_PRIVILEGED_PHONE_STATE`; `WRITE_SECURE_SETTINGS` dropped; broker in its own `:broker` process, no UI, killed at 10 s | T25 |
| R2-8 | One deadline: rollback starts by 90 s after Apply whatever is pending; if Shizuku is gone, a full-screen alert says how to turn 4G calling off or restart | T8 |
| R2-9 | Allowlist, types and ranges enforced inside the broker on every path; re-apply passes a preset id only; stored sets re-checked on load | T16 |
| R2-10 | No write or `resetIms` during a call or for 30 min after a 112 call | T33 |
| R2-11 | First install from the Lenovo: `scripts/install-first.sh` runs `apksigner verify --print-certs`, then `adb install`; About fingerprint computed at runtime and labelled "for updates" | T6, T18 |
| R2-12 | Re-applies capped at 3 per boot, whatever the cause | T27 |
| R2-13 | A fixed-argument Shizuku action (outside the broker) turns wireless debugging off automatically once Shizuku is up; copy advises home Wi-Fi and no longer claims to enforce it | T26 |
| R2-14 | USSD values limited to 0 and 2; `hide_enhanced_4g_lte_bool` and `carrier_cross_sim_ims_available_bool` removed (16 keys) | T5 |
| R2-15 | M7 lists the exact 4 exported components; no ICCID anywhere; masking by pattern only; tile shows status, no action; Shizuku certificate mismatch blocks Apply | T15, T32 |

### White (rulings)

15 in, 0 out. R2-2 and R2-3 are rated Medium confidence (no Kenyan report of calls or SMS failing while registered), but the fix is cheap and the harm is silent, so both stay. R2-4 is the most important new finding: it showed that round 1's "key never on GitHub" protected nothing on its own. R2-13 needs one fact checked at build: that Shizuku keeps running after `adb_wifi_enabled` goes to 0 on Android 17 (T26); if it does not, the fallback is the current warning in Health.

**Residual risks** (no fix on the phone): Google can close the route in any monthly update (F9, 2 in 14 months); overrides still die at every reboot until E1 passes T21; off Wi-Fi after a reboot, calls stay on 3G/2G until Shizuku can start; developer verification in 2027 needs a registration (or `adb install`).

**The exercise ends** because a fresh attacker on v2 found no Critical and every High now has a patch and a device test. Three tests decide whether v1.0 ships: T7 (calls, SMS, USSD), T8 (rollback timing) and T34 (foreground service from boot).

---

## Round 3: UI and UX critique (2026-12-11, evening)

Run with `critic` image-and-design mode and `design:design-critique` on mock-up v3. Fourteen findings (U1 to U14) and a motion specification, in `myPixelIMS - UI Critique 2026-12-11.md`. All fixed in mock-up v4 (interactive prototype; v3 kept in `mockup/archive/v3.html`).

## Round 4: two fresh, independent teams in parallel (2026-12-11, evening)

Scope: build sheet v4 draft (with the new §6 feature parity), mock-up v4 and the upstream Pixel IMS code. Neither team saw this note, the critic report or the UI critique. **No app code exists yet: these are design-level attacks on the spec that binds the code.**

### Red: cleanliness team (C4, 15 findings)

| ID | Finding | Severity |
|---|---|---|
| C4-1 | The app cannot read IMS registration (`ImsMmTelManager` needs a privileged permission), yet Active, Health, the tile and "live status" depend on it | High |
| C4-2 | "No write for 30 min after 112" cannot be detected: no permission held can see the number | High |
| C4-3 | Late re-apply triggers (Shizuku late, phone restart) cannot start a foreground service | High |
| C4-4 | M4 and M8 disagree on daily USSD failure; Waiting has no exit; Checked missing from the diagram | Medium |
| C4-5 | USSD retry with method 0 is the default that failed in #517, and breaks the 90 s budget | Medium |
| C4-6 | Debug-off is an undrawn second shell path, and it ran before the re-apply | Medium |
| C4-7 | A separate `:broker` process conflicts with upstream NO_RESTART; without it AMS force-stops the package | Medium |
| C4-8 | 5G NSA and SA share one key; one key belongs to no switch; "off removes only its keys" is false (overrides merge) | Medium |
| C4-9 | Review sheet did not match the preset (7 vs 8, a key that is not written) | Medium |
| C4-10 | `resetIms` takes a slot index, not a subId | Medium |
| C4-11 | Health promised live emergency and SMS values the mock-up did not show | Low |
| C4-12 | Parity row for LTE+ misdescribed Pixel IMS | Low |
| C4-13 | Dependency count wrong; DataStore a second store with no job | Low |
| C4-14 | Dead controls in the prototype (Save report, GitHub, Paystack, no exit from Applying, dependent switches) | Low |
| C4-15 | Stale text ("16-key", "a restart clears them", F18 before F17) | Low |

All 23 allowlisted keys were checked against AOSP `CarrierConfigManager`: all exist with the stated types; none is deprecated on Android 14 to 17.

### Red: security team (S4, 15 findings)

| ID | Finding | Severity |
|---|---|---|
| S4-1 | The Shizuku grant gives the whole app uid full shell at any time: "2 permissions in a separate process" was false | High |
| S4-2 | UserService `daemon` defaults to true, so shell code outlives an app crash | High |
| S4-3 | Adopted permissions apply to the whole uid; the separate-process design force-stops the package | High |
| S4-4 | IMS registration read is not implementable from the app process (same as C4-1) | High |
| S4-5 | Experiment E1 is a persistent write that removes the "restart undoes it" escape hatch | High |
| S4-6 | The 112 rule names no usable API; emergency shown as "passed" though never checked | High |
| S4-7 | Rollback raises CARRIER_CONFIG_CHANGED, which can re-apply the preset that just failed | Medium |
| S4-8 | The automatic daily USSD probe can collide with Brian's live M-PESA session | Medium |
| S4-9 | Review sheet hides keys that are written (same as C4-9) | Medium |
| S4-10 | Screens claimed more than proven ("M-PESA codes still work"; countdown over the manual step) | Medium |
| S4-11 | Full-screen alert needs `USE_FULL_SCREEN_INTENT`, not declared | Medium |
| S4-12 | `resetIms` slot versus subId (same as C4-10) | Medium |
| S4-13 | Late re-apply has no foreground-service start exemption (same as C4-3) | Medium |
| S4-14 | A malicious commit on `main` could be signed, because signed commits were optional | Medium |
| S4-15 | Receiver could be driven by explicit intents and burn the re-apply cap; Shizuku certificate check proves the package, not the server | Low |

The Play and Android 17 table found three Play gaps (specialUse declaration and video, `USE_FULL_SCREEN_INTENT`, non-SDK use under Device and Network Abuse policy) and noted Play publication (P2) as unlikely to pass.

### Blue: what changed (build sheet v4, mock-up v4)

| Finding(s) | Fix |
|---|---|
| S4-1, C4-6 | M3 and M7 now say it plainly: the grant is full shell for the uid. Only a `:privileged` module (Shizuku-API only) touches the binder, fetched per run and dropped; UserService has exactly 3 fixed methods (`startBroker`, `readImsState` read-only, `debugOff`); Setup says "Allow all the time" gives shell; T25 extended |
| S4-2 | `daemon(false)`, self-exit at 120 s; T25: no uid-2000 process of ours 15 s after `am force-stop` |
| S4-3, C4-7 | Keep upstream `INSTR_FLAG_NO_RESTART`; `:broker` process dropped (M10 row); uid-wide reach stated; identifier APIs lint-banned (T38); spike T0b before build |
| C4-1, S4-4 | IMS state read through the UserService during checks only; tri-state, "unknown" rolls back with "could not verify"; parity row corrected |
| C4-2, S4-6 | 30-min rule withdrawn; broker refuses to write during a call or in emergency callback mode, read inside its window, failed read means 0 writes (T39); emergency and SMS routes shown under "Not tested"; residual 112-over-4G risk listed for Brian to accept; opt-in CS-first emergency is proposal P5 |
| C4-3, S4-13 | Only BOOT_COMPLETED starts the foreground service; late triggers run as an expedited JobScheduler job, else "Tap to turn HD calls back on" (T34 extended) |
| S4-5 | E1 removed from v1.0 and the mock-up; proposal P4; T40 greps for any persistent write |
| S4-7, C4-4 | Rollback and Undo delete the stored set first; 30 s ignore of our own CARRIER_CONFIG_CHANGED (T21 replaced); M4 redrawn with Checked, exits from Waiting, one rule for daily failure |
| S4-8 | Daily check idle-only, screen off, no call; one failure retries in 15 min, two roll back (T35) |
| C4-5 | Method 0 retry deleted; USSD value 2 only |
| C4-8 | 5G is one 3-state control; 11 controls write 22 keys plus the preset's IMS-status key; "off" means clear and re-apply the rest; dependent controls disabled (T36) |
| C4-9, S4-9 | Review sheet generated from the broker's table; mock-up shows 8 changes |
| S4-10 | Copy: "Balance code answered; the M-PESA menu is checked in step 4"; countdown covers steps 1 to 3 only; step 4 has no timer and a Later exit |
| S4-11 | `USE_FULL_SCREEN_INTENT` declared, checked with `canUseFullScreenIntent()`, ongoing notification fallback (T8) |
| C4-10, S4-12 | `resetIms(getSlotIndex(subId))`, refuse on invalid slot (T11) |
| S4-14 | Signed commits required; sign script runs `git verify-commit` on every commit since the last release against a Lenovo-only allowed-signers file (T29) |
| S4-15 | Receiver checks the action itself; forged sends do not count; T32 marked advisory |
| C4-11 to C4-15 | Health shows the live values; LTE+ row corrected; 6 artifacts listed, DataStore dropped; every prototype control has a destination; stale text fixed |
| Play | `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` in the manifest; device-transfer excluded (T19); edge-to-edge and predictive back in T37; P2 marked unlikely to pass |

### White: rulings

All 30 findings ruled **in** (after removing duplicates, 24 root causes). None rejected: each one was checked against the sheet and found to be either missing a control or contradicting another section. The biggest change is honesty, not mechanism: the earlier "shell power is 2 permissions in a separate process" was wrong, and the design now defends the grant by keeping the code that can reach it small, not by pretending the grant is small. Round 4 ends here because every root cause has a fix and a test in the sheet; a final independent assault (round 5) confirms.

## Round 5: final confirming assault (2026-12-11, night)

A third independent agent (white team) attacked build sheet v4 and mock-up v4 end to end, with no sight of rounds 0 to 4. It tried to break every round-4 fix. **Design level: no app code exists yet.**

### Red (12 findings: 2 High, 7 Medium, 3 Low)

| ID | Finding | Severity | Blue: fix |
|---|---|---|---|
| F5-1 | `readImsState(slot)`: the read API takes a subId, so SIM 1 always reads "unknown" and SIM 2 can pass on SIM 1's state | High | `readImsState(subId)`, active subIds only; slot only for `resetIms`, worked out in the broker; T11 extended |
| F5-2 | An expedited job is promised only about 1 minute; stopped after a write, it leaves VoLTE on and unverified with nothing shown | High | Job posts "Tap to turn HD calls back on" before writing and cancels it after a verdict; `onStopJob` starts the clear path; T34 extended |
| F5-3 | "Binder dropped after each run" is impossible: `ShizukuProvider` pushes it for the life of the process | Medium | Claim and the `pingBinder` test removed; the control is the lint rule that only `:privileged` references Shizuku |
| F5-4 | A rollback waiting for a call to end had no owner | Medium | Verify service stays up (no wake lock) and clears within 15 s of hang-up; T8 and the budget row updated |
| F5-5 | If Shizuku was gone at rollback, Home said "Stock" while overrides were live | Medium | New Owed state and clear-owed marker: "Not undone yet: restart the phone"; mock-up screen 13 |
| F5-6 | Broker contract (preset id only) could not carry the SIM screen's choices or "clear" | Medium | Broker takes a subId plus exactly one of `presetId`, an 11-control mask or `CLEAR`; T16 extended |
| F5-7 | Telkom and other SIMs had no USSD check code, so they always roll back or skip silently | Medium | Check code per preset in the compiled table; Telkom not offered until verified; other SIMs tagged "USSD not checked" |
| F5-8 | Setup omitted the runtime permissions; no screen for blocked states | Medium | Setup step 4 "Allow the checks and alerts"; Home "Blocked" card for each blocked state; T37 walks them |
| F5-9 | "Hung broker killed at 10 s" would kill the safety net (same process) | Medium | In-process watchdog drops the identity and calls `finish()`; never kills the process |
| F5-10 | "6 artifacts" was really 8 coordinates; HiddenApiBypass lives in `:privileged` | Low | 8 direct coordinates, CI gate on declared directs, module named |
| F5-11 | Prototype review sheet was static Safaricom content | Low | Built from a per-SIM preset table, counts keys (Safaricom 8, Airtel 7) |
| F5-12 | 5G "Off" cannot turn 5G off (only values 1 and 2 allowed) | Low | Renamed "Carrier default" (writes nothing) |

### White: rulings

12 in, 0 out. The agent confirmed clean, among others: the 23-key arithmetic (11 controls, 22 keys plus 1), the blocked-name list, USSD method 2, the 2-permission adoption with the fallback deleted, `daemon(false)` with 3 methods, NO_RESTART, the ECBM guard, the rollback loop closure, the receiver action check, the idle-only daily check, `specialUse` from boot, the signing chain, no persistent write, backup exclusion, the honest Play note and full feature parity. Its verdict: **safe and clean to build once F5-1 to F5-9 are fixed**. All 12 are now fixed in the sheet and the mock-up, and both checkers pass (build sheet 9/9, Mermaid 9/9).

**Residual risks Brian accepts by signing:** Google can close the route in any monthly update; overrides die at every reboot and come back on Wi-Fi only; with VoLTE on, 112 may try 4G first and v1.0 does not change emergency keys (proposal P5); the Shizuku grant is full shell for the app, defended by keeping the code that can reach it small; Play listing is unlikely; the Airtel check code is confirmed on the phone in T0.

**The exercise ends** because three independent rounds of attack (rounds 2, 4 and 5) have each found fewer and smaller faults (15, 30, 12), the last with no Critical and no fault in the foundations, and every finding has a fix and a test in the sheet. The rest can only be proven by code on the phone: T0 and T0b come first.
