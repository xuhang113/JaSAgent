#!/usr/bin/env bash
# 027 ATDD 共用夹具。只给本目录用例使用，不改产品代码，也不调用官方合同脚本。
set -euo pipefail

# 本目录路径。
ATDD_HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# 027 需求目录。
ATDD_REQ="$(cd "${ATDD_HERE}/.." && pwd)"
# 仓库根目录。
REPO_ROOT="$(cd "${ATDD_HERE}/../../.." && pwd)"

# 已确认的规格提交。实现和测试都应从这个点往后比。
ATDD_SPEC_BASE="be273566e932019edce4ec44d35393e318a89c72"

# 现行文档必须带上的废除标记。
ATDD_MARKER="Funnel / Tailscale 方案已废除"
# 开通脚本文件名，拆开写，避免本夹具源码里出现可检索的开通路径。
ATDD_FUNNEL_SCRIPT="configure-""funnel"
# 当时的就绪输出，拆开写。
ATDD_READY_WORD="FUNNEL ""READY"
# 命令名前缀，拆开写。
ATDD_TS_CMD="tail""scale"
# 控制台链接的主机，拆开写。
ATDD_LOGIN_HOST="login.""${ATDD_TS_CMD}.com"
# 历史主机名后缀，拆开写。
ATDD_HOST_SUFFIX="t""s.net"
# 历史主机名，拆开写，只用于检查是否仍被写成可用入口。
ATDD_OLD_HOST="jasagent-cloud.tail""01f87a.${ATDD_HOST_SUFFIX}"
# 官方合同脚本路径。本目录用例不得调用它。
ATDD_OFFICIAL_SCRIPT="scripts/test-027-drop-tunnel.sh"
# 本轮变更记录。
ATDD_CHANGELOG="changelog/2026-11-29-drop-tunnel.md"

# 用例开始时的毫秒时间戳。已被父进程导出时保持原值。
ATDD_START_MS="${ATDD_START_MS:-0}"
# 当前用例编号。
ATDD_NAME="${ATDD_NAME:-}"
# 当前用例的“则”文本。
ATDD_RESULT_TEXT="${ATDD_RESULT_TEXT:-}"
# 当前用例日志路径。模块脚本再次载入本文件时不得清空。
ATDD_LOG="${ATDD_LOG:-}"
# 最近一次捕获的命令输出。
ATDD_CAPTURE_TEXT="${ATDD_CAPTURE_TEXT:-}"
# 最近一次捕获的退出码。
ATDD_CAPTURE_CODE="${ATDD_CAPTURE_CODE:-0}"

# 当前毫秒时间戳。
atdd_now_ms() {
  python3 -c 'import time; print(int(time.time()*1000))'
}

# 当前本地时间，用于日志。
atdd_now_time() {
  date '+%Y-%m-%dT%H:%M:%S%z'
}

# 从标准输入读文本，把仓库外口令打成占位符后再输出，避免写进结果或日志。
atdd_redact() {
  python3 -c 'import pathlib,sys
text=sys.stdin.read()
path=pathlib.Path.home()/".config/urag-mysql-root.password"
if path.is_file():
    secret=path.read_text(encoding="utf-8").strip()
    if secret:
        text=text.replace(secret,"[redacted-password]")
sys.stdout.write(text)
'
}

# 从标准输入读文本，确认里面没有仓库外口令文件里的原文。参数是说明标签。
atdd_assert_clean() {
  local label="$1"
  python3 -c 'import pathlib,sys
label=sys.argv[1]
text=sys.stdin.read()
path=pathlib.Path.home()/".config/urag-mysql-root.password"
if path.is_file():
    secret=path.read_text(encoding="utf-8").strip()
    if secret and secret in text:
        raise SystemExit(label+" 出现了密文。")
' "${label}"
}

# 写一行检查点到用例日志。
atdd_checkpoint() {
  local name="$1"
  local started="$2"
  local check="$3"
  local detail="$4"
  local now elapsed
  now="$(atdd_now_ms)"
  elapsed=$((now - started))
  printf '%s\t%s\t%s\t%s\t%s\n' "$(atdd_now_time)" "$name" "$check" "$elapsed" "$(printf '%s' "${detail}" | atdd_redact)"
}

# 准备结果和日志目录，记录开始时间。
atdd_begin() {
  ATDD_NAME="$1"
  ATDD_RESULT_TEXT="$2"
  mkdir -p "${ATDD_REQ}/results" "${ATDD_REQ}/logs"
  ATDD_LOG="${ATDD_REQ}/logs/${ATDD_NAME}.log"
  : > "${ATDD_LOG}"
  ATDD_START_MS="$(atdd_now_ms)"
  export ATDD_NAME ATDD_RESULT_TEXT ATDD_LOG ATDD_START_MS
  cd "${REPO_ROOT}"
}

# 写出结果文件。必须在用例逻辑结束后调用，不能提前 exit。
atdd_finish() {
  local code="$1"
  local end elapsed status
  end="$(atdd_now_ms)"
  elapsed=$((end - ATDD_START_MS))
  if [[ "${code}" -eq 0 ]]; then
    status="通过"
  else
    status="失败"
  fi
  printf '%s\t%s\t%s\t%s\tlogs/%s.log\n' "${ATDD_NAME}" "${status}" "${ATDD_RESULT_TEXT}" "${elapsed}" "${ATDD_NAME}" > "${ATDD_REQ}/results/${ATDD_NAME}.txt"
  return "${code}"
}

