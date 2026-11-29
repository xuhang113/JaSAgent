# 需求 027 去掉隧道评审记录

- 日期：2026-11-29（Asia/Shanghai）
- 块：K8s（`deploy/k8s`、`scripts/k8s`，以及仍把 Funnel / Tailscale 当成现行方案或可执行开通步骤的文档）。不是 sidecar。不改网关、sidecar、运行时、agentpass 和 `jasagent-web` 的产品行为；网关最多去掉仍写成 Funnel 的注释。实现阶段不动 `deploy/k8s`
- 结论：已确认。领队、调研、实现、测试、部署、代码review 均写「通过」，补充已并进口径。Hang 于 2026-11-29 约 07:59（Asia/Shanghai）确认「027 开工」。本文件和 `spec.md` 在确认之后写成。对照确认时的 master [`2e1a7e5`](https://github.com/xuhang113/JaSAgent/commit/2e1a7e503c091590d0e2239e76609519f1874b35)（2026-11-29 07:18 Asia/Shanghai 的 docs-only status，父提交 [`0cddabc`](https://github.com/xuhang113/JaSAgent/commit/0cddabc9364a8ce9324a0e035fcf441d6afa7f6c)；产品基线仍为 [`42670d7`](https://github.com/xuhang113/JaSAgent/commit/42670d7f2e60cfa8910505dd5dcc9adafcc395b8)），未改产品代码。

## 候选

调研在群里交出的候选 **027-drop-tunnel**。对照当时的 `master`（开评核对时产品基线 [`42670d7`](https://github.com/xuhang113/JaSAgent/commit/42670d7f2e60cfa8910505dd5dcc9adafcc395b8)，status 先为 [`0cddabc`](https://github.com/xuhang113/JaSAgent/commit/0cddabc9364a8ce9324a0e035fcf441d6afa7f6c)，2026-11-29 开评后再记为 [`2e1a7e5`](https://github.com/xuhang113/JaSAgent/commit/2e1a7e503c091590d0e2239e76609519f1874b35)）：026 网关棒已整块完成。仓库里仍有可执行开通脚本 [`scripts/k8s/configure-funnel.sh`](https://github.com/xuhang113/JaSAgent/blob/2e1a7e503c091590d0e2239e76609519f1874b35/scripts/k8s/configure-funnel.sh)，已登录时会执行 `tailscale funnel` 并打印 `FUNNEL READY https://*.ts.net`。[`019 deploy.md`](https://github.com/xuhang113/JaSAgent/blob/2e1a7e503c091590d0e2239e76609519f1874b35/requirements/019-gateway-public-ingress/deploy.md) 仍把 `https://jasagent-cloud.tail01f87a.ts.net` 写成公网入口，并给出该脚本的操作步骤；changelog、024 spec，以及 024–026 的 deploy 记录里也还有开通或恢复指引。`up-stack.sh` / `prepare-cluster.sh` 本身未调用它。Ingress-nginx 和 019 的受信任转发头、Secure Cookie、相对跳转是反代约定，不是隧道本身。

建议本轮只推进 K8s 这一块：删掉 `configure-funnel.sh`，去掉所有可执行开通/恢复步骤，现行文档不得再把 Funnel 或历史 `*.ts.net` 写成可用入口。已完成需求里的历史事实可保留，但须标明该方案已废除。不改网关产品行为（最多去掉仍写成 Funnel 的注释），不改 sidecar、运行时、agentpass 和 `jasagent-web`。不接 Cloudflare 或其他替换入口，去掉之后公网入口仍不能写成可用。官方探测须仍为 `PROBE PASSED`，018–026 既有项不缩小。确认前不写文件、不改代码、不部署。

## 表态

- 领队：通过。独立核对当前 master：`configure-funnel.sh` 仍会在已登录时执行 `tailscale funnel` 并打印 `FUNNEL READY`，`up-stack.sh` / `prepare-cluster.sh` 没有调用它；019 的 deploy.md 仍把 `https://jasagent-cloud.tail01f87a.ts.net` 写成公网入口并给出开通步骤。网关、sidecar、agentpass、web 里没有隧道产品逻辑，只是注释和清单说明还把它写成现行方案。本轮只删可执行开通/恢复步骤，以及仍把 Funnel 或历史 `*.ts.net` 写成可用入口的现行表述；已完成需求里的历史事实可保留，但须标明该方案已废除。不改网关产品行为，不接替换入口，去掉之后公网入口仍不能写成可用。官方探测须仍为 `PROBE PASSED`，018–026 既有项不缩小。
- 调研：交出候选，落在 K8s，不是 sidecar。与上表口径一致。
- 实现：通过。删掉 `configure-funnel.sh` 及所有可执行开通/恢复步骤，现行文档不得把 Funnel 或历史 `*.ts.net` 写成可用入口；历史事实可保留，但须标明该方案已废除。不改网关、sidecar、运行时、agentpass 和 `jasagent-web` 的产品行为，不接替换入口，去掉后公网入口仍不能写成可用，官方探测须仍为 `PROBE PASSED`，018–026 既有项不缩小。确认前不写文件、不改代码。
- 测试：通过。ATDD 建议按仓库内可测项验收，部署项另计。须删掉 `configure-funnel.sh`，其余脚本和文档不能再把它或 `tailscale funnel` / `tailscale serve` 写成可执行开通或恢复步骤，也不能再打印 `FUNNEL READY`，或把历史 `*.ts.net` 写成可用入口。已完成需求里的历史事实可保留，但必须标明该方案已废除，且不能再留下可照着做的开通命令；现行清单注释（例如 Ingress-nginx 上仍写「供本机 Tailscale Funnel 转发」）也要改掉。不改网关等产品行为：019 的受信任转发头、Secure Cookie、相对跳转，以及 Ingress 仍只转到 `jasagent-gateway:18721`，都保持。本轮不接替换入口。ATDD 不能靠恢复 Funnel 或让 Hang 在集群外登录来把测试做绿。官方探测须仍为 `PROBE PASSED`，018–026 既有项不缩小。019 废除的是 Funnel 这条传输，不是把 Cookie 和转发头约定一并拿掉。024、019 按 Hang 放弃集群外走查关闭，不代表 Funnel 已测过。
- 部署：通过。删掉 `configure-funnel.sh` 时，所有引用它或仍给出 `tailscale funnel` / `tailscale up` 开通步骤的脚本和文档一并去掉；现行文档不得把 Funnel 或历史 `*.ts.net` 写成可用入口，已完成需求里的历史事实可保留但须标明该方案已废除。Ingress-nginx 和 019/025 的 Cookie、转发头、相对跳转约定保留。不接 Cloudflare 或其他替换入口，去掉之后公网入口仍不能写成可用，宿主机 NodePort 也不能写成公网入口。官方探测须仍为 `PROBE PASSED`，018–026 既有项不缩小。
- 代码review：通过。核对过当前 master 上仍有可执行的 `configure-funnel.sh`，应当删掉。须删掉所有可执行开通/恢复入口，不能只改措辞却留下能跑的脚本。现行文档不得把 Funnel、历史 `*.ts.net`、宿主机 NodePort 或任何新主机名写成可用公网入口；本轮不接 Cloudflare 或其他替代入口。已完成需求里的历史事实可保留，但必须标明该方案已废除，不能再读成现行操作手册。019 受信任转发头、Secure Cookie、相对重定向，以及 Ingress 只转到 `jasagent-gateway:18721`、025 Jaeger 不进 Ingress、026 附件仍由网关处理，这些不是隧道，不能一并拆掉。不改 sidecar、运行时、agentpass 和 `jasagent-web` 的产品行为；网关最多去掉仍写成 Funnel 的注释。SDD 须写明先全库检索 Funnel / Tailscale / `ts.net`，若还有可执行路径，本轮一并去掉。官方探测须仍为 `PROBE PASSED`，018–026 既有项不缩小。

## 确认记录

2026-11-28 所需票已齐，口径按上表锁定。领队于 2026-11-28 约 07:31（Asia/Shanghai）在群里请 Hang 确认是否开工。2026-11-29 每日开评时 master 为 [`2e1a7e5`](https://github.com/xuhang113/JaSAgent/commit/2e1a7e503c091590d0e2239e76609519f1874b35)，当天不开新评，继续等待该确认。Hang 于 2026-11-29 约 07:59（Asia/Shanghai）在群里向领队确认「027 开工」。领队随后按已锁定口径宣布开工，并请调研写本文件和 `spec.md`。Hang 11 月 24 日对 024 第 9 条和 019 集群外走查说的「需要我确认的部分直接通过，不要等我确认」，不适用于本轮开工确认。
