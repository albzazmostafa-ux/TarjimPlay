#!/usr/bin/env bash
# TarjimPlay one-command updater for Termux.
# Usage: tp
# Takes the newest TarjimPlay*.zip from Downloads, replaces the project files,
# commits and pushes to GitHub. GitHub then builds the APK automatically.
set -e

GH_USER="albzazmostafa-ux"
GH_REPO="TarjimPlay"
REPO_DIR="${TP_REPO_DIR:-$HOME/TarjimPlay}"
DL="${TP_DL:-$HOME/storage/downloads}"
REMOTE_URL="${TP_REMOTE_URL:-https://$GH_USER@github.com/$GH_USER/$GH_REPO.git}"
TOKEN_FILE="$HOME/.tp_token"
ASKPASS_FILE="$HOME/.tp_askpass"

# 1) Find the newest zip
ZIP=$(ls -t "$DL"/TarjimPlay*.zip 2>/dev/null | head -n 1 || true)
if [ -z "$ZIP" ]; then
  echo "ERROR: no TarjimPlay*.zip found in $DL"
  echo "Download the new zip from the chat first."
  exit 1
fi
echo ">> Using: $ZIP"

# 2) Token: asked once, then remembered on this phone only
if [ ! -s "$TOKEN_FILE" ]; then
  printf "Paste your GitHub token (hidden), then press Enter: "
  read -r -s TOKEN
  echo
  [ -n "$TOKEN" ] || { echo "ERROR: empty token"; exit 1; }
  printf '%s' "$TOKEN" > "$TOKEN_FILE"
  chmod 600 "$TOKEN_FILE"
fi
cat > "$ASKPASS_FILE" << ASK
#!/usr/bin/env bash
case "\$1" in
  Username*) echo "$GH_USER" ;;
  *) cat "$TOKEN_FILE" ;;
esac
ASK
chmod 700 "$ASKPASS_FILE"
export GIT_ASKPASS="$ASKPASS_FILE"
export GIT_TERMINAL_PROMPT=0

# 3) Unpack to a temp folder
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
unzip -q -o "$ZIP" -d "$TMP"
SRC="$TMP/TarjimPlay"
if [ ! -d "$SRC" ]; then
  echo "ERROR: the zip has no TarjimPlay folder inside"
  exit 1
fi

# 4) Replace project files (keep .git), so deleted files are removed too
mkdir -p "$REPO_DIR"
cd "$REPO_DIR"
if [ ! -d .git ]; then
  git init -q -b main
fi
git remote remove origin 2>/dev/null || true
git remote add origin "$REMOTE_URL"
git config user.name "$GH_USER"
git config user.email "$GH_USER@users.noreply.github.com"
find "$REPO_DIR" -mindepth 1 -maxdepth 1 ! -name .git -exec rm -rf {} +
cp -a "$SRC"/. "$REPO_DIR"/

# 5) Commit and push
git add -A
if git diff --cached --quiet; then
  echo ">> No changes compared to the last upload."
else
  git commit -q -m "update $(date +%Y-%m-%d_%H:%M)"
  echo ">> Saved."
fi
git push -q -u -f origin main
echo ">> Uploaded to GitHub."

# 6) Refresh this script from the new version (safe: copy then rename)
if [ -f "$REPO_DIR/tools/update.sh" ]; then
  cp "$REPO_DIR/tools/update.sh" "$HOME/tp.sh.new" && mv "$HOME/tp.sh.new" "$HOME/tp.sh"
fi

echo
echo "DONE. The APK is being built (about 3-10 min)."
echo "Progress : https://github.com/$GH_USER/$GH_REPO/actions"
echo "APK link : https://github.com/$GH_USER/$GH_REPO/releases/latest/download/TarjimPlay-debug.apk"
