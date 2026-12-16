#!/usr/bin/env bash
# 在 1 号机（instabox-1，模板 android）上做 Android 发布构建，并把签字后的 APK 拉回本地。
# 本机只负责写代码，不跑 Gradle —— 构建占内存，一律上云。
#
# 用法：./tools/release-box1.sh [--clean]
#   --clean  构建前先 ./gradlew clean（改了 resource/依赖解析缓存时用）
#
# 前置：~/.config/instabox/accounts.json（accounts[0] = 1 号机）、
#       本机 ~/.gradle/gradle.properties 里有 RELEASE_* 四行、~/android-sdk/release.jks 存在。
# 首次运行会把密钥和 RELEASE_* 配置同步到 box（之后重跑不再需要）；
# box 重建后重跑本脚本会自动补齐。
set -euo pipefail

BOX=instabox-1
REMOTE_DIR=/data/home/XFlow
BOX_KEYSTORE=/data/home/keys/release.jks
SDK=/opt/android-sdk
BUILD_TOOLS=$SDK/build-tools/37.0.0
LOCAL_PROPS=$HOME/.gradle/gradle.properties
LOCAL_KEYSTORE=$HOME/android-sdk/release.jks
OUT_DIR=$(cd "$(dirname "$0")/.." && pwd)/dist/apk   # dist/ 已在 .gitignore
CLEAN=0

[[ ${1:-} == --clean ]] && CLEAN=1

die() { echo "✗ $*" >&2; exit 1; }

# API Key 必须显式注入，否则会静默回落到本地单账号登录态（见 ~/.pi/agent/AGENTS.md 第 2 条）
export INSTABOX_API_KEY="$(jq -r '.accounts[0].api_key' ~/.config/instabox/accounts.json)"
[[ $INSTABOX_API_KEY == ibk_* ]] || die "读不到 1 号机的 api_key"

# --- 1. 签名材料：box 上缺什么补什么 -------------------------------------------
if ! instabox exec "$BOX" -- "test -f $BOX_KEYSTORE" >/dev/null 2>&1; then
  [[ -f $LOCAL_KEYSTORE ]] || die "本机没有 $LOCAL_KEYSTORE"
  echo "→ 上传 keystore"
  instabox cp "$LOCAL_KEYSTORE" "$BOX:$BOX_KEYSTORE" -p
fi

if ! instabox exec "$BOX" -- 'test -f ~/.gradle/gradle.properties' >/dev/null 2>&1; then
  tmp=$(mktemp) && trap 'rm -f "$tmp"' EXIT
  sed -n '/^RELEASE_/p' "$LOCAL_PROPS" | sed "s#^RELEASE_STORE_FILE=.*#RELEASE_STORE_FILE=$BOX_KEYSTORE#" >"$tmp"
  grep -q '^RELEASE_STORE_PASSWORD=' "$tmp" || die "$LOCAL_PROPS 里缺 RELEASE_* 配置"
  echo "→ 写入 box 的 ~/.gradle/gradle.properties"
  instabox cp "$tmp" "$BOX:.gradle/gradle.properties" -p
fi

# --- 2. 同步工作树 ------------------------------------------------------------
# push 发的是 git ls-files 的当前内容（未提交改动也带得过去），但 box 里没有 .git
echo "→ 同步代码"
instabox push "$BOX" ./ "$REMOTE_DIR"

# --- 3. 构建（长任务用 ssh，exec 有 600s 上限）----------------------------------
TASKS=":app:assembleRelease"
[[ $CLEAN == 1 ]] && TASKS="clean $TASKS"
echo "→ 在 $BOX 上构建：$TASKS"
instabox ssh "$BOX" -- "cd $REMOTE_DIR && ANDROID_HOME=$SDK ./gradlew --no-daemon $TASKS"

# --- 4. 校验签名：signingConfig 为 null 时构建会"成功"但产出 unsigned.apk ------
APK_PATH=$REMOTE_DIR/app/build/outputs/apk/release/app-release.apk
if ! instabox ssh "$BOX" -- "test -f $APK_PATH" >/dev/null 2>&1; then
  die "没有 app-release.apk —— 多半是 signingConfig 没生效，只产出了 app-release-unsigned.apk"
fi
echo "→ 校验签名"
instabox ssh "$BOX" -- "$BUILD_TOOLS/apksigner verify --print-certs $APK_PATH" \
  | sed -n 's/^V2 Signer: certificate SHA-256 digest: /  cert sha256: /p'

# --- 5. 拉回本地 --------------------------------------------------------------
mkdir -p "$OUT_DIR"
instabox cp "$BOX:$APK_PATH" "$OUT_DIR/"
echo "✓ $(ls -lh "$OUT_DIR/app-release.apk" | awk '{print $5, $9}')  sha256=$(sha256sum "$OUT_DIR/app-release.apk" | cut -d' ' -f1)"
