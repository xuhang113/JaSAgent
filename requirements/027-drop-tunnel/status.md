# 027-drop-tunnel 状态

> **已废除（027）**：Funnel / Tailscale 方案已废除。下文若出现 Funnel、Tailscale、历史 `*.ts.net` 或宿主机 NodePort，只是当时记录或本轮清理对象，不是现行公网入口，也不能当作开通或恢复步骤。公网入口仍不能写成可用。019 的受信任转发头、Secure Cookie 和相对跳转仍然有效，废除的只是这条隧道。

## 2026-12-01（Asia/Shanghai）

- 日期：2026-12-01（Asia/Shanghai）
- 开评结论：今天不开评。下一棒 `028-sidecar-untrusted-dest-response-headers` 已全员通过，仍待 Hang 确认是否开工。

### 上一件完成情况

上一件 `027-drop-tunnel`（去掉 Funnel / Tailscale 可执行开通路径和现行入口表述；块为 K8s，不是 sidecar）仍然整块完成，测试通过。今日开评再次独立核对了仓库中的 `review.md`、`spec.md`、`tdd.md`、`results/`、`deploy.md` 和 changelog，同时核对 GitHub、领队父对话与 JaSAgent 群检索索引。

- `review.md`、`spec.md` 仍记录 Hang 于 2026-11-29 约 07:59（Asia/Shanghai）确认「027 开工」，随后写入并合入 [`be273566e932019edce4ec44d35393e318a89c72`](https://github.com/xuhang113/JaSAgent/commit/be273566e932019edce4ec44d35393e318a89c72)。
- 实现与 ATDD 随 [PR #21](https://github.com/xuhang113/JaSAgent/pull/21) 合入 [`1c747d76924fb0c2ce4d119865e58e26c6d74888`](https://github.com/xuhang113/JaSAgent/commit/1c747d76924fb0c2ce4d119865e58e26c6d74888)；部署随 [PR #22](https://github.com/xuhang113/JaSAgent/pull/22) 合入 [`966adf86f202be82c208610508c55b302dccb48f`](https://github.com/xuhang113/JaSAgent/commit/966adf86f202be82c208610508c55b302dccb48f)。今日复核 `results/T-001.txt` 至 `results/T-006.txt` 全部为「通过」，对应规格第 1 到第 6 条；`deploy.md` 记录规格第 7 到第 10 条通过；合入后官方探测于 2026-11-29 21:18:01–21:18:07（Asia/Shanghai）在 master `966adf8` 上为 `PROBE PASSED`、退出码 0。变更记录见 [`changelog/2026-11-29-drop-tunnel.md`](https://github.com/xuhang113/JaSAgent/blob/master/changelog/2026-11-29-drop-tunnel.md)。master 上 `scripts/k8s/configure-funnel.sh` 仍不存在（今日核对 HTTP 404）。
- 产品与部署基线仍是 [`966adf86f202be82c208610508c55b302dccb48f`](https://github.com/xuhang113/JaSAgent/commit/966adf86f202be82c208610508c55b302dccb48f)。其后唯一的 master 提交是 2026-11-30 07:21:50（Asia/Shanghai）的 docs-only status.md [`43272797ba4de9dc4f417a519f5fab9e2eccb5c9`](https://github.com/xuhang113/JaSAgent/commit/43272797ba4de9dc4f417a519f5fab9e2eccb5c9)（父提交 `966adf86`，作者 xuhang113，只改本文件）。今日开评核对时（2026-12-01 约 07:25 Asia/Shanghai），master 仍为 `43272797`。没有 `requirements/028` 目录或 028 分支，也没有新的产品或部署 Pull Request。唯一未关闭的 PR 仍是无关的 [#3](https://github.com/xuhang113/JaSAgent/pull/3)，不要合并。
- 本轮未恢复 Funnel，公网入口和本节点 NodePort 仍不能写成可用。非阻塞残余仍记为事实，不挡 027 关闭：云电脑内核缺少 `xt_statistic`，kube-proxy 的 `iptables-restore` 仍可能在网关双副本时再次丢失 ClusterIP/NodePort DNAT。
- 2026-11-30 每日开评已按顺序开评 sidecar（`jasagent-sidecar`）。调研在群里提交候选 `028-sidecar-untrusted-dest-response-headers`，先不写文件。2026-11-30 20:39:10（Asia/Shanghai）调研在群里锁定口径（检索索引 seq 885）；部署、测试、实现随后写「通过」（seq 887、888、891）。代码review 于 20:41:06 仍表示还不能写「通过」（seq 894）。其后群检索索引未再收入新帖，但领队父对话记录了 2026-12-01 约 01:00–01:04（Asia/Shanghai）的后续群回合：代码review 在 IPv4 映射 IPv6 须按嵌入的 IPv4 归类这一句补进候选后写「通过」；调研把该句锁进候选；测试、实现、部署维持「通过」；领队对照 master `43272797` 后亦写「通过」，并于约 01:04 在群里请 Hang 确认是否开工 028。
- 今日核对群检索索引：`topped_through_seq` 为 894，与索引内最大序号一致；索引库最近一次写入为 2026-12-01 01:01:26（Asia/Shanghai）。索引里最新帖停在 2026-11-30 20:41:06 代码review 表示还不能写「通过」（seq 894）。该条之后的锁定补充、全员「通过」和向 Hang 确认开工的正文出现在领队父对话里，未出现在索引里。其他会话在 01:01 仍有索引写入，故不把索引完整等同于群里一定没有 894 之后的帖，但索引与领队父对话在 01:04 的确认请求之后均未见 Hang 的确认回复。领队 1:1 检索索引最新仍是 2026-11-30 07:24:57 的每日开评（seq 51）；其后没有新的用户回复。Hang 在群索引里最后一条可见用户消息仍是 2026-11-30 20:36:49 询问测评框架（seq 884），不是开工确认。

### 今天没有开评的原因

027 已整块完成且测试通过，但下一棒 `028-sidecar-untrusted-dest-response-headers` 已在昨天开评，并在 2026-12-01 约 01:04 前取得领队、调研、实现、测试、部署、代码review 全部「通过」，还在等 Hang 确认是否开工。一轮只推进一块，所以今天没有另开新评，也没有让调研再交候选。确认前不写 `spec.md`，不改 Git 上或 Hang 的 Mac 上的代码，不部署。

已锁定口径不变：本轮做 sidecar（`jasagent-sidecar`）对不受信任目的地和响应头的拦截，不顺延运行时或其它块。新原因码是 `forbidden-target`，HTTP 状态 403，不复用 `bad-target`（仍是 400，只表示地址写错或带了用户信息）。拦截按解析后的地址，不另列云元数据主机名：回环、未指定地址、链路本地、RFC1918、`100.64.0.0/10`、ULA、组播；`169.254.169.254` 落在链路本地里。`localhost` 按解析后的地址拒绝。解析失败也拒绝，不拨号。IPv4 映射的 IPv6 按其中的 IPv4 归类，`::ffff:127.0.0.1` 当回环，`::ffff:10.0.0.1` 当 RFC1918，其它映射地址同样按嵌入的 IPv4 判断，不因是 IPv6 字面量就放过。集群名写死这 12 个：`jasagent-mysql`、`jasagent-redis`、`jasagent-gateway`、`jasagent-nacos`、`nacos`、`jasagent-agentpass`、`jasagent-web`、`jasagent-rag`、`jasagent-sidecar`、`jasagent-otel-collector`、`jasagent-prometheus`、`jasagent-grafana`，再加上 `.svc` / `.cluster.local`。sidecar 不读 agent 的 `JASAGENT_JDBC_URL` 等配置，也不在运行时去读 `jasagent-llm`。主机字面量和解析出的每个地址，都要在免证拨号、问 agentpass、核销之前拒绝。连接只打已经查过的地址，不能再让 HttpClient 按 URI 解析一次。验收要能构造一次解析同时返回允许地址和禁止地址，证明禁止地址没有被连接。这条拦截只作用于 `/v1/forward` 要拨的上游；sidecar 访问 agentpass（集群里是 `http://jasagent-agentpass.jasagent.svc.cluster.local:18741`）照旧，不能拦。响应头按请求侧 `UpstreamHeaders` 已有的逐跳名单去掉 Connection、Keep-Alive、Proxy-Authenticate、Proxy-Authorization、Proxy-Connection、TE、Trailer、Transfer-Encoding、Upgrade、Host、Content-Length、Expect，再去掉 Set-Cookie 和 `x-jasagent-*`，其余原样抄回，至少包括 Location、Mcp-Session-Id、MCP-Protocol-Version、ETag、Link；值里有 CR/LF 的头丢掉；不跟随重定向。抄头验收用 `https://example.com/` 这类不会被拦的公网主机（可用测试替身，不真实拨号），不得把回环加进免证名单来测头。018 对 `api.deepseek.com` / `api.x.ai` 的免证转发不变。官方探测不改、不缩小，实现先开 PR，不动 `deploy/k8s`。界面只用 `jasagent-web`。Funnel 未恢复，公网入口和本节点 NodePort 仍不能写成可用。

Hang 于 2026-11-24 20:54:55 在群里要求：测试通过后由领队负责把代码合到 master。领队已接受为常设合并规则：审查和测试都通过后，由领队用 GitHub merge commit 合入，不 squash，不直接推 master，不再另等 Hang 点头，也不再默认交给部署合并。这不影响本轮确认前不写 spec、不改代码、不部署。Hang 2026-11-24 对 024 第 9 条和 019 集群外走查的那句「需要我确认的部分直接通过，不要等我确认」，不适用于新一轮开工确认。

请 Hang 确认是否按已锁定口径开工 028。

### 今天有没有开评

没有开评。原因见上：027 已完成，028-sidecar-untrusted-dest-response-headers 已全员通过，仍待 Hang 确认是否开工。

## 2026-11-30（Asia/Shanghai）

- 日期：2026-11-30（Asia/Shanghai）
- 开评结论：今天开评。上一件 `027-drop-tunnel` 已整块完成且测试通过。本日评审 sidecar（`jasagent-sidecar`）这一棒。请调研先在群里交一个候选，不写文件，并写明该候选落在哪一块。

### 上一件完成情况

上一件 `027-drop-tunnel`（去掉 Funnel / Tailscale 可执行开通路径和现行入口表述；块为 K8s，不是 sidecar）已整块完成，测试通过。今日开评独立核对了仓库中的 `review.md`、`spec.md`、`tdd.md`、`results/`、`deploy.md` 和 changelog，同时核对 GitHub 与领队父对话。

- Hang 于 2026-11-29 约 07:59（Asia/Shanghai）在群里确认「027 开工」。`review.md`、`spec.md` 随后写入并合入 [`be273566e932019edce4ec44d35393e318a89c72`](https://github.com/xuhang113/JaSAgent/commit/be273566e932019edce4ec44d35393e318a89c72)（2026-11-29 08:06:35 Asia/Shanghai）。
- 实现与 ATDD 随 [PR #21](https://github.com/xuhang113/JaSAgent/pull/21) 用 merge commit 合入 master：[`1c747d76924fb0c2ce4d119865e58e26c6d74888`](https://github.com/xuhang113/JaSAgent/commit/1c747d76924fb0c2ce4d119865e58e26c6d74888)（2026-11-29 20:57:23 Asia/Shanghai），父母提交 [`be273566`](https://github.com/xuhang113/JaSAgent/commit/be273566e932019edce4ec44d35393e318a89c72) 与 [`8823405847baebf5543a43c42c488235785dee85`](https://github.com/xuhang113/JaSAgent/commit/8823405847baebf5543a43c42c488235785dee85)。今日复核 `results/T-001.txt` 至 `results/T-006.txt` 全部为「通过」，对应规格第 1 到第 6 条；没有靠恢复 Funnel 或集群外登录把测试做绿。master 上 `scripts/k8s/configure-funnel.sh` 已不存在。变更记录见 [`changelog/2026-11-29-drop-tunnel.md`](https://github.com/xuhang113/JaSAgent/blob/master/changelog/2026-11-29-drop-tunnel.md)。
- 部署随 [PR #22](https://github.com/xuhang113/JaSAgent/pull/22) 用 merge commit 合入 master：[`966adf86f202be82c208610508c55b302dccb48f`](https://github.com/xuhang113/JaSAgent/commit/966adf86f202be82c208610508c55b302dccb48f)（2026-11-29 21:15:51 Asia/Shanghai），父母提交 [`1c747d76`](https://github.com/xuhang113/JaSAgent/commit/1c747d76924fb0c2ce4d119865e58e26c6d74888) 与 [`8864e1212f1044577cee4d0468c3bc83d00302d4`](https://github.com/xuhang113/JaSAgent/commit/8864e1212f1044577cee4d0468c3bc83d00302d4)，merged_by xuhang113，没有 squash，也没有直接推产品或清单到 master。`deploy.md` 记录规格第 7 到第 10 条通过。官方 `scripts/k8s/probe-egress.sh` 第一次于 21:04:50–21:05:03 为 `PROBE FAILED`（云电脑内核缺少 `xt_statistic`，ClusterIP/NodePort DNAT 丢失，与 026 同类问题）；按 026 同一类宿主机 `iptables-legacy` DNAT 兜底、未改官方脚本、未改成 IPVS 后，第二次于 21:11:20–21:11:26 在头 `f930e2e` 上为 `PROBE PASSED`、退出码 0，018–026 既有项全部 PASS、没有缩小或跳过。
- 合入后，部署于 2026-11-29 21:18:01–21:18:07（Asia/Shanghai）在 master `966adf8` 上再跑官方探测，领队已独立核对：整体 `PROBE PASSED`、退出码 0，列出的 25 项全部 PASS，与 21:11 清单一致，没有缩小、没有跳过；`probe-egress.sh` 相对 master 没有改动；没有再跑 DNAT 兜底（21:11 的宿主机 DNAT 仍在）；没有恢复 Funnel，没有执行 `tailscale up` 或登录，`tailscaled` 未运行，`configure-funnel.sh` 仍不存在。Ingress 仍只转到 `jasagent-gateway:18721`。领队于约 21:48 宣布 027 整块完成。完整日志在部署云电脑 `/tmp/027-probe-egress-master-966adf8.log`。该合入后探测本身不是今日开评重跑的。
- 今日开评核对时（2026-11-30 约 07:16 Asia/Shanghai），master 仍为 [`966adf86f202be82c208610508c55b302dccb48f`](https://github.com/xuhang113/JaSAgent/commit/966adf86f202be82c208610508c55b302dccb48f)。其后没有新的 master 提交，没有 `requirements/028` 目录或新的产品/部署 Pull Request。唯一未关闭的 PR 仍是无关的 [#3](https://github.com/xuhang113/JaSAgent/pull/3)，不要合并。
- 本轮未恢复 Funnel，公网入口和本节点 NodePort 仍不能写成可用。非阻塞残余仍记为事实，不挡 027 关闭：云电脑内核缺少 `xt_statistic`，kube-proxy 的 `iptables-restore` 仍可能在网关双副本时再次丢失 ClusterIP/NodePort DNAT；这是云电脑内核限制，不是 027 清单或探测脚本问题，也没有改成 IPVS。
- 对照领队父对话，群里最近可见回合停在 2026-11-29 约 21:18–21:49（部署回报合入后探测，领队宣布 027 整块完成）。直到本次开评开始，父对话中没有更新的群回合，也未见 Hang 指定 028 或下一轮题目。

### 今天开评的原因

027 已整块完成且测试通过。按顺序一轮只推进一块：网关 → sidecar → 运行时 → agentpass → K8s。026 是网关这一棒，027 是 Hang 指定的「去掉隧道」，落在 K8s，不是 sidecar。默认下一棒是 sidecar（`jasagent-sidecar`），因此今天按该顺序开评。请调研先在群里交一个候选（先在群里交，不写文件），并写明它落在哪一块。前期项目不稳定，本次可以引入重大改动、重构或重要特性，不要因为实现难度或成本缩小范围。等领队、实现、测试、部署、代码review 都写「通过」后，再向 Hang 确认是否开工。确认前不写 `spec.md`，不改 Git 上或 Hang 的 Mac 上的代码，不部署。界面只用 `jasagent-web`。

Hang 于 2026-11-24 20:54:55 在群里要求：测试通过后由领队负责把代码合到 master。领队已接受为常设合并规则：审查和测试都通过后，由领队用 GitHub merge commit 合入，不 squash，不直接推 master，不再另等 Hang 点头，也不再默认交给部署合并。这不影响本轮确认前不写 spec、不改代码、不部署。Hang 2026-11-24 对 024 第 9 条和 019 集群外走查的那句「需要我确认的部分直接通过，不要等我确认」，不适用于新一轮开工确认。

### 今天有没有开评

有开评。原因见上：027-drop-tunnel 已整块完成且测试通过，本日评审 sidecar 这一棒。
