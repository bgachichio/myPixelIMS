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

3. **gh with attestation support** (2.49 or later; Zorin's 2.45 has none): install from GitHub's apt repository, https://github.com/cli/cli/blob/trunk/docs/install_linux.md, then check `gh attestation --help`.

## Each release

1. Phone tests in `docs/T0.md` pass (first release), and CI is green on `main`.
2. Bump `versionCode` and `versionName` in `app/build.gradle.kts` on a branch, commit (signed), open a pull request and merge it once `gate` is green. `main` refuses direct pushes that have not passed the checks, force pushes and unsigned commits.
3. Update your checkout (`git switch main && git pull`), then make and push a signed tag:

   ```bash
   git tag -s v1.0.0 -m "myPixelIMS v1.0.0" && git push origin v1.0.0
   ```

4. Wait for the `release` workflow: it attaches `myPixelIMS-v1.0.0-unsigned.apk` to a draft release.
5. Sign and publish:

   ```bash
   scripts/sign-and-publish.sh v1.0.0
   ```

   Success: `Published v1.0.0` and a release with the signed APK and its `.sha256`.
6. First release only: put the certificate SHA-256 it printed into the README's install section, commit, push.
7. Install on the phone: `scripts/install-first.sh v1.0.0`. The T0 build is signed with the debug key, and Android will not update it with the release: restart the phone first (so no change is live), then `adb uninstall org.gachichio.pixelims` (this clears the app's saved settings), then install.
