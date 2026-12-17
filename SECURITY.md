# Security

## Reporting

Please report a vulnerability privately through **GitHub > Security > Report a vulnerability** on this repository. Do not open a public issue. You will get a reply within 7 days.

## What counts

- Any way for another app, a file or a network message to make myPixelIMS write a carrier setting.
- Any key written outside the 13-key allowlist, or any emergency, SMS, APN or carrier-privilege setting written at all.
- A change that survives its failed checks (the rollback did not run).
- Any code outside the `:privileged` module that reaches Shizuku.
- Anything that sends data off the phone.
- A way to get a modified APK signed by the release key.

## Design

- No INTERNET permission; exactly 4 exported components; backups off.
- The broker accepts a subscription id plus one of: a preset id, a control mask (5 controls), or clear. It never accepts a key list.
- Writes are in memory only (`overrideConfig(..., persistent = false)`); a restart clears them.
- No write while a call is active or in emergency callback mode; a failed read of either means no write.
- Releases are built unsigned in CI with a provenance attestation, then signed offline from an SSH-signed tag over signed commits (`scripts/sign-and-publish.sh`). No signing secret exists on GitHub.

Threat model: `docs/build-sheet.md`, the threat table. Red-team history: `docs/red-team.md`.
