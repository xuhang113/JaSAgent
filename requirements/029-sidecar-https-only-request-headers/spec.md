# 需求 029 sidecar 只放 https 与请求头过滤

- 编号：029-sidecar-https-only-request-headers
- 块：sidecar（`jasagent-sidecar`）
- 日期：2026-12-01（Asia/Shanghai）
- 确认：Hang 于 2026-12-01 约 10:51（Asia/Shanghai）在群里向领队确认「你们的提议今天都确认，开工」。领队、调研、实现、测试、部署、代码review 均已写「通过」，讨论中补充的口径已并入，其中包括把不带证访问 `:8443` 改锁成 `missing-ticket`（401）。对照写成时的 master [`9a931316`](https://github.com/xuhang113/JaSAgent/commit/9a931316b4a41bf79392195d570fd6154a84af2e)（028 已合入：先合并 [#23](https://github.com/xuhang113/JaSAgent/pull/23) 为 [`f15dac88`](https://github.com/xuhang113/JaSAgent/commit/f15dac885a7935261813f158283fcd28fe97f916)，再合并 [#24](https://github.com/xuhang113/JaSAgent/pull/24)）。本规格另开 PR 提交，不直接推 master。

## 背景

028-sidecar-untrusted-dest-response-headers 已整块完成。本轮继续推进 sidecar。Funnel 尚未恢复，公网入口和本节点 NodePort 仍不能写成可用。唯一未关闭的历史 PR 仍是 [#3](https://github.com/xuhang113/JaSAgent/pull/3)，不要合并。

对照合并 028 之后的 master：`jasagent-sidecar` 的 `/v1/forward` 还有两处缺口。

第一，`Destination.parse` 仍接受 `http` 和 `https`。`EgressService` 已在免证拨号、问 agentpass、核销之前做 028 的目的地检查，但通过检查后，`LlmAllowlist` 只比主机、不管端口。因此明文 `http://api.deepseek.com` 仍可能进入后续路径，`https://api.deepseek.com:8443` 也会按免证主机直接拨号。

第二，`UpstreamHeaders.outbound` 按逐跳名单去掉连接相关头和 `x-jasagent-*`，但 `Cookie`、`Cookie2`、`Forwarded`、`X-Forwarded-*`、`X-Real-IP` 仍可跟到上游。`Authorization` 按 018 约定可以跟去，大模型调用需要它。

`jasagent-plugin` 的 `HttpLinkFetcher` 现在接受明文 `http` 链接，也会跟到 `http` 的 `Location`；`jasagent-mcp` 也可能连 `http` 服务。本轮改完后，这些经 sidecar 发出的明文 `http` 请求会收 `forbidden-target`（403）。这是认可的行为变化，不必为本轮去改这两个模块的产品行为。

## 本轮做什么

只推进 sidecar 这一块，让 `/v1/forward` 的上游只走 `https`，并在请求侧去掉会泄露客户端位置或会话的头。不顺延运行时或其它块。明文 `http`（带证也算）和端口是否算免证，都放进 028 同一个拨号前检查，在免证拨号、问 agentpass、核销之前完成，不消耗证、不拨号。仍然不跟随重定向、不整包缓冲、不占 Tomcat 平台工作线程。018 第 5 条仍然有效：大模型白名单和票据核销规则保持，只是免证收窄到 `https` 默认端口 443。官方探测不改、不缩小。本轮不做飞书、GitHub、网页检索的真实客户端。

## 改哪些模块

**实现阶段（开 PR，只改 `jasagent-sidecar`，不动 `deploy/k8s`，不和已合并的 028 PR 混在一起）**

- `/v1/forward` 要拨的上游只接受 `https`。明文 `http`（包括带证的 `http` 目标）在免证判断、agentpass verify 和 redeem 之前就收 `forbidden-target` 403，不消耗证，也不拨号。这项检查与 028 的目的地检查放在同一个拨号前检查里。
- `ftp://` 这类不支持的 scheme，以及格式不对、带了用户信息的 URL，仍收 `bad-target` 400，不能改成 `forbidden-target`。`forbidden-target` 403 只给明文 `http` 和 028 拦的那些地址。
- 免证只认 `https` 且是默认端口 443。显式写 `https://api.deepseek.com:443` 算默认端口，照常免证；`api.x.ai` 以及 `JASAGENT_LLM_ALLOWLIST` 里的额外主机同样只在 `https` 默认 443 时免证。判断不能只比主机、不管端口。
- 不带证访问 `https://api.deepseek.com:8443`（以及其它免证名单主机上的非默认端口 `https`）走持证路径，照旧收 `missing-ticket` 401，不拨号。带证且和证一致才放行。这一条不是 `forbidden-target`。
- 请求侧在现有逐跳名单和 `x-jasagent-*` 之外，再去掉 `Cookie`、`Cookie2`、`Forwarded`、`X-Real-IP`，比较时不分大小写。`X-Forwarded-*` 按前缀整类去掉，至少包括 `X-Forwarded-For`、`X-Forwarded-Host`、`X-Forwarded-Proto`、`X-Forwarded-Port`。`Authorization` 和 018、021 里其他请求头约定不变，仍可跟去上游。
- 请求头验收用 `https` 测试替身查看上游实际收到的请求头，不要求真实拨号。不得把回环或内网地址加入免证名单来测头，也不真拨被拦的地址。
- 这条「只放 `https`」只作用于 `/v1/forward` 要拨的上游。sidecar 自己访问 agentpass 必须照旧，包括集群里的 `http://jasagent-agentpass.jasagent.svc.cluster.local:18741`，不能被本轮的明文 `http` 规则拦住。
- `HttpLinkFetcher` 抓明文 `http` 链接、跳转到 `http` 的那一跳，以及 MCP 连 `http` 服务，都会经 sidecar 收到 `forbidden-target`（403）。这是认可的行为变化：不自动升级成 `https`，不改 `jasagent-plugin` 和 `jasagent-mcp` 的产品行为。它们现有的 http 测试不能用来证明 029 没有破坏东西。
- 028 的目的地拦截、`forbidden-target`、IPv4 映射 IPv6、只连已检查地址、响应头复制、不跟随重定向，本轮都要保持，并在验收里回归。
- 仍然不整包缓冲，等待 agentpass、上游或抄写响应时不占 Tomcat 平台工作线程。
- 不改 `jasagent-app`、`jasagent-llm`、`jasagent-plugin`、`jasagent-mcp`、`jasagent-gateway`、`jasagent-web`、`jasagent-agentpass` 的产品行为。
- 按 `changelog/_template.md` 写变更记录，模块和验证方式必须对得上本规格。本轮改到的类、常量、方法都要有注释。票据、口令和密钥不写进仓库、日志、异常或响应。实现以本规格上 master 之后的 master 为基线另开 PR，不直接推产品代码到 master。

**部署阶段（ATDD 全部通过后，另开 PR）**

- 实现和测试提交不得修改 `deploy/k8s`。ATDD 全部通过后，由部署更换 agent Pod 里的 sidecar 镜像，再跑官方探测。YAML 规格不改（端口、环境变量、NetworkPolicy 等约定不变）。
- 在部署的云电脑上按本规格第 11 到第 14 条验收，写出 `requirements/029-sidecar-https-only-request-headers/deploy.md`。本轮不恢复 Funnel。

## 必须保留

- 018：离开集群的 HTTP 仍经 sidecar `/v1/forward` 流式转发；Nacos（含 gRPC 9848）、MySQL、Redis、网关和本集群服务不经 sidecar；`api.deepseek.com` 和 `api.x.ai` 在 `https` 默认端口 443 上免证转发；其它主机先校验再核销再拨号；不跟随重定向；每 Pod sidecar、回环约定仍然有效。018 第 5 条（现有的大模型白名单和票据核销规则仍然有效）不缩小。
- 021：`/v1/forward` 在等待 agentpass、上游或抄写流式响应期间，不得占用 Tomcat 平台工作线程。生产清单不得把线程上限永久改低。
- 028：拨号前按主机字面量和解析后地址拒绝不受信任目的地；`forbidden-target` 用 403；IPv4 映射的 IPv6 按嵌入的 IPv4 归类并进入目的地检查；连接只打已经查过的地址；响应头按已锁名单抄回；sidecar 访问 agentpass 不拦。
- 019 受信任转发头、Secure Cookie、相对跳转，以及 Ingress 仍只转到 `jasagent-gateway:18721`。
- 官方 `scripts/k8s/probe-egress.sh` 仍须整体为 `PROBE PASSED`，018–028 既有项不缩小、不跳过，探测脚本不改。探测用的 `https://example.com/` 不受影响。

## 不做

- 不改 `jasagent-app`、`jasagent-llm`、`jasagent-plugin`、`jasagent-mcp`、`jasagent-gateway`、`jasagent-web`、`jasagent-agentpass` 的产品行为。
- 本轮不做飞书、GitHub、网页检索的真实客户端，那是插件块。
- 不改 `deploy/k8s` 的 YAML 规格，不改官方探测脚本。
- 不恢复 Funnel，不把公网入口、历史 `*.ts.net`、宿主机 NodePort 或任何新主机名写成可用。
- 不合并 [#3](https://github.com/xuhang113/JaSAgent/pull/3)。
- 界面仍只用 `jasagent-web`，本轮不改它。

## 验收

按下面几条验收。每条单独做，做完就能判断过不过。变更记录不能代替这些验收。实现提交后由测试角色复跑，并把结果写入 `results/`。其中在仓库内就能判定的合同项，在 ATDD 阶段完成；必须在云电脑集群上观察的项，在部署阶段由部署执行，并写入 `deploy.md`。

1. 明文 `http`（包括带证的 `http` 目标）的拒绝原因码是 `forbidden-target`，HTTP 状态是 403，不拨号，也不问 agentpass、不核销、不消耗证。`ftp://` 这类不支持的 scheme，以及格式不对或带了用户信息的 URL，仍是 `bad-target`，状态仍是 400。两条不得混用。`forbidden-target` 403 只给明文 `http` 和 028 拦的地址。
2. 明文 `http` 和端口是否算免证，都放进 028 同一个拨号前检查，在免证拨号、问 agentpass、核销之前完成。带证的明文 `http` 也不能进入核销或拨号。
3. 显式写 `https://api.deepseek.com:443` 算默认端口，照常免证，不去问 agentpass、不核销出示的证。`api.x.ai` 以及额外免证主机同样只在 `https` 默认 443 时免证。
4. 不带证访问 `https://api.deepseek.com:8443`（以及其它免证名单主机上的非默认端口 `https`）走持证路径，照旧收 `missing-ticket` 401，不拨号。带证且和证一致才放行。这一条不得收成 `forbidden-target`。
5. 请求侧去掉 `Cookie`、`Cookie2`、`Forwarded`、`X-Real-IP` 时不分大小写；`X-Forwarded-*` 按前缀整类去掉，至少包括 `For`、`Host`、`Proto`、`Port`。`Authorization` 和 018、021 的其他请求头约定不变。验收须用 `https` 测试替身看到上游实际收到的请求头：上述头不在，`Authorization` 仍在。不得把回环或内网地址加入免证名单来测头，也不真拨被拦的地址。
6. 第 1 到第 4 条的拦截只作用于 `/v1/forward` 要拨的上游。sidecar 访问 agentpass（集群里是 `http://jasagent-agentpass.jasagent.svc.cluster.local:18741`）照旧，不能被拦住。
7. 028 的 `forbidden-target`、IPv4 映射 IPv6 进入目的地检查并收 403、只连已检查地址、以及响应头复制，本轮回归仍然成立。sidecar 仍然不跟随重定向，不整包缓冲，等待和抄写时不占 Tomcat 平台工作线程。
8. 018 第 5 条仍然成立：大模型白名单和票据核销规则有效。具体到本轮，`https://api.deepseek.com` 与 `https://api.x.ai` 在默认 443 上不带证也转发，并且不去问 agentpass、不核销出示的证。官方探测不改、不缩小，探测用的 `https://example.com/` 不受影响。
9. `HttpLinkFetcher` 抓明文 `http` 或跳转到 `http`，以及 MCP 连 `http` 服务，经 sidecar 都会收 `forbidden-target`（403）。这是认可的行为变化，不自动升级成 `https`。实现不改 `jasagent-plugin` / `jasagent-mcp` 的产品行为，也不得拿这两个模块现有的 http 测试来证明 029 没有破坏东西。
10. 实现改动只覆盖 `jasagent-sidecar` 以及对应测试和脚本，不改 `jasagent-app` / `jasagent-llm` / `jasagent-plugin` / `jasagent-mcp` / `jasagent-gateway` / `jasagent-web` / `jasagent-agentpass` 的产品行为，不改运行时执行模型。实现和测试提交不修改 `deploy/k8s` 下的清单文件。本轮改到的模块有注释，有自动测试，并且有可执行的测试脚本。按 `changelog/_template.md` 写变更记录，模块和验证方式对得上本规格。口令、令牌、票据和密钥不出现在仓库、说明或日志里。实现开 PR 提交，不直接推产品代码到 master，也不和 028 的已合并提交混在同一个产品 PR 里。

第 1 到第 10 条在 ATDD 阶段验收。下面几条在部署阶段验收。

11. 官方 `scripts/k8s/probe-egress.sh` 整体为 `PROBE PASSED`。018–028 的检查范围没有被缩小，也没有跳过既有项，探测脚本没有被改。`ticket-issued` 和 `external-with-ticket` 仍须通过，证明 sidecar 访问 agentpass 没有被本轮拦住。
12. 部署只更换 agent Pod 里的 sidecar 镜像再跑官方探测，不改 YAML 规格。Ingress 仍只转到 `jasagent-gateway:18721`。不另暴露 sidecar、agentpass、web、Nacos、MySQL、Redis、agent 或监控。
13. 本轮不恢复 Funnel，不把公网入口、历史主机名、宿主机 NodePort 或任何新主机名写成可用。不合并 [#3](https://github.com/xuhang113/JaSAgent/pull/3)。
14. `requirements/029-sidecar-https-only-request-headers/deploy.md` 写有环境地址、命令和集成测试结果。清单若有必要变动，由部署开 PR 提交，而不是直接推 master。验收环境是部署的云电脑，不再依赖 Hang 的 Mac。

## 还没定

没有还没定的口径。
