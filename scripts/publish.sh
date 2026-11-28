#!/usr/bin/env bash
# 一键把本项目发布到 GitHub 的准备脚本。
#
# 做的事：
#   1. 检查 gh / git 是否就绪，未登录则引导登录
#   2. 写入 git 身份（若未配置）
#   3. 提交工作区改动
#   4. 创建远端仓库（默认私有，可改 PUBLIC=1）
#   5. 推送 main 与 tag
#
# 用法：
#   ./scripts/publish.sh                 # 交互式，会提示输入
#   GITHUB_USER=me ./scripts/publish.sh  # 预设用户名
#   PUBLIC=1 ./scripts/publish.sh        # 建公开仓库
#   REPO=format-unlock ./scripts/publish.sh
#
# 前置：安装 gh 并 `gh auth login`（或导出 GH_TOKEN）

set -euo pipefail

REPO="${REPO:-format-unlock}"
PUBLIC="${PUBLIC:-0}"
TAG="${TAG:-v5.2.0}"
BRANCH="${BRANCH:-main}"

cd "$(dirname "$0")/.."
ROOT="$(pwd)"

info()  { printf '\033[36m▸ %s\033[0m\n' "$*"; }
ok()    { printf '\033[32m✓ %s\033[0m\n' "$*"; }
warn()  { printf '\033[33m! %s\033[0m\n' "$*"; }
die()   { printf '\033[31m✗ %s\033[0m\n' "$*" >&2; exit 1; }

# ---------------------------------------------------------------- 环境检查

info "检查工具链"
command -v git > /dev/null || die "未安装 git"
command -v gh  > /dev/null || die "未安装 gh（GitHub CLI）：https://cli.github.com/"

if ! gh auth status > /dev/null 2>&1; then
    warn "gh 尚未登录"
    if [ -n "${GH_TOKEN:-}" ]; then
        info "检测到 GH_TOKEN，用它登录"
        echo "$GH_TOKEN" | gh auth login --with-token
    else
        die "请先执行：gh auth login    （或 export GH_TOKEN=ghp_xxx 后重跑）"
    fi
fi
ok "gh 已登录：$(gh api user --jq .login 2>/dev/null || echo unknown)"

# ---------------------------------------------------------------- git 身份

if [ -z "$(git config user.name || true)" ]; then
    NAME="${GIT_NAME:-$(gh api user --jq .login)}"
    EMAIL="${GIT_EMAIL:-$(gh api user --jq '.id|tostring')+$(gh api user --jq .login)@users.noreply.github.com}"
    git config user.name  "$NAME"
    git config user.email "$EMAIL"
    ok "写入 git 身份：$NAME <$EMAIL>"
else
    ok "git 身份已存在：$(git config user.name) <$(git config user.email)>"
fi

# ---------------------------------------------------------------- 检查忽略

info "检查敏感文件是否被忽略"
LEAK=0
for pattern in '*.jks' '*.keystore' 'keys.properties' 'local.properties' 'app/libs/*.aar' 'build/' '.gradle/'; do
    if git check-ignore -q "$pattern" 2>/dev/null; then
        ok "已忽略 $pattern"
    else
        warn "未忽略 $pattern（请检查 .gitignore）"
        LEAK=1
    fi
done
if git ls-files | grep -Eqi '\.(jks|keystore)$|^keys\.properties$|^local\.properties$|^app/libs/.*\.(aar|jar)$'; then
    die "仓库里已有敏感/大文件被追踪，先执行：git rm --cached <文件>"
fi
[ "$LEAK" -eq 0 ] || die ".gitignore 不完整，已中止"

# ---------------------------------------------------------------- 占位符替换

OWNER="$(gh api user --jq .login 2>/dev/null || true)"
if [ -n "$OWNER" ]; then
    if grep -rlq 'OWNER/format-unlock' README.md CHANGELOG.md .github 2>/dev/null; then
        info "把文档里的 OWNER 占位符替换为 $OWNER"
        sed -i "s|OWNER/format-unlock|$OWNER/format-unlock|g" README.md CHANGELOG.md 2>/dev/null || true
        sed -i "s|OWNER/format-unlock|$OWNER/format-unlock|g" .github/ISSUE_TEMPLATE/*.yml 2>/dev/null || true
        ok "占位符已替换"
    else
        ok "文档中无 OWNER 占位符"
    fi
fi

# ---------------------------------------------------------------- 提交

if [ -n "$(git status --porcelain)" ]; then
    info "提交工作区改动"
    git add -A
    git commit -m "chore: 开源工程化配置（CI / 模板 / 文档）"
    ok "已提交"
else
    ok "工作区干净，无需提交"
fi

# ---------------------------------------------------------------- 远端

if git remote get-url origin > /dev/null 2>&1; then
    ok "远端已存在：$(git remote get-url origin)"
else
    VIS="--private"
    [ "$PUBLIC" = "1" ] && VIS="--public"
    info "创建 GitHub 仓库（$REPO，$([ "$PUBLIC" = 1 ] && echo 公开 || echo 私有)）"
    gh repo create "$REPO" $VIS --source=. --remote=origin --description "离线安卓工具：加密音乐解锁 + 图片/音频/视频格式互转" --push || {
        die "创建仓库失败。可能已存在，试试：git remote add origin git@github.com:<你>/$REPO.git"
    }
    ok "仓库已创建并推送"
fi

# ---------------------------------------------------------------- 推送

info "推送 $BRANCH"
git push -u origin "$BRANCH"

if git rev-parse "$TAG" > /dev/null 2>&1; then
    info "推送 tag $TAG"
    git push origin "$TAG" || warn "tag 推送失败（可能已存在）"
else
    warn "本地没有 tag $TAG，跳过（可执行 git tag -a $TAG -m 'release' 后再推）"
fi

# ---------------------------------------------------------------- 收尾

URL="$(gh repo view --json url --jq .url 2>/dev/null || echo '')"
echo
ok "完成"
[ -n "$URL" ] && echo "  仓库：$URL"
echo "  Actions：$URL/actions"
echo
echo "下一步建议："
echo "  1. 打一个版本 tag 触发 release 构建：git tag -a $TAG -m 'v5.2.0' && git push origin $TAG"
echo "  2. 在 Settings → Actions → General 里确认 Workflow permissions 是 Read and write"
echo "  3. 在仓库 About 里补一句简介与 topics：android offline ffmpeg music-unlock"
