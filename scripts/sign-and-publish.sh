#!/usr/bin/env bash
# Signs a release on the Lenovo with the offline key and publishes it (build sheet §7, T29).
# Usage: scripts/sign-and-publish.sh v1.0.0
# Refuses, and signs nothing, unless every check passes:
#   1. the tag is an SSH-signed tag by an allowed signer, on origin/main;
#   2. every commit since the previous v* tag is signed by an allowed signer;
#   3. Shizuku's certificate is pinned at that tag, and every gate check (build, osv, gitleaks, codeql, zizmor) passed on its commit;
#   4. the unsigned APK on the draft release carries a provenance attestation from release.yml
#      for exactly that tag and commit.
set -euo pipefail
REPO=bgachichio/myPixelIMS
KEYSTORE=${KEYSTORE:-$HOME/secrets/mypixelims/release.jks}
ALLOWED=${ALLOWED_SIGNERS:-$HOME/secrets/mypixelims/allowed_signers}
BT=${BUILD_TOOLS:-$(ls -d "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/*/ | sort -V | tail -1)}
tag=${1:?usage: $0 vX.Y.Z}
die() { echo "REFUSED: $*" >&2; exit 1; }

cd "$(dirname "$0")/.."
[[ "$tag" =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "tag must look like v1.2.3"
[ -f "$KEYSTORE" ] || die "no keystore at $KEYSTORE"
[ "$(stat -c %a "$KEYSTORE")" = 600 ] || die "keystore must be mode 600"
[ -f "$ALLOWED" ] || die "no allowed-signers file at $ALLOWED"
gh attestation --help > /dev/null 2>&1 || die "this gh has no 'gh attestation'; upgrade gh (DEPLOY.md)"

git fetch -q origin main --tags
commit=$(git rev-list -n1 "$tag")
git -c gpg.ssh.allowedSignersFile="$ALLOWED" verify-tag "$tag" 2> /dev/null || die "$tag is not signed by an allowed signer"
git merge-base --is-ancestor "$commit" origin/main || die "$tag is not on origin/main"

prev=$(git describe --tags --abbrev=0 --match 'v*' "$tag^" 2> /dev/null || true)
range=${prev:+$prev..}$tag
# A commit passes if it is signed by an allowed signer, or if it is a pull request merge that
# GitHub itself signed (main only accepts signed commits, and GitHub signs squash merges with
# its web-flow key, which is not in allowed_signers). docs/as-built.md D12.
commits=$(git rev-list "$range") # an assignment, so a failure stops the script (set -e)
for c in $commits; do
  git -c gpg.ssh.allowedSignersFile="$ALLOWED" verify-commit "$c" 2> /dev/null && continue
  # The committer email, not the name: anyone can name themselves "GitHub".
  v=$(gh api "repos/$REPO/commits/$c" -q '[.commit.verification.verified, .commit.verification.reason, .commit.committer.email] | @tsv' 2> /dev/null || true)
  [ "$v" = "$(printf 'true\tvalid\tnoreply@github.com')" ] || die "commit $c is neither signed by an allowed signer nor a GitHub-signed merge"
  [ -n "$(gh api "repos/$REPO/commits/$c/pulls" -q '.[] | select(.merged_at != null) | .number' 2> /dev/null)" ] || die "commit $c is GitHub-signed but not a merged pull request"
done
echo "ok   tag and $(git rev-list --count "$range") commits signed"

pin=$(git show "$tag:privileged/src/main/java/org/gachichio/pixelims/privileged/Privileged.kt" | grep -oE 'SHIZUKU_CERT_SHA256 = "[^"]*"')
[ "$pin" != 'SHIZUKU_CERT_SHA256 = ""' ] || die "Shizuku certificate is not pinned at $tag (docs/T0.md)"
[[ "$pin" =~ ^SHIZUKU_CERT_SHA256\ =\ \"([0-9A-Fa-f]{2}:?){31}[0-9A-Fa-f]{2}\"$ ]] || die "the Shizuku pin at $tag is not a SHA-256"

# The commit that is signed must be the one the gate passed (a merge can land untested code).
# Every gate check, not only the build: a flagged dependency or a leaked secret also stops signing.
for check in build osv gitleaks codeql zizmor; do
  # GitHub Actions' own check runs only: another app with checks:write could post one by the same name.
  passed=$(gh api "repos/$REPO/commits/$commit/check-runs?check_name=$check" -q '[.check_runs[] | select(.conclusion == "success" and .app.slug == "github-actions")] | length')
  [ "${passed:-0}" -ge 1 ] || die "the gate's $check check has not passed on ${commit:0:12}"
done

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
gh release download "$tag" -R "$REPO" -p "myPixelIMS-$tag-unsigned.apk" -D "$work"
unsigned="$work/myPixelIMS-$tag-unsigned.apk"
gh attestation verify "$unsigned" -R "$REPO" \
  --signer-workflow "$REPO/.github/workflows/release.yml" \
  --source-ref "refs/tags/$tag" --source-digest "$commit" > /dev/null || die "attestation does not match $tag at $commit"
echo "ok   provenance: release.yml built $tag at ${commit:0:12}"

aligned="$work/aligned.apk"
signed="myPixelIMS-$tag.apk"
"$BT/zipalign" -P 16 -f 4 "$unsigned" "$aligned"
echo "Signing with $KEYSTORE (apksigner asks for the password)"
"$BT/apksigner" sign --ks "$KEYSTORE" --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true \
  --out "$work/$signed" "$aligned"
"$BT/apksigner" verify --verbose --print-certs "$work/$signed" | grep -E "Verified using v[23]|SHA-256"
(cd "$work" && sha256sum "$signed" > "$signed.sha256")

gh release upload "$tag" -R "$REPO" "$work/$signed" "$work/$signed.sha256"
gh release edit "$tag" -R "$REPO" --draft=false
echo "Published $tag: https://github.com/$REPO/releases/tag/$tag"
