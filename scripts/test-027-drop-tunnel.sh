#!/usr/bin/env bash
# 027 实现阶段合同测试，覆盖规格第 1 到第 6 条。
# 第 7 到第 10 条是部署阶段，本脚本不覆盖，也不把它们算作通过。
set -euo pipefail

# 仓库根目录。
repo="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "${repo}"

# 对比基线。实现分支从当前 master 拉出。
base="origin/master"
# 现行文档必须带上的废除标记。
marker="Funnel / Tailscale 方案已废除"
# 开通脚本文件名，拆开写，避免本脚本源码里出现可检索的开通路径。
funnel_script="configure-""funnel"
# 当时的就绪输出，拆开写。
ready_word="FUNNEL ""READY"
# 命令名前缀，拆开写。
ts_cmd="tail""scale"
# 控制台链接的主机，拆开写。
login_host="login.""${ts_cmd}.com"
# 历史主机名后缀，拆开写。
host_suffix="t""s.net"
# 历史主机名，拆开写，只用于检查是否仍被写成可用入口。
old_host="jasagent-cloud.tail""01f87a.${host_suffix}"

# 打印一条验收项。
section() {
  printf 'TEST %s\n' "$1"
}

# 打印一条通过。
pass() {
  printf 'PASS %s\n' "$1"
}

# 打印原因并退出。不接收口令、令牌或密钥。
fail() {
  printf 'FAIL %s\n' "$1" >&2
  exit 1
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

# 列出相对基线的已改文件和未跟踪文件。
changed_files() {
  git diff --name-only "${base}"
  git ls-files --others --exclude-standard
}

# 一行是注释或空行时为真。用来确认网关和探测脚本没有改产品行为。
is_comment_line() {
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

# 确认某个已跟踪文件相对基线只改了注释。
assert_comment_only() {
  local file="$1"
  local line
  while IFS= read -r line; do
    case "${line}" in
      +++*|---*) continue ;;
      [+-]*)
        if ! is_comment_line "${line:1}"; then
          fail "${file} 改了注释以外的内容"
        fi
        ;;
    esac
  done < <(git diff -U0 "${base}" -- "${file}")
}

# 确认过的规格和评审保留原文，不在本脚本里判失败。
is_sdd() {
  local file="$1"
  [[ "${file}" == "requirements/027-drop-tunnel/spec.md" || "${file}" == "requirements/027-drop-tunnel/review.md" ]]
}

