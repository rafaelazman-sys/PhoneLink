#!/usr/bin/env bash
# KlicLink - runs after every sync from Google AI Studio.
# AI Studio owns /app/. This script NEVER deletes anything in /app/.
# It only COPIES things from /app/ to their proper places, and repairs known leftovers.
# Idempotent: a second run changes nothing.
set -u

REPO_SLUG="rafaelazman-sys/PhoneLink"
PAGES_URL="https://rafaelazman-sys.github.io/PhoneLink/"
PAYPAL_USER="rafaelazman"
PRIVACY_URL="https://github.com/${REPO_SLUG}/blob/main/PRIVACY.md"

say() { echo "[postsync] $*"; }

# copy_if_changed SRC DST  (creates folders, touches DST only when content differs)
copy_if_changed() {
  [ -f "$1" ] || return 0
  mkdir -p "$(dirname "$2")"
  if ! cmp -s "$1" "$2"; then cp "$1" "$2"; say "$1 -> $2"; fi
}

# ---------------------------------------------------------------
# A) Repair leftovers INSIDE /app/ and docs/ (Studio will pull these fixes back)
# ---------------------------------------------------------------
for f in app/README.md app/PRIVACY.md app/docs/index.html docs/index.html; do
  [ -f "$f" ] || continue
  perl -pi -e "
    s{https://your-username\.github\.io/KlicLink/?}{${PAGES_URL}}g;
    s{https://github\.com/your-username/KlicLink}{https://github.com/${REPO_SLUG}}g;
    s{paypal\.me/TVOJ_PAYPAL_LINK}{paypal.me/${PAYPAL_USER}}g;
  " "$f"
done

M=app/src/main/AndroidManifest.xml
if [ -f "$M" ] && grep -q 'android:allowBackup="true"' "$M"; then
  perl -pi -e 's/android:allowBackup="true"/android:allowBackup="false"/' "$M"
  say "allowBackup set back to false"
fi

# ---------------------------------------------------------------
# B) Put things from /app/ on their proper places
# ---------------------------------------------------------------

# B1) README: GitHub front page = app/README.md
#     (a README you wrote yourself - first line without the AUTO-COPIED marker - is never overwritten)
MARK="<!-- AUTO-COPIED from app/README.md by scripts/postsync-fix.sh - delete this line to write your own README -->"
if [ -f app/README.md ] && { [ ! -f README.md ] || head -n1 README.md | grep -q "AUTO-COPIED"; }; then
  { echo "$MARK"; cat app/README.md; } > README.md.new
  if ! cmp -s README.md.new README.md; then mv README.md.new README.md; say "README.md refreshed"; else rm -f README.md.new; fi
fi

# B2) Privacy policy: root PRIVACY.md (the web page links to it)
copy_if_changed app/PRIVACY.md PRIVACY.md

# B3) Web flasher: docs/KlicLink_C3_Full.bin and docs/manifest.json are owned by the
#     "Build firmware" workflow (scripts/firmware-publish.sh) - NOT copied from app/docs/ any more.
#     docs/index.html is YOUR hand-made page and is NEVER overwritten from app/docs/
if [ ! -f docs/index.html ] && [ -f app/docs/index.html ]; then
  copy_if_changed app/docs/index.html docs/index.html
fi

# B4) Firmware sources in a normal place for Arduino IDE (folder name must equal sketch name)
copy_if_changed app/src/main/assets/esp32_c3_kliclink.ino      firmware/esp32_c3_kliclink/esp32_c3_kliclink.ino
copy_if_changed app/src/main/assets/esp32_c3_kliclink_idf4.c   firmware/esp32_c3_kliclink_idf4/esp32_c3_kliclink_idf4.c

# B5) Privacy link on the live page must point at the file from B2
if [ -f docs/index.html ]; then
  perl -pi -e "s{href=\"[^\"]*PRIVACY\.md\"}{href=\"${PRIVACY_URL}\"}g" docs/index.html
fi

# ---------------------------------------------------------------
# C) Sanity checks - the workflow turns RED (e-mail) if the live page broke
# ---------------------------------------------------------------
fail=0
check() { # file, pattern, message
  if ! grep -q -- "$2" "$1" 2>/dev/null; then echo "::error::$3"; fail=1; fi
}
check docs/index.html "paypal.me/${PAYPAL_USER}"              "docs/index.html lost the PayPal link - Studio probably overwrote it. Restore it from History on GitHub."
check docs/index.html "releases/latest/download/KlicLink.apk" "docs/index.html lost the APK download link."
check docs/index.html "${PRIVACY_URL}"                        "docs/index.html Privacy link is wrong."
check LICENSE "MIT License"                                   "LICENSE is missing."
if grep -rIn "your-username\|TVOJ_PAYPAL" . --exclude-dir=.git --exclude=postsync-fix.sh --exclude=postsync-fix.yml | grep -q .; then
  echo "::error::Placeholder links (your-username / TVOJ_PAYPAL) are still present."; fail=1
fi
exit $fail
