# 部署记录 027-drop-tunnel

> **已废除（027）**：Funnel / Tailscale 方案已废除。下文若出现 Funnel、Tailscale、历史 `*.ts.net` 或宿主机 NodePort，只是当时记录或本轮清理对象，不是现行公网入口，也不能当作开通或恢复步骤。公网入口仍不能写成可用。019 的受信任转发头、Secure Cookie 和相对跳转仍然有效，废除的只是这条隧道。

**时间**：2026-11-29（Asia/Shanghai）。本文件写规格第 7 到第 10 条在部署云电脑上的结果。验收环境是这台云电脑，不再依赖 Hang 的 Mac。口令、令牌、Tailscale 凭证、Authorization、Cookie 和密钥原文不写入本文件。

实现和 ATDD 已随 [PR #21](https://github.com/xuhang113/JaSAgent/pull/21) 用 merge commit 合入 master：[`1c747d7`](https://github.com/xuhang113/JaSAgent/commit/1c747d76924fb0c2ce4d119865e58e26c6d74888)（20:57 Asia/Shanghai），父提交 [`be273566`](https://github.com/xuhang113/JaSAgent/commit/be273566e932019edce4ec44d35393e318a89c72) 和 [`8823405`](https://github.com/xuhang113/JaSAgent/commit/8823405847baebf5543a43c42c488235785dee85)。领队核对过 ATDD 头 `8823405`：T-001 至 T-006 均为通过，没有靠恢复 Funnel 或集群外登录把测试做绿，`deploy/k8s` 未动。master 上 `scripts/k8s/configure-funnel.sh` 已经不在。产品/部署基线在本轮合入前是 [`42670d7`](https://github.com/xuhang113/JaSAgent/commit/42670d7f2e60cfa8910505dd5dcc9adafcc395b8)。

本分支从 `1c747d7` 另开，只改 `deploy/k8s` 里 T-003 留给部署的 4 处 Ingress 注释，并写本记录。不改产品代码、测试、官方集群脚本或 Ingress 对象/Service/ConfigMap 的 spec。不直接推 master。第 7 条官方探测的结果在跑完后回写到同一 PR，没有结果前本文件不算完成。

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
- agent 现状（尚未当作第 7 条结果）：`jasagent-agent-0` / `jasagent-agent-1` 为 1/2，agent 容器 Running 但 Readiness `/health` 为 503 或超时；`jasagent-agent-2` / `jasagent-agent-3` 的 agent 容器 CrashLoopBackOff，日志为 `IllegalStateException: agentpass store`。sidecar 为 Ready。官方探测必须仍整体跑完，不缩小、不跳过 018–026 既有项。若探测因此失败，会把失败项如实写入本文件，不会改探测脚本，也不会靠恢复 Funnel 或集群外登录把结果做绿。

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

尚未跑完。结果回写前本条不算通过，本文件也不算完成。探测脚本在本分支相对 `1c747d7` 没有改。脚本里仍有 `ingress-nginx-runtime`、`ingress-only-gateway`、`forwarded-trusted-ingress-only`、`gateway-multi-replica-web-origin`、`jaeger-clusterip-not-nodeport`、`jaeger-not-on-ingress`、`ticket-issued`、`external-with-ticket`。

### 第 8 条：Ingress 仍只转到 `jasagent-gateway:18721`；Jaeger 不进 Ingress；026 附件仍由网关处理

通过（2026-11-29 21:00–21:02 Asia/Shanghai，集群对象核对）。全集群 Ingress 只有 `jasagent/jasagent-gateway`，路径 `/` 的后端只有 `jasagent-gateway:18721`。web、Nacos、MySQL、Redis、agent、agentpass、Jaeger 都没有挂到入口。`jasagent-jaeger` 为 ClusterIP，没有 nodePort。没有单独的附件 Service。官方探测里的 `ingress-only-gateway` 和 `jaeger-not-on-ingress` 仍以第 7 条跑出的结果为准。

### 第 9 条：不恢复 Funnel，不执行 `tailscale up` / `tailscale login`，不接替代入口，不把公网入口、历史主机名、宿主机 NodePort 或新主机名写成可用

通过。本轮没有执行 `tailscale up`、`tailscale login`、`tailscale funnel` 或 `tailscale serve`，没有接 Cloudflare 或其他替代入口，也没有写新的公网主机名。核对时 `tailscaled` 未运行，`/var/lib/tailscale` 不存在。清单注释已去掉把 Funnel / 历史 `*.ts.net` 写成现行转发的表述，并把本节点 NodePort 写明不是可用公网入口。去掉之后公网入口仍不能写成可用。

### 第 10 条：本记录写有环境地址、命令和集成测试结果；清单改动由部署开 PR，不直接推 master

部分完成。环境地址已写。清单注释由本部署 PR 提交，不直接推 master。第 7 条官方探测的命令和集成测试结果尚未回写；回写前本条和本文件都不算完成。验收环境是部署的云电脑，没有改 Hang 的 Mac。

本 PR 等审查、走查和官方探测过了再由领队合并。部署侧不合并。
