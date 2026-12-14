#!/usr/bin/env bash
# Run this ONCE on your own computer (macOS/Linux, needs Java's keytool).
# Creates the Play upload key in ~/sleep-noise-signing and stores it as GitHub Actions secrets
# (with the GitHub CLI `gh` if installed; otherwise prints what to paste into the GitHub UI).
set -euo pipefail
REPO=melon-claw/sleep-noise
DIR="$HOME/sleep-noise-signing"
mkdir -p "$DIR"; cd "$DIR"
if [ -f upload.jks ]; then echo "已存在 $DIR/upload.jks，不重复生成 / already exists"; exit 1; fi
command -v keytool >/dev/null || { echo "需要先安装 Java（keytool）：brew install openjdk  / install Java first"; exit 1; }
PW=$(openssl rand -hex 16)
keytool -genkeypair -keystore upload.jks -storetype PKCS12 -alias upload -keyalg RSA -keysize 4096 \
  -validity 10000 -storepass "$PW" -keypass "$PW" -dname "CN=Sleep Noise Upload" >/dev/null 2>&1
printf '%s\n' "$PW" > password.txt
chmod 600 upload.jks password.txt
openssl base64 -A -in upload.jks > upload.jks.b64
echo "✓ 生成完成 / created: $DIR/upload.jks  (密码 password: $DIR/password.txt)"
echo "  请把这个文件夹备份到密码管理器或网盘 / back this folder up."
if command -v gh >/dev/null && gh auth status >/dev/null 2>&1; then
  gh secret set UPLOAD_KEYSTORE_BASE64 -R "$REPO" < upload.jks.b64
  printf '%s' "$PW" | gh secret set UPLOAD_STORE_PASSWORD -R "$REPO"
  printf '%s' "$PW" | gh secret set UPLOAD_KEY_PASSWORD -R "$REPO"
  printf 'upload' | gh secret set UPLOAD_KEY_ALIAS -R "$REPO"
  echo "✓ 已写入 GitHub Secrets / secrets set on $REPO"
else
  echo
  echo "没有找到已登录的 gh，请手动添加 4 个 secret / add these 4 secrets by hand:"
  echo "  https://github.com/$REPO/settings/secrets/actions/new"
  echo "  UPLOAD_KEYSTORE_BASE64 = 文件 $DIR/upload.jks.b64 的内容（已复制到剪贴板 / copied to clipboard）"
  echo "  UPLOAD_STORE_PASSWORD  = password.txt 里的密码"
  echo "  UPLOAD_KEY_PASSWORD    = 同上 / same"
  echo "  UPLOAD_KEY_ALIAS       = upload"
  command -v pbcopy >/dev/null && pbcopy < upload.jks.b64 || true
fi