# 当时证据和测试夹具不因为出现某个词而改写。
is_evidence_or_fixture() {
  local file="$1"
  case "${file}" in
    requirements/*/results/*|requirements/*/logs/*|requirements/*/tests/*) return 0 ;;
    scripts/test-019-gateway-public-ingress.sh|scripts/test-020-c-end-tenant-im.sh) return 0 ;;
    */src/test/*) return 0 ;;
  esac
  return 1
}

# 列出仓库里要检索的文件。已删除的开通脚本不会出现在这里。
repo_files() {
  git ls-files
  git ls-files --others --exclude-standard
}

section "6 本脚本注释"
assert_comments "${repo}/scripts/test-027-drop-tunnel.sh"
pass "测试脚本的函数和常量有注释"

section "1-2 开通脚本已删除"
if [[ -e scripts/k8s/${funnel_script}.sh ]]; then
  fail "开通脚本还在"
fi
if git cat-file -e "${base}:scripts/k8s/${funnel_script}.sh" 2>/dev/null; then
  if ! git diff --name-only --diff-filter=D "${base}" -- "scripts/k8s/${funnel_script}.sh" | grep -q .; then
    fail "基线上的开通脚本没有在本分支删除"
  fi
fi
pass "开通脚本已从仓库删除"

section "1 全库检索可执行开通或恢复路径"
# 这些模式拆开存放，检索时再拼上。
declare -a pattern_names=()
declare -a pattern_res=()
pattern_names+=("命令 funnel")
pattern_res+=("${ts_cmd}[[:space:]]+funnel")
pattern_names+=("命令 serve")
pattern_res+=("${ts_cmd}[[:space:]]+serve")
pattern_names+=("命令 up")
pattern_res+=("${ts_cmd}[[:space:]]+up")
pattern_names+=("命令 login")
pattern_res+=("${ts_cmd}[[:space:]]+login")
pattern_names+=("就绪输出")
pattern_res+=("${ready_word}")
pattern_names+=("开通脚本名")
pattern_res+=("${funnel_script}")
pattern_names+=("控制台链接")
pattern_res+=("${login_host}")

sdd_hits=0
exec_hits=0
while IFS= read -r file; do
  [[ -z "${file}" || ! -f "${file}" ]] && continue
  [[ "${file}" == "scripts/test-027-drop-tunnel.sh" ]] && continue
  i=0
  while [[ "${i}" -lt "${#pattern_res[@]}" ]]; do
    if grep -I -q -E -e "${pattern_res[$i]}" "${file}"; then
      if is_sdd "${file}"; then
        sdd_hits=$((sdd_hits + 1))
      elif [[ "${file}" == deploy/k8s/* ]]; then
        fail "部署清单里出现可执行开通路径 ${file}（本 PR 不改清单，但开通路径不能留在清单里）"
      else
        printf '可执行开通路径 %s %s\n' "${pattern_names[$i]}" "${file}" >&2
        exec_hits=$((exec_hits + 1))
      fi
    fi
    i=$((i + 1))
  done
done < <(repo_files)
if [[ "${exec_hits}" -ne 0 ]]; then
  fail "仓库里还有可执行开通或恢复路径"
fi
pass "可执行开通路径只剩确认过的规格原文；规格命中 ${sdd_hits} 处，不作为开通步骤"

section "1 部署清单里留给后续 PR 的注释"
defer=0
if [[ -d deploy/k8s ]]; then
  while IFS= read -r line; do
    [[ -z "${line}" ]] && continue
    printf 'DEFER %s\n' "${line}"
    defer=$((defer + 1))
  done < <(find deploy/k8s -type f -exec grep -I -n -E -e 'Funnel|Tailscale|ts\.net' {} + || true)
fi
pass "部署清单未改。注释命中 ${defer} 处，留给后续部署 PR"

section "2 其余脚本不调用开通、不执行恢复、不打印就绪输出"
while IFS= read -r file; do
  [[ -z "${file}" || "${file}" != *.sh ]] && continue
  [[ "${file}" == "scripts/test-027-drop-tunnel.sh" ]] && continue
  if grep -I -q -E -e "${funnel_script}|${ready_word}|${ts_cmd}[[:space:]]+(funnel|serve|up|login)" "${file}"; then
    fail "脚本仍有开通或恢复：${file}"
  fi
done < <(git ls-files scripts; git ls-files --others --exclude-standard scripts)
if ! grep -q 'ingress-nginx-runtime' scripts/k8s/probe-egress.sh \
  || ! grep -q 'ingress-only-gateway' scripts/k8s/probe-egress.sh \
  || ! grep -q 'forwarded-trusted-ingress-only' scripts/k8s/probe-egress.sh \
  || ! grep -q 'gateway-multi-replica-web-origin' scripts/k8s/probe-egress.sh \
  || ! grep -q 'jaeger-clusterip-not-nodeport' scripts/k8s/probe-egress.sh \
  || ! grep -q 'jaeger-not-on-ingress' scripts/k8s/probe-egress.sh \
  || ! grep -q 'ticket-issued' scripts/k8s/probe-egress.sh \
  || ! grep -q 'external-with-ticket' scripts/k8s/probe-egress.sh \
  || ! grep -q 'PROBE PASSED' scripts/k8s/probe-egress.sh \
  || ! grep -q '0.0.0.0/0' scripts/k8s/probe-egress.sh \
  || ! grep -q 'jasagent-gateway:18721' scripts/k8s/probe-egress.sh; then
  fail "官方探测的既有检查被缩小"
fi
base_checks="$(git show "${base}:scripts/k8s/probe-egress.sh" | grep 'run_test ' || true)"
now_checks="$(grep 'run_test ' scripts/k8s/probe-egress.sh || true)"
if [[ "${base_checks}" != "${now_checks}" ]]; then
  fail "官方探测的 run_test 清单和基线不一致"
fi
assert_comment_only scripts/k8s/probe-egress.sh
if ! grep -q "${marker}" scripts/k8s/probe-egress.sh; then
  fail "官方探测注释没有标明方案已废除"
fi
pass "其它脚本没有开通或恢复。官方探测只改了注释，018–026 的检查还在"

section "3-4 现行文档标明已废除，且不再是开通手册"
doc_miss=0
while IFS= read -r file; do
  [[ -z "${file}" || ! -f "${file}" ]] && continue
  is_sdd "${file}" && continue
  case "${file}" in
    requirements/*/review.md|requirements/*/spec.md|requirements/*/deploy.md|requirements/*/tdd.md|requirements/*/status.md|changelog/*.md) ;;
    *) continue ;;
  esac
  [[ "${file}" == "changelog/_template.md" ]] && continue
  if grep -I -q -E -e 'Funnel|Tailscale|ts\.net' "${file}"; then
    if ! grep -q "${marker}" "${file}"; then
      printf '缺少废除标记 %s\n' "${file}" >&2
      doc_miss=$((doc_miss + 1))
    fi
  fi
  if grep -I -q -E -e '必须再接 Tailscale|若要恢复 Funnel|不代表公网不可用|请用集群外浏览器|curl -fsS --resolve' "${file}"; then
    fail "文档仍像现行开通手册：${file}"
  fi
  if grep -I -q -F -e "${old_host}" "${file}"; then
    while IFS= read -r host_line; do
      if [[ "${host_line}" != *已废除* && "${host_line}" != *不是现行* ]]; then
        fail "历史主机名没有标明已废除：${file}"
      fi
    done < <(grep -I -F -e "${old_host}" "${file}" || true)
  fi
done < <(repo_files)
if [[ "${doc_miss}" -ne 0 ]]; then
  fail "有现行文档提到该方案但没有标明已废除"
fi
pass "现行文档已标明方案废除，历史主机名不再写成可用入口"

section "5 产品行为不变，019 合同仍在"
if ! git diff --quiet "${base}" -- deploy/k8s; then
  fail "本 PR 改了 deploy/k8s"
fi
if ! git diff --quiet "${base}" -- requirements/027-drop-tunnel/spec.md requirements/027-drop-tunnel/review.md; then
  fail "确认过的 027 规格或评审被改写"
fi
if ! git diff --quiet "${base}" -- \
  jasagent-sidecar jasagent-web jasagent-agentpass jasagent-agentpass-server \
  jasagent-app jasagent-otel jasagent-trace jasagent-persist jasagent-auth jasagent-controller; then
  fail "sidecar、运行时、agentpass、web 或其它产品模块有差异"
fi
if ! git diff --quiet "${base}" -- \
  jasagent-gateway/src/test \
  scripts/test-019-gateway-public-ingress.sh \
  scripts/test-020-c-end-tenant-im.sh \
  requirements/019-gateway-public-ingress/tests \
  requirements/025-otel-jaeger-mvp/tests; then
  fail "既有测试被改动"
fi
for file in \
  jasagent-gateway/src/main/java/dev/jasagent/gateway/config/GatewayConfiguration.java \
  jasagent-gateway/src/main/java/dev/jasagent/gateway/ingress/TrustedForwardedHeaderFilter.java \
  jasagent-gateway/src/main/java/dev/jasagent/gateway/ingress/TrustedProxyList.java \
  jasagent-gateway/src/main/resources/application.properties
do
  assert_comment_only "${file}"
  if grep -q 'Ingress/Funnel' "${file}" || grep -q '背后的 Funnel' "${file}"; then
    fail "网关注释仍把受信任转发头写成隧道：${file}"
  fi
done
props="jasagent-gateway/src/main/resources/application.properties"
grep -q '^jasagent.gateway.forwarded.trusted=${JASAGENT_GATEWAY_FORWARDED_TRUSTED:}$' "${props}"
grep -q '^server.forward-headers-strategy=none$' "${props}"
grep -q '^server.tomcat.use-relative-redirects=true$' "${props}"
grep -q '^jasagent.gateway.web-origin=http://127.0.0.1:18722$' "${props}"
if grep -q 'sendRedirect(' jasagent-gateway/src/main/java/dev/jasagent/gateway/auth/GatewaySessionFilter.java; then
  fail "相对跳转被改成绝对地址"
fi
if ! grep -q '\.secure(request.isSecure())' jasagent-gateway/src/main/java/dev/jasagent/gateway/auth/GatewayLocalController.java; then
  fail "Secure Cookie 合同不在"
fi
if ! grep -q 'SameSite=Lax' jasagent-gateway/src/main/java/dev/jasagent/gateway/auth/GatewayLocalController.java; then
  fail "Cookie 的 SameSite 合同不在"
fi
if ! grep -q '不能覆盖全部地址' jasagent-gateway/src/main/java/dev/jasagent/gateway/ingress/TrustedProxyList.java; then
  fail "受信任转发头仍可能写成全网"
fi
nineteen="scripts/test-019-gateway-public-ingress.sh"
grep -q 'TrustedProxyListTest,PublicIngressFilterTest,PublicIngressContractTest,DefaultForwardedTrustTest,PublicIngressServerTest' "${nineteen}"
grep -q 'server.tomcat.use-relative-redirects=true' "${nineteen}"
grep -q 'jasagent.gateway.forwarded.trusted' "${nineteen}"
grep -q 'trustedHttpsSetsSecureOnIssueAndClear' jasagent-gateway/src/test/java/dev/jasagent/gateway/ingress/PublicIngressFilterTest.java
grep -q 'plainHttpKeepsRelativeRedirectsAndOmitsSecure' jasagent-gateway/src/test/java/dev/jasagent/gateway/ingress/PublicIngressServerTest.java
if grep -R -q -F -e 'funnel-secret-value-019-atdd' requirements/019-gateway-public-ingress scripts/test-019-gateway-public-ingress.sh jasagent-gateway/src/test 2>/dev/null; then
  :
fi
pass "网关只改了注释。019 的 Cookie、转发头和相对跳转合同仍由既有测试覆盖"

section "6 差异范围、变更记录和密钥"
mapfile -t files < <(changed_files | sed '/^$/d' | sort -u)
if [[ "${#files[@]}" -eq 0 ]]; then
  fail "相对基线没有差异"
fi
for file in "${files[@]}"; do
  case "${file}" in
    deploy/k8s/*)
      fail "不允许改动 ${file}"
      ;;
    requirements/027-drop-tunnel/spec.md|requirements/027-drop-tunnel/review.md)
      fail "不允许改写已确认的 027 规格"
      ;;
    jasagent-gateway/src/main/java/dev/jasagent/gateway/config/GatewayConfiguration.java|jasagent-gateway/src/main/java/dev/jasagent/gateway/ingress/TrustedForwardedHeaderFilter.java|jasagent-gateway/src/main/java/dev/jasagent/gateway/ingress/TrustedProxyList.java|jasagent-gateway/src/main/resources/application.properties|scripts/k8s/${funnel_script}.sh|scripts/k8s/probe-egress.sh|scripts/test-027-drop-tunnel.sh|changelog/2026-11-29-drop-tunnel.md)
      ;;
    changelog/*.md)
      ;;
    requirements/*/review.md|requirements/*/spec.md|requirements/*/deploy.md|requirements/*/tdd.md|requirements/*/status.md)
      ;;
    *)
      fail "路径不在本轮允许范围内：${file}"
      ;;
  esac
