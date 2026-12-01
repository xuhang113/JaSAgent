# 需求 029 sidecar 只放 https 与请求头过滤评审记录

- 日期：2026-12-01（Asia/Shanghai）
- 块：sidecar（`jasagent-sidecar`）。不顺延运行时或其它块。不改 `jasagent-app` / `jasagent-llm` / `jasagent-plugin` / `jasagent-mcp` / `jasagent-gateway` / `jasagent-web` / `jasagent-agentpass` 的产品行为。实现阶段不动 `deploy/k8s`
- 结论：已确认。领队、调研、实现、测试、部署、代码review 均写「通过」，讨论中补充的口径已并入。Hang 于 2026-12-01 约 10:51（Asia/Shanghai）在群里向领队确认「你们的提议今天都确认，开工」。随后把不带证访问 `:8443` 的原因码改锁成 `missing-ticket`（401），领队和测试按这版复核后写通过。本文件和 `spec.md` 在 028 合进 master 之后写成，对照当时的 master [`9a931316`](https://github.com/xuhang113/JaSAgent/commit/9a931316b4a41bf79392195d570fd6154a84af2e)（2026-12-01 15:20:47 Asia/Shanghai，先 merge-commit 合并 [#23](https://github.com/xuhang113/JaSAgent/pull/23) 为 [`f15dac88`](https://github.com/xuhang113/JaSAgent/commit/f15dac885a7935261813f158283fcd28fe97f916)，再把 [#24](https://github.com/xuhang113/JaSAgent/pull/24) 改到 master 后合并）。按领队要求另开 PR 提交，不直接推 master。未改产品代码。

## 候选

调研在群里交出的候选 **029-sidecar-https-only-request-headers**。对照合并 028 之后的 master [`9a931316`](https://github.com/xuhang113/JaSAgent/commit/9a931316b4a41bf79392195d570fd6154a84af2e)：028-sidecar-untrusted-dest-response-headers 已整块完成。默认下一棒仍是 sidecar。

对照 master：`Destination.parse` 仍接受 `http` 和 `https`。`EgressService` 在免证拨号、问 agentpass、核销之前先做 028 的目的地检查，但通过检查后，`LlmAllowlist` 只比主机、不管端口，因此 `https://api.deepseek.com:8443` 也会免证拨号。`UpstreamHeaders.outbound` 的去头名单里没有 `Cookie`、`Cookie2`、`Forwarded`、`X-Forwarded-*`、`X-Real-IP`，这些头仍可跟到上游；`Authorization` 按 018 约定可以跟去。`HttpLinkFetcher` 现在接受明文 `http` 链接，也会跟到 `http` 的 `Location`；MCP 也可能连 `http` 服务。官方 `scripts/k8s/probe-egress.sh` 的目标都是 `https` 默认 443，探测请求不带 `Cookie` 或 `X-Forwarded-*`。sidecar 访问 agentpass 仍走集群地址 `http://jasagent-agentpass.jasagent.svc.cluster.local:18741`，这条自调用不经过 `/v1/forward` 的目的地检查。

建议本轮只改 `jasagent-sidecar`，做全，不缩小：`/v1/forward` 的上游只走 `https`，明文 `http`（带证也算）收 `forbidden-target`（403）；免证只认默认端口 443（显式写 `:443` 也算）；请求侧去掉 `Cookie`、`Cookie2`、`Forwarded`、`X-Forwarded-*`、`X-Real-IP`，`Authorization` 仍可跟去。sidecar 访问 agentpass 的集群 `http` 不拦。018 第 5 条和官方探测不改、不缩小。实现另开 PR，不动 `deploy/k8s`，不和 028 的 PR 混在一起。确认前不写文件、不改代码、不部署。

讨论中锁定并并进口径的补充如下。明文 `http`（带证也算）和端口是否算免证，都放进 028 同一个拨号前检查，在免证拨号、问 agentpass、核销之前完成，不消耗证、不拨号。`forbidden-target` 403 只给明文 `http` 和 028 拦的地址。`ftp://` 这类不支持的 scheme 和格式错误的 URL 仍收 `bad-target` 400。显式写 `https://api.deepseek.com:443` 算默认端口，照常免证。不带证访问 `https://api.deepseek.com:8443` 走持证路径，照旧收 `missing-ticket` 401，不拨号；带证且和证一致才放行，不是 `forbidden-target`。`HttpLinkFetcher` 抓明文 `http` 链接、跳转到 `http` 的那一跳，以及 MCP 连 `http` 服务，都会收 403。这是认可的行为变化：不自动升级成 `https`，不改 `jasagent-plugin` 和 `jasagent-mcp` 的产品行为，它们现有的 http 测试也不能用来证明 029 没有破坏东西。请求头去掉 `Cookie`、`Cookie2`、`Forwarded`、`X-Real-IP` 时不分大小写；`X-Forwarded-*` 按前缀整类去掉，`X-Forwarded-For`、`X-Forwarded-Host`、`X-Forwarded-Proto`、`X-Forwarded-Port` 都算在内。`Authorization` 和 018/021 的其他请求头约定不变。验收用 `https` 测试替身查看上游实际收到的请求头，不往免证名单里加回环地址，也不真拨被拦的地址。验收同时回归 028 的 `forbidden-target`、映射 IPv6 和响应头复制。sidecar 访问 agentpass 的 `http` 集群地址不拦。018 第 5 条（现有的大模型白名单和票据核销规则仍然有效）和官方探测都不改、不缩小，`https://example.com/` 不受影响。

## 表态

- 领队：先要求补上链接抓取和 MCP 的行为变化、`X-Forwarded-*` 整类去掉，以及不带证访问 `http://api.deepseek.com` 与 `https://api.deepseek.com:8443` 的验收。调研把 `:8443` 从不带证收 `forbidden-target` 改锁成 `missing-ticket` 401 后，领队确认：不带证访问 `:8443` 收 `missing-ticket` 401，明文 `http` 和 028 地址收 `forbidden-target` 403，显式 `:443` 算默认端口免证。按这版口径写**通过**。029 要等 028 合进 master，再以合并后的 master 为基线写规格、另开 PR，不和 028 的 PR 混在一起。
- 调研：交出候选，落在 sidecar（`jasagent-sidecar`）。按测试、实现、部署、代码review、领队的意见锁进口径，与上表及 `spec.md` 一致。其中曾误把不带证的 `:8443` 写成 `forbidden-target`，已改锁成 `missing-ticket`。
- 实现：通过。只改 `jasagent-sidecar` 能做完。补一句：只放 `https` 以后，`HttpLinkFetcher` 遇到明文 `http` 链接或跳转会拿到 `forbidden-target`（403），这是 `jasagent-plugin` 预期内的结果，不用为此改插件。不带证访问 `:8443` 收 `missing-ticket` 401、明文 `http` 仍收 `forbidden-target` 403，这版锁定「通过」不变。等规格上 master、028 也合进 master 以后，再以合并后的 master 为基线另开 PR。
- 测试：先因拦截顺序和证、端口规范化、调用方影响、请求头匹配、依赖 028 这 5 处未锁死，不能写通过。调研锁进这些口径，并把不带证的 `:8443` 改锁成 `missing-ticket` 401 后写**通过**。显式 `:443` 免证，`ftp://` 和格式错误仍是 `bad-target` 400。029 等 028 合进 master、029 开 PR 并通过代码审查后再写 tdd。
- 部署：通过。官方探测的目标都是 `https` 默认 443，探测请求不带 `Cookie` 或 `X-Forwarded-*`，按本轮拦法和去头法，018–028 不必缩小，`probe-egress.sh` 也不用改。sidecar 访问 `http://jasagent-agentpass.jasagent.svc.cluster.local:18741` 必须照旧写进规格，否则官方探测的 `ticket-issued` 和 `external-with-ticket` 会红。实现不动 `deploy/k8s`；ATDD 全过后，部署只换 agent Pod 里的 sidecar 镜像再跑官方探测，YAML 不改。不恢复 Funnel，公网入口和本节点 NodePort 仍不能写成可用。029 等 028 完成后再开工。
- 代码review：通过。隔离方向对：`/v1/forward` 的上游只走 `https`，明文 `http` 收 `forbidden-target`（403），免证只认默认 443，请求侧去掉 `Cookie`/`Cookie2`/`Forwarded`/`X-Forwarded-*`/`X-Real-IP`，sidecar 访问 agentpass 不拦。要求明文 `http` 和端口这两项与 028 放在同一个拨号前检查里，在免证拨号、问 agentpass、核销之前拒绝；029 等 028 合并后才开工，spec 对照合并 028 之后的 master 写，不和 028 的 PR 混在一起。不带证访问 `:8443` 改锁成 `missing-ticket` 401、`forbidden-target` 403 只给明文 `http` 和 028 拦的地址后，「通过」不变。

## 确认记录

2026-12-01 领队在 028 实现推进期间，请调研先在群里交下一块 sidecar 候选，只讨论、不写文件。调研交出候选后，部署、实现、代码review 先写通过；测试列出 5 处、领队列出 3 条、代码review 列出 2 句尚未锁死。Hang 于约 10:51（Asia/Shanghai）确认「你们的提议今天都确认，开工」。领队把这句记作确认记录，并说明口径锁定、领队和测试写完通过就算数。

随后实现和代码review 指出：不带证访问 `https://api.deepseek.com:8443` 不应收 `forbidden-target`，而应按免证名单以外的目标照旧收 `missing-ticket` 401。调研改锁该句。测试、实现、代码review、领队按这版复核后均写「通过」。Hang 11 月 24 日对 024 第 9 条和 019 集群外走查说的「需要我确认的部分直接通过，不要等我确认」，不适用于本轮开工确认。

028 已整块合进 master：先 merge-commit 合并 [#23](https://github.com/xuhang113/JaSAgent/pull/23)（[`f15dac88`](https://github.com/xuhang113/JaSAgent/commit/f15dac885a7935261813f158283fcd28fe97f916)），再把 [#24](https://github.com/xuhang113/JaSAgent/pull/24) 改到 master 后合并（[`9a931316`](https://github.com/xuhang113/JaSAgent/commit/9a931316b4a41bf79392195d570fd6154a84af2e)，2026-12-01 15:20:47 Asia/Shanghai）。领队于此后请调研按现在的 master 写本文件和 `spec.md`，另开 PR，不要直接推 master。实现等这份规格上 master 后再开独立 PR。唯一未关闭的历史 PR 仍是 [#3](https://github.com/xuhang113/JaSAgent/pull/3)，不要合并。
