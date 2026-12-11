# myPixelIMS - notes for agents

Fork of Pixel IMS (GPL-3.0). Design of record: `docs/build-sheet.md` (signed v4); differences: `docs/as-built.md`.

Commands: `./gradlew :core:test` (tests), `./gradlew :app:lintRelease` (lint), `./gradlew :app:assembleRelease` (build), `scripts/checks.sh <apk>` (static gate), ktlint 2.0.0 with `.editorconfig` (format). Deploy: `DEPLOY.md`, local only.

Hard rules: only `:privileged` references `rikka.shizuku` or HiddenApiBypass; no INTERNET permission; exactly 4 exported components; the broker takes a request, never a key list; never `persistent = true`; no identifier APIs; no signing secret in the repo or on GitHub. `scripts/checks.sh` enforces most of these.

Copy: Cut taglines, helper text and secondary labels that restate a visible label or a control's name. Keep labels, format hints, errors, units, status and honesty tags, and every accessible name. If a screen needs copy to make sense, fix the layout first.
Decide: When UX, DX and AX pull apart, decide in this order: nothing existing breaks (build, tests, the WCAG floor, the §12 defaults), then the user, then the agent, then the developer. Say which one lost, and why.
