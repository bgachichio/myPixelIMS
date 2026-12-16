# As-built delta (build sheet v4 to first build, 2026-12-11)

Each line is where the build differs from the signed sheet, and why. Nothing here weakens a security rule; where a rule moved, it says where it went.

| # | Sheet said | Built | Why | Follow-up |
|---|---|---|---|---|
| D1 | T0 and T0b run on the phone before any code | Code built first; T0 and T0b now gate the first signed release | The phone was not on USB; Brian signed off "Yes, build it" | `docs/T0.md` |
| D2 | Upstream stores an OverrideSet key file per SIM | The stored record is the broker request (preset id or 11-control mask), re-parsed through the same contract on every read | A stored key list could be edited into a key the allowlist never sees; a request can only ever expand to allowlisted keys | none |
| D3 | Health reads go through the UserService | Health reads the live carrier config from the app with READ_PHONE_STATE; only IMS registration goes through the UserService | Fewer privileged calls; carrier config is readable without shell | none |
| D4 | Lint rules for T25 and T38 | A CI script, `scripts/checks.sh` (13 checks, including the 4 exported components and the APK permissions) | Custom Android lint rules need a lint-checks module and its dependencies; grep over the source and `aapt2` over the APK enforce the same thing | none |
| D5 | Shizuku's certificate pinned in the build | `SHIZUKU_CERT_SHA256` is empty; the app treats empty as "not pinned yet", and `scripts/sign-and-publish.sh` refuses to sign while it is empty | The value has to come from the Shizuku APK on Brian's phone | `docs/T0.md`, pin step |
| D6 | Video, backup calling and call forwarding listed as independent controls | All three depend on 4G calling (VoLTE) | Without VoLTE none of them works, and a switch that does nothing is a lie | none |
| D7 | CodeQL covers the Kotlin | CodeQL runs with `build-mode: none`, which covers the Java stubs only | CodeQL's Kotlin extractor does not support Kotlin 2.4 yet | switch to a manual build when it does |
| D8 | Compose added `ProfileInstallReceiver`, a fifth exported component | Removed in the manifest (`tools:node="remove"`) | Exactly 4 exported components (T15) | none |
| D9 | Kiswahili strings | Machine-drafted by the agent, then removed (D13) | No native speaker in the loop yet | none |
| D10 | Install screenshots in the README | Not yet: no screenshot exists until T0b runs on the phone | The UI has not been seen on a device | add after T0b |
| D11 | OSV-Scanner over the dependency checksums | OSV-Scanner over `app/gradle.lockfile`, the locked release runtime classpath | The checksum file also lists the Android Gradle Plugin's own build-time libraries (netty, bouncycastle, guava), which never ship and only run on the build machine; they move when AGP is bumped | review AGP's advisories on each Monday update |
| D12 | Every commit since the last tag signed by Brian's key | Brian's key, or a merged pull request that GitHub signed | `main` needs signed commits and checks, so changes land by squash merge, which GitHub signs with its own key | the script asks GitHub that the commit is verified, committed by GitHub and the merge of a pull request |
| D13 | English and Kiswahili | English only: `values-sw`, the locale config and the Language button in Settings removed; `localeFilters` is `en` | Brian decided on 2026-12-16 that Kiswahili is not needed | none |
