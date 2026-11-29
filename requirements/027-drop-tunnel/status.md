# 027-drop-tunnel 状态

> **已废除（027）**：Funnel / Tailscale 方案已废除。下文若出现 Funnel、Tailscale、历史 `*.ts.net` 或宿主机 NodePort，只是当时记录或本轮清理对象，不是现行公网入口，也不能当作开通或恢复步骤。公网入口仍不能写成可用。019 的受信任转发头、Secure Cookie 和相对跳转仍然有效，废除的只是这条隧道。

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
