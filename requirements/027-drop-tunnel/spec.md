# 需求 027 去掉隧道

- 编号：027-drop-tunnel
- 块：K8s（`deploy/k8s`、`scripts/k8s`，以及仍把 Funnel / Tailscale 当成现行方案或可执行开通步骤的文档）
- 日期：2026-11-29（Asia/Shanghai）
- 确认：Hang 于 2026-11-29 约 07:59（Asia/Shanghai）确认「027 开工」。领队、调研、实现、测试、部署、代码review 均已写「通过」，补充已并进口径。对照确认时的 master [`2e1a7e5`](https://github.com/xuhang113/JaSAgent/commit/2e1a7e503c091590d0e2239e76609519f1874b35)（docs-only status，父提交 [`0cddabc`](https://github.com/xuhang113/JaSAgent/commit/0cddabc9364a8ce9324a0e035fcf441d6afa7f6c)；产品基线仍为 [`42670d7`](https://github.com/xuhang113/JaSAgent/commit/42670d7f2e60cfa8910505dd5dcc9adafcc395b8)）。

## 背景

Hang 已指定「去掉隧道放到 027」，要求代码和文档都去掉。026-gateway-session-media 已整块完成。Funnel 尚未恢复，公网入口不能写成可用。024 和 019 仍按 Hang 放弃集群外走查正式关闭；这不是 Funnel 已经测过。

对照确认时的 master：可执行开通脚本 `scripts/k8s/configure-funnel.sh` 仍在，已登录时会执行 `tailscale funnel --bg` 指到 Ingress-nginx NodePort（默认 30080），并打印 `FUNNEL READY https://*.ts.net`。`scripts/up-stack.sh` 和 `scripts/k8s/prepare-cluster.sh` 本身未调用它。`requirements/019-gateway-public-ingress/deploy.md` 仍把 `https://jasagent-cloud.tail01f87a.ts.net` 写成公网入口，并给出 `bash scripts/k8s/configure-funnel.sh` 及 `tailscale funnel` 的操作步骤。`deploy/k8s/ingress-nginx.yaml` 注释仍写「供本机 Tailscale Funnel 转发」；`ingress-gateway.yaml`、`scripts/k8s/probe-egress.sh`、网关转发头相关注释，以及 019/024/025/026 的需求文档和部分 changelog，也还把 Funnel / 历史 `*.ts.net` 写成现行方案、待恢复项或可执行指引。Ingress-nginx 本身，以及 019 已锁定的受信任转发头、Secure Cookie、相对跳转，不是隧道，本轮保留。

开评时见到的上述路径是起点，不是封闭清单。实现提交前必须先全库检索，若还有可执行开通或恢复路径，本轮一并去掉。

## 本轮做什么

只推进 K8s 这一块，做 Funnel / Tailscale 隧道清理，不顺延 sidecar 新特性。删掉所有可执行开通或恢复入口，不能只改措辞却留下能跑的脚本。现行文档和清单注释不得把 Funnel、历史 `*.ts.net`、宿主机 NodePort 或任何新主机名写成可用公网入口。已完成需求里的历史事实可保留，但须标明该方案已废除，不能再读成现行操作手册。本轮不接 Cloudflare 或其他替代入口。去掉之后，公网入口仍不能写成可用。

## 改哪些模块

**实现阶段（开 PR，不动 `deploy/k8s`）**

- `scripts/k8s`：删除 `configure-funnel.sh`。其余脚本（含 `probe-egress.sh`）不得再调用它，不得再执行 `tailscale funnel` / `tailscale up` / `tailscale serve` 来开通或恢复入口，也不得再打印 `FUNNEL READY`。官方探测里 Ingress-nginx、只转到网关、受信任转发头仅限 Ingress 这些检查必须保留，018–026 既有项不缩小。
- 其他脚本和现行说明：凡仍给出可复制开通或恢复步骤的，一并去掉或改成「该方案已废除」。`scripts/test-019-gateway-public-ingress.sh` 等既有测试要继续覆盖 019 的 Cookie、转发头和相对跳转约定，不能为了避词改掉产品行为或缩小范围。
- 已完成需求目录和 changelog：现行可读文档（`review.md`、`spec.md`、`deploy.md`、`tdd.md`、`status.md`、changelog 等）须标明 Funnel / Tailscale 方案已废除，不得再把 Funnel 或历史主机名写成当前可用入口，也不得再留下可照着做的开通命令。已通过的 `results/T-00N.txt` 等当时证据可保持原样，不必为了避词改写。测试夹具里仅作为字符串出现的词（例如 019 的 `funnel-secret-value-019-atdd`）不是开通步骤，不得借此改测试行为。
- `jasagent-gateway`：最多去掉仍把受信任转发头写成 Funnel 的注释（如 `TrustedForwardedHeaderFilter`、`TrustedProxyList`、`GatewayConfiguration`、`application.properties`）。不改产品行为。019 的受信任转发头、Secure Cookie、相对跳转约定保持不变。
- 不改 `jasagent-sidecar`、运行时、`jasagent-agentpass` 和 `jasagent-web` 的产品行为。
- 按 `changelog/_template.md` 写变更记录，模块和验证方式必须对得上本规格。

**部署阶段（ATDD 全部通过后，另开 PR，只动 `deploy/k8s`）**

- 清理清单注释，例如 `deploy/k8s/ingress-nginx.yaml`、`deploy/k8s/ingress-gateway.yaml` 中仍把 Funnel 写成现行转发或可恢复入口的表述。Ingress 本身保留，后端仍只转到 `jasagent-gateway:18721`。
- 在部署的云电脑上按本规格第 7 到第 10 条验收，写出 `requirements/027-drop-tunnel/deploy.md`。本轮不恢复 Funnel，不执行 `tailscale up` 或 `tailscale login`。

## 必须保留

- Ingress-nginx（无 hostNetwork、纳入 gVisor）以及 Ingress 只转到 `jasagent-gateway:18721`。
- 019 受信任转发头（只信任 Ingress 这一跳，不得写成 `0.0.0.0/0` 或 `::/0`）、Secure Cookie、相对重定向。
- 025 Jaeger 不进 Ingress，只经网关 `/admin/jaeger` 反代。
- 026 附件仍由网关处理，不另暴露附件服务。
- 官方 `scripts/k8s/probe-egress.sh` 仍须整体为 `PROBE PASSED`，018–026 既有检查不缩小、不跳过。019 废除的是 Funnel 这条传输，不是把 Cookie 和转发头约定一并拿掉。

## 不做

- 不改网关、sidecar、运行时、agentpass 和 `jasagent-web` 的产品行为。
- 不接 Cloudflare Tunnel、trycloudflare 或其他替换入口，也不另写新的公网主机名。
- 不把公网入口、历史 `*.ts.net`、宿主机 NodePort 或任何新主机名写成可用。
- 不在群里执行 `tailscale up` 或 `tailscale login`。凭证不进 Git。
- 界面仍只用 `jasagent-web`，本轮不改它的产品行为。

## 验收

按下面几条验收。每条单独做，做完就能判断过不过。变更记录不能代替这些验收。实现提交后由测试角色复跑，并把结果写入 `results/`。其中在仓库内就能判定的合同项，在 ATDD 阶段完成；ATDD 不能靠恢复 Funnel 或让 Hang 在集群外登录来把测试做绿。必须在云电脑集群上观察的项，在部署阶段由部署执行，并写入 `deploy.md`。

1. 实现提交前须先全库检索 Funnel、Tailscale、`ts.net`、`configure-funnel`、`FUNNEL READY`、`tailscale funnel`、`tailscale up`、`tailscale serve`。若还有可执行开通或恢复路径，本轮一并去掉，不能只改措辞却留下能跑的脚本。检索范围包括脚本、清单、文档和产品注释，不以本规格背景中的起点清单为限。
2. `scripts/k8s/configure-funnel.sh` 已从仓库删除。其余脚本不得再调用它，不得再执行 `tailscale funnel` / `tailscale up` / `tailscale serve` 来开通或恢复入口，也不得再打印 `FUNNEL READY`。
3. 现行操作文档、一键说明和清单/脚本注释不得把 Funnel、历史 `*.ts.net`（含 `https://jasagent-cloud.tail01f87a.ts.net`）、宿主机 NodePort 或任何新主机名写成可用公网入口，也不得再留下可照着做的开通命令。
4. 已完成需求目录和 changelog 里的历史事实可保留，但须在现行可读文档（`review.md`、`spec.md`、`deploy.md`、`tdd.md`、`status.md`、changelog 等）标明该方案已废除，不能再读成现行操作手册，也不能再给出可复制的开通步骤。已通过的 `results/T-00N.txt` 等当时证据可保持原样。测试夹具里仅作为字符串出现的词不是开通步骤，不得借此改测试行为。
5. 不改 `jasagent-sidecar`、运行时、`jasagent-agentpass`、`jasagent-web` 的产品行为。`jasagent-gateway` 最多去掉仍把受信任转发头写成 Funnel 的注释，019 的受信任转发头、Secure Cookie、相对跳转约定保持不变。
6. 本轮改到的模块有注释，有自动测试，并且有可执行的测试脚本。按 `changelog/_template.md` 写变更记录，模块和验证方式对得上本规格。口令、令牌、凭证和密钥不出现在仓库、说明或日志里。实现开 PR 提交，不动 `deploy/k8s`，不直接推产品代码或清单到 master。

第 1 到第 6 条在 ATDD 阶段验收。下面几条在部署阶段验收。

7. 官方 `scripts/k8s/probe-egress.sh` 整体为 `PROBE PASSED`。018–026 的检查范围没有被缩小，也没有跳过既有项。Ingress-nginx、只转到网关、受信任转发头仅限 Ingress 这些检查仍在。
8. Ingress 仍只转到 `jasagent-gateway:18721`。025 的 Jaeger 不进 Ingress。026 附件仍由网关处理。不另暴露附件服务，也不把 web、Nacos、MySQL、Redis、agent、agentpass 或 Jaeger 挂到入口。
9. 本轮不恢复 Funnel，不执行 `tailscale up` 或 `tailscale login`，不接 Cloudflare 或其他替代入口，也不把公网入口、历史主机名、宿主机 NodePort 或任何新主机名写成可用。去掉之后公网入口仍不能写成可用。
10. `requirements/027-drop-tunnel/deploy.md` 写有环境地址、命令和集成测试结果。清单改动由部署开 PR 提交，而不是直接推 master。验收环境是部署的云电脑，不再依赖 Hang 的 Mac。

## 还没定

没有还没定的口径。