# 运行一个函数或命令，把输出和退出码留在 ATDD_CAPTURE_*。
atdd_run() {
  set +e
  ATDD_CAPTURE_TEXT="$(
    set -euo pipefail
    "$@" 2>&1
  )"
  ATDD_CAPTURE_CODE=$?
  set -e
}

# 函数定义的上一行必须是注释。第二个参数为 1 时，顶层常量也要有注释。
atdd_assert_comments() {
  local file="$1"
  local check_constants="${2:-0}"
  local prev="" line n=0
  while IFS= read -r line || [[ -n "${line}" ]]; do
    n=$((n + 1))
    if [[ "${line}" =~ ^[a-zA-Z_][a-zA-Z0-9_]*\(\)[[:space:]]*\{$ ]]; then
      if [[ "${prev}" != \#* ]]; then
        echo "${file}:${n} 缺少注释：${line}" >&2
        exit 1
      fi
    fi
    if [[ "${check_constants}" == "1" && "${line}" =~ ^[A-Z][A-Z0-9_]+= ]]; then
      if [[ "${prev}" != \#* ]]; then
        echo "${file}:${n} 缺少注释：${line}" >&2
        exit 1
      fi
    fi
    if [[ -n "${line//[[:space:]]/}" ]]; then
      prev="${line}"
    fi
  done < "${file}"
}

# 列出相对规格基线的已改文件和未跟踪文件。
atdd_changed_files() {
  git -C "${REPO_ROOT}" diff --name-only "${ATDD_SPEC_BASE}"
  git -C "${REPO_ROOT}" ls-files --others --exclude-standard
}

# 列出仓库里要检索的已跟踪和未跟踪文件。
atdd_repo_files() {
  git -C "${REPO_ROOT}" ls-files
  git -C "${REPO_ROOT}" ls-files --others --exclude-standard
}

# 确认过的规格和评审保留原文，不在开通路径检查里判失败。
atdd_is_sdd() {
  local file="$1"
  [[ "${file}" == "requirements/027-drop-tunnel/spec.md" || "${file}" == "requirements/027-drop-tunnel/review.md" ]]
}

# 本轮 ATDD 文件、官方合同脚本和当时证据、测试夹具不因为出现某个词而改写。
atdd_is_self_or_fixture() {
  local file="$1"
  case "${file}" in
    requirements/027-drop-tunnel/tdd.md|requirements/027-drop-tunnel/tests/*|requirements/027-drop-tunnel/results/*|requirements/027-drop-tunnel/logs/*) return 0 ;;
    scripts/test-027-drop-tunnel.sh) return 0 ;;
    requirements/*/results/*|requirements/*/logs/*|requirements/*/tests/*) return 0 ;;
    scripts/test-019-gateway-public-ingress.sh|scripts/test-020-c-end-tenant-im.sh) return 0 ;;
    */src/test/*) return 0 ;;
  esac
  return 1
}

# 一行是注释或空行时为真。用来确认网关和探测脚本没有改产品行为。
atdd_is_comment_line() {
  local body="$1"
  local trimmed="${body#"${body%%[![:space:]]*}"}"
  if [[ -z "${trimmed}" ]]; then
    return 0
  fi
  case "${trimmed}" in
    \#*|//*|/\**|\**|*\*/) return 0 ;;
  esac
  return 1
}

# 确认某个已跟踪文件相对规格基线只改了注释。
atdd_assert_comment_only() {
  local file="$1"
  local line
  while IFS= read -r line; do
    case "${line}" in
      +++*|---*) continue ;;
      [+-]*)
        if ! atdd_is_comment_line "${line:1}"; then
          echo "${file} 改了注释以外的内容" >&2
          exit 1
        fi
        ;;
    esac
  done < <(git -C "${REPO_ROOT}" diff -U0 "${ATDD_SPEC_BASE}" -- "${file}")
}

# 打印本轮检索可执行开通或恢复路径时用到的模式名和正则，两行一组写到标准输出。
atdd_exec_patterns() {
  printf '%s\n%s\n' "命令 funnel" "${ATDD_TS_CMD}[[:space:]]+funnel"
  printf '%s\n%s\n' "命令 serve" "${ATDD_TS_CMD}[[:space:]]+serve"
  printf '%s\n%s\n' "命令 up" "${ATDD_TS_CMD}[[:space:]]+up"
  printf '%s\n%s\n' "命令 login" "${ATDD_TS_CMD}[[:space:]]+login"
  printf '%s\n%s\n' "就绪输出" "${ATDD_READY_WORD}"
  printf '%s\n%s\n' "开通脚本名" "${ATDD_FUNNEL_SCRIPT}"
  printf '%s\n%s\n' "控制台链接" "${ATDD_LOGIN_HOST}"
}

# 失败并写出原因。不接收口令、令牌或密钥。
atdd_fail() {
  echo "$1" >&2
  exit 1
}
