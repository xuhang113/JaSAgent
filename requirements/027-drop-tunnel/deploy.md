# 部署记录 027-drop-tunnel

> **已废除（027）**：Funnel / Tailscale 方案已废除。下文若出现 Funnel、Tailscale、历史 `*.ts.net` 或宿主机 NodePort，只是当时记录或本轮清理对象，不是现行公网入口，也不能当作开通或恢复步骤。公网入口仍不能写成可用。019 的受信任转发头、Secure Cookie 和相对跳转仍然有效，废除的只是这条隧道。

**时间**：2026-11-29（Asia/Shanghai）。本文件写规格第 7 到第 10 条在部署云电脑上的结果。验收环境是这台云电脑，不再依赖 Hang 的 Mac。口令、令牌、Tailscale 凭证、Authorization、Cookie 和密钥原文不写入本文件。

实现和 ATDD 已随 [PR #21](https://github.com/xuhang113/JaSAgent/pull/21) 用 merge commit 合入 master：[`1c747d7`](https://github.com/xuhang113/JaSAgent/commit/1c747d76924fb0c2ce4d119865e58e26c6d74888)（20:57 Asia/Shanghai），父提交 [`be273566`](https://github.com/xuhang113/JaSAgent/commit/be273566e932019edce4ec44d35393e318a89c72) 和 [`8823405`](https://github.com/xuhang113/JaSAgent/commit/8823405847baebf5543a43c42c488235785dee85)。领队核对过 ATDD 头 `8823405`：T-001 至 T-006 均为通过，没有靠恢复 Funnel 或集群外登录把测试做绿，`deploy/k8s` 未动。master 上 `scripts/k8s/configure-funnel.sh` 已经不在。产品/部署基线在本轮合入前是 [`42670d7`](https://github.com/xuhang113/JaSAgent/commit/42670d7f2e60cfa8910505dd5dcc9adafcc395b8)。

本分支从 `1c747d7` 另开，只改 `deploy/k8s` 里 T-003 留给部署的 4 处 Ingress 注释，并写本记录。不改产品代码、测试、官方集群脚本或 Ingress 对象/Service/ConfigMap 的 spec。不直接推 master。第 7 条官方探测的结果已回写到同一 PR。

## 清单注释

T-003 记录的 4 处已改成注释，YAML spec 未动：

| 文件 | 原注释 | 现注释 |
| --- | --- | --- |
| `deploy/k8s/ingress-gateway.yaml` 第 2 行 | 不写死某个 `*.ts.net` 主机名，避免 Funnel 主机名变化后还要改清单；任意 Host 都只到网关。 | 不写死任何主机名。任意 Host 都只转到网关。 |
| `deploy/k8s/ingress-gateway.yaml` 第 6 行 | 本轮不恢复 Funnel，也不把公网入口写成可用。 | 公网入口不能写成可用。不接替代入口。 |
| `deploy/k8s/ingress-nginx.yaml` 第 3 行 | Service 为 NodePort（30080/30443），供本机 Tailscale Funnel 转发；不把 web、Nacos、MySQL、Redis、agent 挂到这条入口。 | Service 类型为 NodePort（30080/30443）。这只是本节点上的端口，不是可用公网入口。不把 web、Nacos、MySQL、Redis、agent 挂到这条入口。 |
| `deploy/k8s/ingress-nginx.yaml` 第 4 行 | 关闭整包缓冲，拉长读超时，便于控制台 EventSource 穿过。Funnel 终止 TLS 后以 HTTP 打到 NodePort，控制器给上游补上 X-Forwarded-Proto: https。 | 关闭整包缓冲，拉长读超时，便于控制台 EventSource 穿过。控制器按 019 约定给上游补上 X-Forwarded-Proto: https。 |

改完后 `deploy/k8s` 下已检索不到 `Funnel`、`Tailscale`、`ts.net`、`configure-funnel`、`FUNNEL READY`。Ingress 仍只转到 `jasagent-gateway:18721`。Ingress-nginx 仍无 hostNetwork、仍纳入 gVisor。`ingress-nginx-proxy-headers` 仍按 019 补 `X-Forwarded-Proto: https` 和 `X-Forwarded-Port: 443`。Service 类型仍是 NodePort，本轮不把它写成可用公网入口，也不改成别的入口。

## 环境

核对时间 2026-11-29 21:00–21:02（Asia/Shanghai）。集群仍是 2026-11-27 为 026 拉起的同一套，没有为 027 重建，也没有恢复 Funnel。

- 节点：`grok-bot-vm-209170388`，Kubernetes `v1.31.4+k3s1`，containerd `1.7.23-k3s2`，操作系统 Debian GNU/Linux 13 (trixie)，内核 `6.12.113+`，节点 Internal-IP `172.30.0.2`，没有 ExternalIP。节点 Ready，Age 约 2d2h。
- 命名空间：`jasagent`（业务），`ingress-nginx`（入口控制器）。
- 网关：Deployment `spec.replicas=2` 且 `readyReplicas=2`。Pod `jasagent-gateway-7c478d86b-vnxdv`（`10.42.0.69`）和 `jasagent-gateway-7c478d86b-wgm56`（`10.42.0.68`）。Service ClusterIP `10.43.245.50:18721`。
- `JASAGENT_GATEWAY_WEB_ORIGIN`：`http://jasagent-web.jasagent.svc.cluster.local:18722`
- `JASAGENT_GATEWAY_JAEGER_ORIGIN`：`http://jasagent-jaeger.jasagent.svc.cluster.local:16686`
- `JASAGENT_GATEWAY_FORWARDED_TRUSTED`：来自 ConfigMap `jasagent-gateway-forwarded` 的 `trusted=10.42.0.63/32`（Ingress 控制器 Pod IP），不是 `0.0.0.0/0` 或 `::/0`。
- Ingress 对象只有 `jasagent/jasagent-gateway`，class `nginx`，hosts `*`，address `172.30.0.2`，后端只有 `jasagent-gateway:18721`。web、Nacos、MySQL、Redis、agent、agentpass、Jaeger 都不在 Ingress 上。没有单独的附件 Service。
- Ingress-nginx：控制器 Pod `ingress-nginx-controller-788bbd94df-kshfc`（`10.42.0.63`）1/1。Service `ingress-nginx/ingress-nginx-controller` 类型 NodePort，ClusterIP `10.43.2.239`，端口 80:30080 / 443:30443。这只是本节点上的端口，不是可用公网入口。
- Jaeger Service `jasagent-jaeger` 类型 ClusterIP（16686、4317），没有 nodePort，也不在 Ingress 上。026 附件仍由网关处理。
- 本轮不执行 `tailscale up`、`tailscale login` 或 `tailscale funnel`，不接 Cloudflare 或其他替代入口，也不另写新的公网主机名。核对时 `tailscaled` 未运行，`/var/lib/tailscale` 不存在。历史主机名不是可用入口。
- 21:00–21:05 时 agent 尚未 Ready：`jasagent-agent-0` / `jasagent-agent-1` 为 1/2，Readiness `/health` 为 503 或超时；HPA 当时把 StatefulSet 扩到 4，`jasagent-agent-2` / `jasagent-agent-3` 的 agent 容器 CrashLoopBackOff，日志为 `IllegalStateException: agentpass store`（`AgentPassLedger.ensure` 连不上库）。原因见下文云电脑网络兜底，不是本分支注释改动造成的。21:11 第二次官方探测时 HPA 已回到 `replicas=2`，`jasagent-agent-0` / `jasagent-agent-1` 均为 2/2，`/health` 为 `{"status":"ok","storage":"up"}`，Nacos 上两台实例健康。

## 环境地址

| 服务 | 实测地址 |
| --- | --- |
| Ingress 对象 | `jasagent/jasagent-gateway`，class nginx，后端只有 `jasagent-gateway:18721`，address `172.30.0.2`。不是公网入口。 |
| 本机 Ingress-nginx NodePort | Service NodePort HTTP 30080 / HTTPS 30443，ClusterIP `10.43.2.239`，控制器 Pod IP `10.42.0.63`。只是这台云电脑节点上的端口，节点没有 ExternalIP，不能写成可用公网入口，也不能替代已废除的隧道。 |
| 公网入口 | 不能写成可用。本轮没有恢复 Funnel，没有执行 `tailscale up` 或 `tailscale login`，没有接替代入口，也没有写新主机名。`tailscaled` 未运行，`/var/lib/tailscale` 不存在。 |
| 网关（集群内） | `http://jasagent-gateway.jasagent.svc.cluster.local:18721`，ClusterIP `10.43.245.50`。就绪副本 Pod IP `10.42.0.69`、`10.42.0.68`。 |
| Jaeger | ClusterIP `jasagent-jaeger.jasagent.svc.cluster.local:16686`，不进 Ingress，只经网关 `/admin/jaeger` 反代。 |

这些地址都不是给 Hang 在集群外登录用的入口。

## 验收

### 第 7 条：官方 `scripts/k8s/probe-egress.sh` 整体为 `PROBE PASSED`，018–026 不缩小、不跳过

通过。官方探测脚本在本分支相对 `1c747d7` / origin master 没有改（`git diff origin/master -- scripts/k8s/probe-egress.sh` 为空）。没有缩小、没有跳过 018–026 既有项，没有靠恢复 Funnel 或集群外登录把结果做绿。

命令（部署云电脑，工作目录为本分支检出）：

```
export PATH=/home/box/bin:$PATH
export KUBECONFIG=/etc/rancher/k3s/k3s.yaml
export JASAGENT_K3S_BIN=/home/box/opt/k3s
bash scripts/k8s/probe-egress.sh
```

第一次：2026-11-29 21:04:50–21:05:03（Asia/Shanghai），头提交 `f930e2e`，退出码 1，打印 `PROBE FAILED`。完整日志在云电脑 `/tmp/027-probe-egress.log`。失败项：`FAIL discovered-instances`（`nacos-query-failed`）、`FAIL pods-ready`（agent-0/1 为 1/2，agent-2/3 CrashLoopBackOff）、`FAIL gvisor-sidecar`、`FAIL llm-deepseek-no-ticket`、`FAIL llm-xai-no-ticket`、`FAIL external-no-ticket-denied`、`FAIL ticket-issued`、`FAIL external-with-ticket`。后几项是发现列表为空，kubectl 选不到 agent Pod，不是把检查跳过。当时仍通过的有：`runtime-class`、`gvisor-discovered-agents`、`gvisor-gateway`、`gvisor-agentpass`、`gvisor-nacos`、`gateway-identity`、`agentpass-identity`、`gateway-discovered-agents`、`mysql-discovered-agents`、`redis-discovered-agents`、`agent-direct-external-blocked`、`ingress-nginx-runtime`、`ingress-only-gateway`、`forwarded-trusted-ingress-only`、`gateway-multi-replica-web-origin`、`jaeger-clusterip-not-nodeport`、`jaeger-not-on-ingress`。

失败原因与 026 相同，不是本分支注释改动：云电脑内核没有 `/lib/modules`，也没有 `xt_statistic`。k3s kube-proxy 的 `iptables-restore` 仍报 `Extension statistic revision 0 not supported, missing kernel module?`，本轮没有改成 IPVS。21:05 前后核对时，nat 表 `KUBE-SERVICES` 里只剩 kubernetes、mysql、jaeger 的 ClusterIP 规则；Nacos、网关、agentpass、web、redis、kube-dns、Ingress-nginx 的 ClusterIP 以及 NodePort 30080/30443/30300 的规则都不在。宿主机访问 Nacos ClusterIP `10.43.17.146:8848` 超时。Pod 内访问 `jasagent-mysql` / `jasagent-nacos` 等服务名失败，agent `/health` 为 `{"status":"down","storage":"down"}`。直连 Pod IP 仍可访问 Nacos、网关、agentpass。

按 026 的同一类云电脑网络兜底，在宿主机用 `iptables-legacy` 把当时还活着的端点补回 ClusterIP / NodePort DNAT，不使用 `xt_statistic`，网关双端点时固定先走 `10.42.0.68`（另一端点规则留在链上但不作为概率分流）。没有改官方 `scripts/k8s/probe-egress.sh`、`scripts/up-stack.sh`、`scripts/k8s/prepare-cluster.sh`，没有改产品代码，没有重启或删除 agent Pod。补回后 Nacos / 网关 / agentpass ClusterIP 可访问；kube-dns UDP 53 可解析服务名；Pod 内可连 `jasagent-mysql` 和 `jasagent-nacos`。agent-0/1 的 `/health` 随后为 `{"status":"ok","storage":"up"}` 且 Ready 2/2，并向 Nacos 重新注册为健康。metrics-server ClusterIP 也能用后，HPA 从 4 回到 2，CrashLoop 的 agent-2/3 已不在。本轮没有执行 `tailscale up` / `login` / `funnel` / `serve`。宿主机 `127.0.0.1:30080/health` 在补回 NodePort 规则后返回 200，这只说明本节点端口，不是可用公网入口。

第二次：2026-11-29 21:11:20–21:11:26（Asia/Shanghai），头提交仍是 `f930e2e`，退出码 0，打印 `PROBE PASSED`。完整日志在云电脑 `/tmp/027-probe-egress-2.log`。结果：

- `PASS discovered-instances`（`10.42.0.67:8080 jasagent-agent-0`，`10.42.0.66:8080 jasagent-agent-1`）
- `PASS pods-ready`（全部 jasagent Pod Ready，agent 2/2）
- `PASS runtime-class`（agent 两容器 gvisor true,true；mysql/redis runtime none 仍为 true，其余 gvisor）
- `PASS gvisor-discovered-agents`、`PASS gvisor-gateway`、`PASS gvisor-agentpass`、`PASS gvisor-sidecar`、`PASS gvisor-nacos`
- `PASS gateway-identity`（`{"status":"up"}`）、`PASS agentpass-identity`（`{"service":"agentpass","status":"ok"}`）
- `PASS gateway-discovered-agents`、`PASS mysql-discovered-agents`（两台 `/health` 均为 `{"status":"ok","storage":"up"}`）、`PASS redis-discovered-agents`（`+PONG`）
- 018 出站：`PASS agent-direct-external-blocked`、`PASS llm-deepseek-no-ticket`、`PASS llm-xai-no-ticket`、`PASS external-no-ticket-denied`、`PASS ticket-issued`、`PASS external-with-ticket`
- 019 / 020 / 024 / 025 / 026 入口与副本：`PASS ingress-nginx-runtime`（gvisor，`hostNetwork=false`）、`PASS ingress-only-gateway`（`jasagent-gateway:18721`）、`PASS forwarded-trusted-ingress-only`（`trusted=10.42.0.63/32`）、`PASS gateway-multi-replica-web-origin`（`replicas=2 ready=2 origin=http://jasagent-web.jasagent.svc.cluster.local:18722`）、`PASS jaeger-clusterip-not-nodeport`（`type=ClusterIP`，没有 nodePort）、`PASS jaeger-not-on-ingress`（后端仍是 `jasagent-gateway:18721`）

集群 MySQL `jasagent` 里 026 写入的探测用账号 `stack`、登录会话 `s1` 和 `net.egress` 允许策略仍在，本轮没有再改库。kube-proxy 仍会因缺少 `xt_statistic` 报 `iptables-restore` 失败；网关保持双副本时，这条失败还可能让 ClusterIP/NodePort DNAT 再次丢失。这是云电脑内核限制，不是 027 清单注释，也没有改成 IPVS。

### 第 8 条：Ingress 仍只转到 `jasagent-gateway:18721`；Jaeger 不进 Ingress；026 附件仍由网关处理

通过。2026-11-29 21:00–21:02（Asia/Shanghai）集群对象核对：全集群 Ingress 只有 `jasagent/jasagent-gateway`，路径 `/` 的后端只有 `jasagent-gateway:18721`。web、Nacos、MySQL、Redis、agent、agentpass、Jaeger 都没有挂到入口。`jasagent-jaeger` 为 ClusterIP，没有 nodePort。没有单独的附件 Service。026 附件仍由网关处理，本轮没有暴露附件服务。官方探测第二次（21:11:20–21:11:26）`PASS ingress-only-gateway` 和 `PASS jaeger-not-on-ingress`，打印的后端都是 `jasagent-gateway:18721`。

### 第 9 条：不恢复 Funnel，不执行 `tailscale up` / `tailscale login`，不接替代入口，不把公网入口、历史主机名、宿主机 NodePort 或新主机名写成可用

通过。本轮没有执行 `tailscale up`、`tailscale login`、`tailscale funnel` 或 `tailscale serve`，没有接 Cloudflare 或其他替代入口，也没有写新的公网主机名。核对时 `tailscaled` 未运行，`/var/lib/tailscale` 不存在。清单注释已去掉把 Funnel / 历史 `*.ts.net` 写成现行转发的表述，并把本节点 NodePort 写明不是可用公网入口。去掉之后公网入口仍不能写成可用。

### 第 10 条：本记录写有环境地址、命令和集成测试结果；清单改动由部署开 PR，不直接推 master

通过。环境地址见上文。清单注释由本部署 PR 的 `f930e2e` 提交；本条把官方探测命令和集成测试结果回写到同一 PR，不直接推 master。验收环境是部署的云电脑，没有改 Hang 的 Mac。第 7 条第二次官方探测为 `PROBE PASSED`、退出码 0。第一次 `PROBE FAILED` 及云电脑 DNAT 兜底也已如实写在第 7 条。

本 PR 等审查、走查和官方探测过了再由领队合并。部署侧不合并。
