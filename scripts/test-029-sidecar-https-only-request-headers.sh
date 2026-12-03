#!/usr/bin/env bash
# 029 的合同测试，覆盖仓库里能核对的验收第 1 到第 10 条。
# 不修改 deploy/k8s，不修改官方探测脚本，也不改其它产品模块。
# 第 11 到第 14 条是部署阶段，本脚本不覆盖。
set -euo pipefail

# 仓库根目录。
repo="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "${repo}"

# 允许的改动路径。其余路径出现即失败。
allowed_re='^(jasagent-sidecar/|scripts/test-021-sidecar-egress-threads\.sh$|scripts/test-028-sidecar-untrusted-dest-response-headers\.sh$|scripts/test-029-sidecar-https-only-request-headers\.sh$|changelog/2026-12-02-sidecar-https-only-request-headers\.md$)'

# 打印一条验收项。
section() {
  printf 'TEST %s\n' "$1"
}

# 打印一条通过。
pass() {
  printf 'PASS %s\n' "$1"
}

# 函数或常量的上一行必须是注释。
assert_comments() {
  local file="$1"
  local prev="" line n=0
  while IFS= read -r line || [[ -n "${line}" ]]; do
    n=$((n + 1))
    if [[ "${line}" =~ ^[a-zA-Z_][a-zA-Z0-9_]*\(\)[[:space:]]*\{$ || "${line}" =~ ^[A-Z][A-Z0-9_]+= ]]; then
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

section "1-10 范围、注释和变更记录"

assert_comments "${repo}/scripts/test-029-sidecar-https-only-request-headers.sh"
python3 - << 'PY'
import re
import pathlib
import sys
root = pathlib.Path("jasagent-sidecar/src/main/java")
stop = re.compile(r"^(public|protected|private|class|interface|enum|record|static final)\b")
problems = []
for path in root.rglob("*.java"):
    lines = path.read_text(encoding="utf-8").splitlines()
    for index, line in enumerate(lines):
        stripped = line.strip()
        if "Logger " in stripped:
            continue
        is_type = bool(re.match(r"^(public |final |abstract |private |protected )?(final )?(class|interface|enum|record) ", stripped))
        is_const = "static final" in stripped and stripped.endswith(";")
        is_method = bool(re.match(r"^(public|protected|private)(\s+static)?\s+[\w<>,\[\]\s]+\s+\w+\s*\(", stripped)) and not stripped.endswith(";")
        if not (is_type or is_const or is_method):
            continue
        cursor = index - 1
        ok = False
        while cursor >= 0:
            prev = lines[cursor].strip()
            if not prev:
                cursor -= 1
                continue
            if prev.endswith("*/") or prev.startswith("//"):
                ok = True
                break
            if stop.match(prev):
                break
            cursor -= 1
        if not ok:
            problems.append(f"{path}:{index + 1}: {stripped[:160]}")
if problems:
    print("sidecar 的类、常量或方法缺少注释：", file=sys.stderr)
    print("\n".join(problems), file=sys.stderr)
    sys.exit(1)
PY

if grep -R -n -E 'readAllBytes|ofByteArray' jasagent-sidecar/src/main >/dev/null; then
  echo "sidecar 仍在整包读取正文。" >&2
  exit 1
fi
if grep -R -n -E 'JASAGENT_JDBC_URL|JASAGENT_REDIS_HOST|JASAGENT_NACOS_SERVER_ADDR|dev\.jasagent\.llm|jasagent-llm' \
  jasagent-sidecar/src/main >/dev/null; then
  echo "sidecar 读了 agent 进程配置或大模型模块。" >&2
  exit 1
fi
for prior in scripts/test-028-sidecar-untrusted-dest-response-headers.sh scripts/test-021-sidecar-egress-threads.sh; do
  if ! grep -q 'SidecarEgressTest,SidecarHealthTest,SidecarContractTest,SidecarStreamTest,SidecarDestinationTest,TicketWireTest,LlmAllowlistTest,SidecarPlatformThreadTest' \
    "${prior}"; then
    echo "既有验收脚本的模块测试被缩小了：${prior}" >&2
    exit 1
  fi
done

names="$(
  {
    git diff --name-only origin/master
    git ls-files --others --exclude-standard
  } | sed '/^$/d' | sort -u
)"
if [[ -z "${names}" ]]; then
  echo "相对 origin/master 没有改动。" >&2
  exit 1
fi
while IFS= read -r name; do
  if [[ ! "${name}" =~ ${allowed_re} ]]; then
    echo "改动超出 sidecar、验收脚本和变更记录：${name}" >&2
    exit 1
  fi
done <<< "${names}"
for forbidden in deploy/k8s scripts/k8s/probe-egress.sh jasagent-app jasagent-llm jasagent-plugin jasagent-mcp jasagent-gateway jasagent-web jasagent-agentpass; do
  if git diff --name-only origin/master -- "${forbidden}" | grep -q .; then
    echo "碰到了不应修改的路径：${forbidden}" >&2
    exit 1
  fi
  if git ls-files --others --exclude-standard -- "${forbidden}" | grep -q .; then
    echo "新增了不应修改的路径：${forbidden}" >&2
    exit 1
  fi
done

changelog="changelog/2026-12-02-sidecar-https-only-request-headers.md"
if [[ ! -f "${changelog}" ]]; then
  echo "缺少变更记录。" >&2
  exit 1
fi
if ! grep -q 'jasagent-sidecar' "${changelog}" || ! grep -q 'scripts' "${changelog}" \
  || ! grep -q 'deploy/k8s' "${changelog}" || ! grep -q 'probe-egress.sh' "${changelog}" \
  || ! grep -q 'test-029-sidecar-https-only-request-headers.sh' "${changelog}" \
  || ! grep -q 'test-028-sidecar-untrusted-dest-response-headers.sh' "${changelog}" \
  || ! grep -q 'test-021-sidecar-egress-threads.sh' "${changelog}" \
  || ! grep -q 'test-018-sidecar-egress.sh' "${changelog}" \
  || ! grep -q '第 11 到第 14 条' "${changelog}"; then
  echo "变更记录没有写明模块和验证方式。" >&2
  exit 1
fi
if grep -R -n -E 'BEGIN PRIVATE KEY|AKIA[0-9A-Z]{16}' \
  jasagent-sidecar/src/main "${changelog}" >/dev/null; then
  echo "仓库里出现了密钥材料。" >&2
  exit 1
fi
pass "范围、注释和变更记录"

section "1-10 模块测试"
if ! command -v mvn >/dev/null 2>&1; then
  echo "找不到 mvn。" >&2
  exit 1
fi
mvn -pl jasagent-sidecar -am test -Dsurefire.failIfNoSpecifiedTests=false \
  -Dtest=SidecarEgressTest,SidecarHealthTest,SidecarContractTest,SidecarStreamTest,SidecarDestinationTest,TicketWireTest,LlmAllowlistTest,SidecarPlatformThreadTest
pass "模块测试"

printf '029 TEST PASSED\n'
