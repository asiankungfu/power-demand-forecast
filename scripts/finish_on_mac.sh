#!/usr/bin/env bash
# 実データで評価して README に結果を反映し、GitHub に公開するまでを1回で行う（Mac 用）。
#
#   使い方:  bash scripts/finish_on_mac.sh
#
# 途中で止まったら、表示されたメッセージをそのまま Claude に貼ってください。
# このスクリプトは東京電力・Open-Meteo・内閣府からデータを取得します（取得済みはスキップ、3秒間隔）。
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
REPO_NAME="power-demand-forecast"
LOG="$ROOT/finish.log"
exec > >(tee "$LOG") 2>&1

step() { printf '\n\033[1;34m== %s ==\033[0m\n' "$1"; }
fail() { printf '\n\033[1;31m[止まりました] %s\033[0m\n' "$1"; echo "ログ: $LOG"; exit 1; }

step "1/7 必要なツールの確認"
command -v git >/dev/null || fail "git がありません（xcode-select --install）"
PY=""
for c in python3.13 python3.12 python3.11 python3; do
  if command -v "$c" >/dev/null && "$c" -c 'import sys; sys.exit(0 if sys.version_info >= (3, 11) else 1)'; then PY="$c"; break; fi
done
[ -n "$PY" ] || fail "Python 3.11 以上が必要です（brew install python@3.12）"
echo "python: $($PY --version)"
command -v gh >/dev/null && echo "gh: $(gh --version | head -1)" || echo "gh: なし（最後に手動で公開する手順を表示します）"

step "2/7 Python の準備"
cd ml
[ -d .venv ] || "$PY" -m venv .venv
# shellcheck disable=SC1091
source .venv/bin/activate
pip install -q --upgrade pip
pip install -q -r requirements.txt || fail "ライブラリのインストールに失敗しました"
LGBM_FLAG=""
if ! python -c "import lightgbm" 2>/dev/null; then
  echo "LightGBM が読み込めません（Mac では brew install libomp が必要なことがあります）。比較なしで続けます。"
  LGBM_FLAG="--no-lightgbm"
fi
python -m pytest -q || fail "Python のテストが失敗しました"

step "3/7 データの取得（初回は数分かかります）"
python -m forecast_ml.cli fetch || fail "データの取得に失敗しました"
python -m forecast_ml.cli inspect

step "4/7 学習用の表づくりと評価"
python -m forecast_ml.cli build || fail "学習用の表を作れませんでした（上の inspect の結果を Claude に貼ってください）"
python -m forecast_ml.cli report $LGBM_FLAG || fail "評価に失敗しました"
python -m forecast_ml.cli export || fail "モデルの書き出しに失敗しました"
python -m forecast_ml.cli readme || fail "README の更新に失敗しました"
deactivate
cd "$ROOT"
echo
sed -n '/^## 結果/,/^## alpha/p' docs/evaluation/report.md

step "5/7 Java のテスト（Maven と Docker があれば手元でも確認）"
if command -v mvn >/dev/null && docker info >/dev/null 2>&1; then
  (cd app && mvn -B -q verify) || fail "Java のテストが失敗しました（ログを Claude に貼ってください）"
  echo "Java のテスト：成功"
else
  echo "Maven か Docker が無いので、手元の Java のテストは飛ばします。GitHub の CI が代わりに実行します。"
fi

step "6/7 コミット（元データが入っていないか確認してから）"
if git ls-files --others --cached --exclude-standard | grep -E '(^ml/data/|\.zip$|\.csv$)' ; then
  fail "取得した元データがコミット対象に入っています。公開を中止しました"
fi
git add -A
if git diff --cached --quiet; then
  echo "変更なし"
else
  git -c user.name="$(git config user.name || echo 'Yuba Kamo')" -c user.email="$(git config user.email || echo 'mowom0326@gmail.com')" \
    commit -q -m "実データで評価し、モデルと評価レポートを更新

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
Claude-Session: https://claude.ai/code/session_01GhyVCYJezscraejRLWx5fA"
  echo "コミットしました: $(git log -1 --oneline)"
fi

step "7/7 GitHub に公開"
if command -v gh >/dev/null && gh auth status >/dev/null 2>&1; then
  OWNER="$(gh api user -q .login)"
  if gh repo view "$OWNER/$REPO_NAME" >/dev/null 2>&1; then
    git remote get-url origin >/dev/null 2>&1 || git remote add origin "https://github.com/$OWNER/$REPO_NAME.git"
    git push -u origin main
  else
    gh repo create "$OWNER/$REPO_NAME" --public --source . --remote origin --push \
      --description "東京エリアの翌日の電力需要予測（Spring Boot・Python・GitHub Actionsで監視）"
  fi
  echo
  echo "公開しました: https://github.com/$OWNER/$REPO_NAME"
  echo "CI の結果:   https://github.com/$OWNER/$REPO_NAME/actions"
else
  cat <<'MSG'
gh（GitHub CLI）が無いか、ログインしていません。次のどちらかで公開してください。
  A) brew install gh && gh auth login のあと、もう一度このスクリプトを実行
  B) https://github.com/new で「power-demand-forecast」を Public・README なしで作り、次を実行
       git remote add origin https://github.com/<あなたのID>/power-demand-forecast.git
       git push -u origin main
MSG
fi
