# Deploy (local only, on the Lenovo)

A "deploy" here is a signed GitHub release. Nothing runs on a server.

## One-time setup

1. **Release key** (Brian makes it; never in git, never on GitHub):

   ```bash
   mkdir -p ~/secrets/mypixelims && keytool -genkeypair -v -keystore ~/secrets/mypixelims/release.jks -alias mypixelims -keyalg EC -groupname secp256r1 -validity 10000 -dname "CN=Brian Gachichio, O=myPixelIMS, C=KE" && chmod 600 ~/secrets/mypixelims/release.jks
   ```

   Back it up offline. Losing it means users must uninstall to update.
2. **Allowed signers** for commit and tag checks:

   ```bash
   echo "bgachichio@users.noreply.github.com $(cat ~/.ssh/git_signing.pub)" > ~/secrets/mypixelims/allowed_signers
   ```

3. **gh with attestation support**, new enough that `gh attestation verify --help` lists `--source-digest` (Zorin's 2.45 has no `gh attestation` at all): install from GitHub's apt repository, https://github.com/cli/cli/blob/trunk/docs/install_linux.md. The sign script checks this first.

## Each release

1. Phone tests in `docs/T0.md` pass on the commit you will tag (with the Shizuku pin merged), and CI is green on `main`.
2. Version: v1.0.0 is already set (`versionCode 1`, `versionName "1.0.0"`), so skip this step for it. For later releases, bump both in `app/build.gradle.kts` on a branch, commit (signed), open a pull request and merge it once `gate` is green. `main` refuses direct pushes that have not passed the checks, force pushes and unsigned commits.
3. Update your checkout (`git switch main && git pull`), wait until `gate` has passed on that commit on GitHub, then make and push a signed tag:

   ```bash
   git tag -s v1.0.0 -m "myPixelIMS v1.0.0" && git push origin v1.0.0
   ```

4. Wait for the `release` workflow: it attaches `myPixelIMS-v1.0.0-unsigned.apk` to a draft release.
5. Sign and publish:

   ```bash
   scripts/sign-and-publish.sh v1.0.0
   ```

   Success: `Published v1.0.0` and a release with the signed APK and its `.sha256`. If it shows open code-scanning alerts, read them before you answer.

   **If signing refuses a tag**, fix the cause on `main` through a pull request, then remove the tag and its draft and tag again: `gh release delete v1.0.0 --yes; git push origin :refs/tags/v1.0.0; git tag -d v1.0.0`.
6. First release only: put the certificate SHA-256 it printed (the `certificate SHA-256` line, not the public key) into the README's install section through a pull request. From then on, the sign script refuses a key that does not match it.
7. Install on the phone. The T0 build is signed with the debug key, and Android will not update it with the release, so the switch goes in this order (a restart first would let the old app re-apply its set, and the new one would then show Stock while that set is live):
   1. In the T0 build: Undo on each SIM, and Settings > **Re-apply after restart** off.
   2. `adb uninstall org.gachichio.pixelims` (this clears the app's saved settings).
   3. Restart the phone, then check with `docs/T0.md` step 2's command that every value reads false.
   4. `scripts/install-first.sh v1.0.0`.
