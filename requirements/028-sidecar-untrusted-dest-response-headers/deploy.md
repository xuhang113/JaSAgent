# 部署记录 028-sidecar-untrusted-dest-response-headers

**时间**：2026-12-01（Asia/Shanghai）。本文件写规格第 13 到第 16 条在部署云电脑上的结果。验收环境是这台云电脑，不再依赖 Hang 的 Mac。口令、内部令牌、模型密钥、通行证正文和签名密钥原文不写入本文件。

产品实现与 ATDD 在 [PR #23](https://github.com/xuhang113/JaSAgent/pull/23) 分支 `cursor/028-sidecar-untrusted-dest-response-headers-0190`：产品提交 [`d97fabb`](https://github.com/xuhang113/JaSAgent/commit/d97fabb)，ATDD 提交 [`e5f35cd`](https://github.com/xuhang113/JaSAgent/commit/e5f35cde57093d0fd36e3fbf0fd2a5991a23124d)（父提交为产品提交）。T-001 至 T-012 均为通过。该 PR 只含 sidecar 产品代码、测试和结果，不含 `deploy/k8s`，本轮**不合并 #23**，也不动 [#3](https://github.com/xuhang113/JaSAgent/pull/3)。

本文件所在分支从 `e5f35cd` 另开，只增加本记录。YAML 规格未改，sidecar 镜像标签仍是 `jasagent-sidecar:0.1.0`，只更换了 agent Pod 里该标签对应的镜像内容后跑官方探测。不改产品代码、官方集群脚本或探测脚本，不直接推 master。

## 环境

核对时间 2026-12-01 15:14（Asia/Shanghai）。节点仍是 `grok-bot-vm-209170388`，Kubernetes `v1.31.4+k3s1`，containerd `1.7.23-k3s2`，操作系统 Debian GNU/Linux 13 (trixie)，内核 `6.12.113+`，节点 Internal-IP `172.30.0.2`，没有 ExternalIP。节点 Ready。

本轮开始前云电脑刚重启：原 k3s 进程、`/etc/rancher`、`/var/lib/rancher` 和集群数据不在了。按原方式用官方 `scripts/k8s/prepare-cluster.sh` 与 `scripts/up-stack.sh` 从 028 检出 `e5f35cd` 重新拉起，没有改 Hang 的 Mac，也没有恢复 Funnel。

- 命名空间：`jasagent`（业务），`ingress-nginx`（入口控制器）。
- 网关：Deployment `spec.replicas=2` 且 `readyReplicas=2`。Pod `jasagent-gateway-684c5f6644-cl468`（`10.42.0.62`）和 `jasagent-gateway-684c5f6644-zjgts`（`10.42.0.63`）。Service ClusterIP `10.43.44.239:18721`。
- `JASAGENT_GATEWAY_WEB_ORIGIN`：`http://jasagent-web.jasagent.svc.cluster.local:18722`
- Ingress 对象只有 `jasagent/jasagent-gateway`，后端只有 `jasagent-gateway:18721`。web、Nacos、MySQL、Redis、agent、agentpass、Jaeger 都不在 Ingress 上。
- Ingress-nginx：控制器 Pod `ingress-nginx-controller-788bbd94df-6bcmv`（`10.42.0.61`）runtimeClass `gvisor`，`hostNetwork=false`。Service 类型仍是 NodePort。这只是本节点上的端口，不是可用公网入口。
- Jaeger Service `jasagent-jaeger` 类型 ClusterIP（`10.43.184.113`，16686、4317），没有 nodePort，也不在 Ingress 上。
- sidecar：agent Pod `jasagent-agent-0`（`10.42.0.49`）和 `jasagent-agent-1`（`10.42.0.50`）各有 sidecar 容器，镜像标签 `jasagent-sidecar:0.1.0`，运行中的 imageID 为 `sha256:6e5b7ff4dd929959277851b0e86c202ded9f3045494107560cec7d76ab74cb1c`。YAML 未改标签或规格。
- 本轮不执行 `tailscale up`、`tailscale login`、`tailscale funnel` 或 `serve`，不接替代入口，也不把公网入口、历史 `*.ts.net` 主机名或宿主机 NodePort 写成可用。

## 环境地址

集群内地址如下。这些不是公网入口。

- 网关：`http://jasagent-gateway.jasagent.svc.cluster.local:18721`（ClusterIP `10.43.44.239`）
- Nacos：`http://jasagent-nacos.jasagent.svc.cluster.local:8848`（ClusterIP `10.43.97.101`）
- agentpass：`http://jasagent-agentpass.jasagent.svc.cluster.local:18741`（ClusterIP `10.43.245.213`）
- sidecar：agent Pod 本机回环 `http://127.0.0.1:18761`
- MySQL：`jasagent-mysql.jasagent.svc.cluster.local:3306`（ClusterIP `10.43.189.26`）
- Redis：`jasagent-redis.jasagent.svc.cluster.local:6379`（ClusterIP `10.43.74.27`）
- web：`http://jasagent-web.jasagent.svc.cluster.local:18722`（ClusterIP `10.43.218.245`）
- 发现到的 agent：`jasagent-agent-1 10.42.0.50:8080`、`jasagent-agent-0 10.42.0.49:8080`，均为健康。

## 命令

官方路径（在 028 检出 `e5f35cd`，`KUBECONFIG=/etc/rancher/k3s/k3s.yaml`，`JASAGENT_K3S_BIN=/home/box/opt/k3s`）：

```bash
bash scripts/up-stack.sh
bash scripts/k8s/probe-egress.sh
```

探测脚本相对仓库没有改动，sha256 为 `b83fe0b9cd108fd792d48ca1db02d8a55b1e5b83bda74e0c203f6949060365c2`，与 027 通过时相同。018–027 的检查范围没有缩小，也没有跳过既有项。

因云电脑限制，本轮另有只留在云电脑、不进 Git 的兜底，见下一节。没有改 `scripts/up-stack.sh`、`scripts/k8s/prepare-cluster.sh` 或 `scripts/k8s/probe-egress.sh`。

## 云电脑兜底

重启后按官方脚本拉起集群时，遇到并处理了这些本机限制，均如实记录，没有改成 IPVS，也没有恢复 Funnel。

1. 全新集群上官方 `up-stack.sh` 先执行 `write_secrets` 再 `apply_stack`，会因命名空间 `jasagent` 还不存在而失败。本轮没有改官方脚本的这一顺序，先执行了官方 `kubectl apply -f deploy/k8s/namespace.yaml`，再重跑官方 `up-stack.sh`。
2. 官方 `prepare-cluster.sh` 安装的 gVisor `latest` 在重启后变成 `release-20261123.2`，其 shim 协议 v3 不被本机 k3s containerd `1.7.23-k3s2` 接受（`unsupported shim version (3): not implemented`）。2026-11-22 在同一套 k3s 上已经用 `release-20261116.0` 通过过官方探测。本轮把 `/usr/local/bin` 下的 `runsc`、`containerd-shim-runsc-v1` 和整个 `gvisor-bin/` 钉到同一份 `release-20261116.0`，没有改官方安装脚本，也没有用 sidecar 版本豁免开关混装二进制。
3. 云电脑内核没有 `xt_statistic`。k3s kube-proxy 的 `iptables-restore` 仍报 `Extension statistic revision 0 not supported, missing kernel module?`，端点变化后 ClusterIP DNAT 会过期（本轮 Nacos 仍指向已删除的 `10.42.0.47`，网关仍指向已替换的旧副本）。本轮没有改成 IPVS。按 026 / 027 的同一类兜底，用 `iptables-legacy` 根据当时还活着的 Endpoints 补回 ClusterIP DNAT（含 kube-dns UDP/TCP 53），网关双端点时固定先走 `10.42.0.62`。补回后宿主机访问 Nacos ClusterIP `10.43.97.101:8848` 返回健康，并能列出两台健康 agent 实例。另外仍执行本机 `cni0` FORWARD 放行。
4. 重启后 MySQL 是空库。023 起发证只认集群 MySQL 里的会话和策略，官方探测仍按文件会话准备用户。与 023 / 025 / 026 相同，在库 `jasagent` 写入探测用账号 `stack`、登录会话 `s1` 和 `net.egress` 允许策略。口令占位与产品占位一致，不是登录口令，原文不作为可登录凭据记录。

## 集成测试结果

第一次随 `up-stack.sh` 在 15:09:14（Asia/Shanghai）左右结束时是 `PROBE FAILED`。当时失败项包括 `discovered-instances`（`nacos-query-failed`，ClusterIP 仍指向已删除的 Nacos Pod）、`gvisor-sidecar`，以及 `llm-deepseek-no-ticket`、`llm-xai-no-ticket`、`external-no-ticket-denied`、`ticket-issued`、`external-with-ticket`（发现失败导致探测拿不到 agent Pod 名）。其余当时已起来的项，如 `pods-ready`、各 gVisor 身份、入口和副本检查，已经通过。

补回活端点 DNAT 后，于 15:12:06（Asia/Shanghai）重跑官方 `bash scripts/k8s/probe-egress.sh`。`discovered-instances`、`gvisor-sidecar` 和三项无票转发均已通过，失败项只剩 `ticket-issued`（agentpass 返回 403，`reason=not-logged-in`）和随后的 `external-with-ticket`。原因与 023 / 025 / 026 相同：新库里还没有探测会话和策略，不是 sidecar 把 agentpass 自调用拦住。

写入探测用会话和策略后，于 15:14:26（Asia/Shanghai）再跑同一份官方 `bash scripts/k8s/probe-egress.sh`，脚本退出码 0，打印 `PROBE PASSED`。共 25 项 `PASS`，没有 `FAIL`。结果包括：

- `PASS discovered-instances`
- `PASS pods-ready`
- `PASS runtime-class`
- `PASS gvisor-discovered-agents`
- `PASS gvisor-gateway`
- `PASS gvisor-agentpass`
- `PASS gvisor-sidecar`
- `PASS gvisor-nacos`
- `PASS gateway-identity`
- `PASS agentpass-identity`
- `PASS gateway-discovered-agents`
- `PASS mysql-discovered-agents`
- `PASS redis-discovered-agents`
- `PASS agent-direct-external-blocked`
- `PASS llm-deepseek-no-ticket`
- `PASS llm-xai-no-ticket`
- `PASS external-no-ticket-denied`
- `PASS ticket-issued`
- `PASS external-with-ticket`
- `PASS ingress-nginx-runtime`
- `PASS ingress-only-gateway`（`jasagent-gateway:18721`）
- `PASS forwarded-trusted-ingress-only`（`trusted=10.42.0.61/32`）
- `PASS gateway-multi-replica-web-origin`（`replicas=2 ready=2 origin=http://jasagent-web.jasagent.svc.cluster.local:18722`）
- `PASS jaeger-clusterip-not-nodeport`（`type=ClusterIP`，没有 nodePort）
- `PASS jaeger-not-on-ingress`（后端仍是 `jasagent-gateway:18721`）

`ticket-issued` 和 `external-with-ticket` 均通过，说明 sidecar 访问 agentpass 没有被本轮拦住。探测脚本相对仓库没有再改。

## 规格第 13 到第 16 条

| 条 | 结论 | 说明 |
| --- | --- | --- |
| 13. 官方 `scripts/k8s/probe-egress.sh` 整体为 `PROBE PASSED`。018–027 的检查范围没有被缩小，也没有跳过既有项，探测脚本没有被改。`ticket-issued` 和 `external-with-ticket` 仍须通过，证明 sidecar 访问 agentpass 没有被本轮拦住 | 通过 | 第三次官方探测 15:14:26（Asia/Shanghai）退出码 0，打印 `PROBE PASSED`，25 项全部 `PASS`。脚本 sha256 `b83fe0b9…`，未改未缩小。`ticket-issued` 与 `external-with-ticket` 通过 |
| 14. 部署只更换 agent Pod 里的 sidecar 镜像再跑官方探测，不改 YAML 规格。Ingress 仍只转到 `jasagent-gateway:18721`。不另暴露 sidecar、agentpass、web、Nacos、MySQL、Redis、agent 或监控 | 通过 | `deploy/k8s` 规格未改，镜像标签仍是 `jasagent-sidecar:0.1.0`，agent Pod 中运行镜像为 `sha256:6e5b7ff4dd929959277851b0e86c202ded9f3045494107560cec7d76ab74cb1c`。Ingress 仍只转到 `jasagent-gateway:18721` |
| 15. 本轮不恢复 Funnel，不把公网入口、历史主机名、宿主机 NodePort 或任何新主机名写成可用。不合并 [#3](https://github.com/xuhang113/JaSAgent/pull/3) | 通过 | 未执行 `tailscale up` / `login` / `funnel` / `serve`。公网入口、历史主机名和宿主机 NodePort 均未写成可用。未合并 #3，也未合并 #23 |
| 16. `requirements/028-sidecar-untrusted-dest-response-headers/deploy.md` 写有环境地址、命令和集成测试结果。清单若有必要变动，由部署开 PR 提交，而不是直接推 master。验收环境是部署的云电脑，不再依赖 Hang 的 Mac | 通过 | 即本文件。YAML 无需变动，本 PR 只含本记录，不直接推 master。验收在部署的云电脑完成，未改 Hang 的 Mac |

通过。环境地址见上文。本条把官方探测命令和集成测试结果写进独立的部署 PR，不直接推 master，不合并 #23，也不动 #3。