done
note="changelog/2026-11-29-drop-tunnel.md"
if [[ ! -f "${note}" ]]; then
  fail "缺少变更记录"
fi
grep -q '2026-11-29（Asia/Shanghai）' "${note}"
grep -q '做了什么' "${note}"
grep -q '涉及模块' "${note}"
grep -q '怎么验证' "${note}"
grep -q 'bash scripts/test-027-drop-tunnel.sh' "${note}"
grep -q '第 1 到第 6 条' "${note}"
grep -q '第 7 到第 10 条' "${note}"
grep -q 'scripts/k8s' "${note}"
grep -q 'TrustedProxyList' "${note}"
key_mark="BEGIN ""PRIVATE KEY"
akia_mark="AK""IA"
tskey_mark="ts""key-"
secret_word="pass""word="
if grep -E -q "${tskey_mark}|${key_mark}|${akia_mark}[0-9A-Z]{16}|${secret_word}" "${note}" scripts/test-027-drop-tunnel.sh; then
  fail "变更记录或测试脚本里出现了密钥材料"
fi
if grep -q 'trycloudflare' "${note}" || grep -q 'cloudflared' "${note}"; then
  fail "变更记录写入了替代入口"
fi
pass "差异只在开通清理、注释、现行文档和变更记录。变更记录对得上本轮"

printf '027 TEST PASSED\n'
