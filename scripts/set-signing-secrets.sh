#!/usr/bin/env bash
# 把签名密钥写入 GitHub 仓库 Secrets，让 CI 出的包和本地包签名一致。
#
# 前置：
#   - 已安装 gh 并 `gh auth login`
#   - token 具备 **Secrets: Read and write** 权限
#     （Fine-grained token 在 https://github.com/settings/personal-access-tokens 里编辑，
#        Repository permissions → Secrets → Read and write）
#   - 根目录存在 formatunlock.jks 或 keys.properties 指向的 keystore
#
# 用法：
#   ./scripts/set-signing-secrets.sh                      # 交互式输入口令
#   STORE_PW=xxx KEY_PW=xxx ./scripts/set-signing-secrets.sh   # 非交互
#   REPO=owner/name ./scripts/set-signing-secrets.sh

set -euo pipefail

cd "$(dirname "$0")/.."
ROOT="$(pwd)"

info() { printf '\033[36m▸ %s\033[0m\n' "$*"; }
ok()   { printf '\033[32m✓ %s\033[0m\n' "$*"; }
die()  { printf '\033[31m✗ %s\033[0m\n' "$*" >&2; exit 1; }

command -v gh > /dev/null || die "未安装 gh"
gh auth status > /dev/null 2>&1 || die "gh 未登录，先执行 gh auth login"

REPO="${REPO:-$(gh repo view --json nameWithOwner --jq .nameWithOwner 2>/dev/null || true)}"
[ -n "$REPO" ] || die "无法确定仓库，请用 REPO=owner/name 指定"
info "目标仓库：$REPO"

# ---------------------------------------------------------------- 定位 keystore

if [ -f "$ROOT/keys.properties" ]; then
    STORE_FILE="$(grep -E '^storeFile=' "$ROOT/keys.properties" | cut -d= -f2- || true)"
    FILE_PW="$(grep -E '^storePassword=' "$ROOT/keys.properties" | cut -d= -f2- || true)"
    FILE_ALIAS="$(grep -E '^keyAlias=' "$ROOT/keys.properties" | cut -d= -f2- || true)"
    FILE_KEY_PW="$(grep -E '^keyPassword=' "$ROOT/keys.properties" | cut -d= -f2- || true)"
fi

KS="${KEYSTORE:-$ROOT/${STORE_FILE:-formatunlock.jks}}"
[ -f "$KS" ] || die "找不到 keystore：$KS"

STORE_PW="${STORE_PW:-${FILE_PW:-}}"
KEY_ALIAS="${KEY_ALIAS:-${FILE_ALIAS:-}}"
KEY_PW="${KEY_PW:-${FILE_KEY_PW:-}}"

if [ -z "$STORE_PW" ]; then
    read -rsp "keystore 口令: " STORE_PW; echo
fi
if [ -z "$KEY_ALIAS" ]; then
    KEY_ALIAS="$(keytool -list -keystore "$KS" -storepass "$STORE_PW" 2>/dev/null \
        | grep -oE '^[^,]+' | head -1 | tr -d ' ' || true)"
    [ -n "$KEY_ALIAS" ] || read -rp "密钥别名: " KEY_ALIAS
fi
if [ -z "$KEY_PW" ]; then
    read -rsp "密钥口令（回车表示与 keystore 口令相同）: " KEY_PW; echo
    KEY_PW="${KEY_PW:-$STORE_PW}"
fi

# ---------------------------------------------------------------- 先本地验证

info "校验口令"
keytool -list -keystore "$KS" -storepass "$STORE_PW" -alias "$KEY_ALIAS" > /dev/null \
    || die "口令或别名不正确"
ok "keystore 可用（alias=$KEY_ALIAS）"

# ---------------------------------------------------------------- 写入 secrets

info "写入 4 个 secret"
base64 -w0 "$KS" | gh secret set SIGNING_KEYSTORE_BASE64 --repo "$REPO"
printf '%s' "$STORE_PW" | gh secret set SIGNING_STORE_PASSWORD --repo "$REPO"
printf '%s' "$KEY_ALIAS" | gh secret set SIGNING_KEY_ALIAS      --repo "$REPO"
printf '%s' "$KEY_PW"    | gh secret set SIGNING_KEY_PASSWORD   --repo "$REPO"

echo
gh secret list --repo "$REPO"
echo
ok "完成。下次构建（push / 打 tag / 手动 dispatch）即使用正式签名"
echo "  验证方式：Actions 里看 build job 的 Job summary，签名一栏应显示「正式密钥」"
