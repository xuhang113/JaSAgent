# 需求 028 sidecar 不受信任目的地与响应头评审记录

- 日期：2026-12-01（Asia/Shanghai）
- 块：sidecar（`jasagent-sidecar`）。不顺延运行时或其它块。不改 `jasagent-app` / `jasagent-llm` / `jasagent-plugin` / `jasagent-mcp` / `jasagent-gateway` / `jasagent-web` / `jasagent-agentpass` 的产品行为。实现阶段不动 `deploy/k8s`
- 结论：已确认。领队、调研、实现、测试、部署、代码review 均写「通过」，讨论中补充的口径已并入。Hang 于 2026-12-01 约 09:03（Asia/Shanghai）在群里向领队确认「继续推进」。本文件和 `spec.md` 在确认之后写成。对照确认时的 master [`1a17f37`](https://github.com/xuhang113/JaSAgent/commit/1a17f374350ad4a5ee9684203de40bf03be322b0)（2026-12-01 07:26:49 Asia/Shanghai 的 docs-only status，父提交 [`43272797`](https://github.com/xuhang113/JaSAgent/commit/43272797ba4de9dc4f417a519f5fab9e2eccb5c9)；产品/部署基线仍为 [`966adf86`](https://github.com/xuhang113/JaSAgent/commit/966adf86f202be82c208610508c55b302dccb48f)），未改产品代码。

## 候选

调研在群里交出的候选 **028-sidecar-untrusted-dest-response-headers**。对照当时的 `master`（开评核对时产品/部署基线 [`966adf86`](https://github.com/xuhang113/JaSAgent/commit/966adf86f202be82c208610508c55b302dccb48f)，2026-11-30 开评 status 为 [`43272797`](https://github.com/xuhang113/JaSAgent/commit/43272797ba4de9dc4f417a519f5fab9e2eccb5c9)，2026-12-01 开评后再记为 [`1a17f37`](https://github.com/xuhang113/JaSAgent/commit/1a17f374350ad4a5ee9684203de40bf03be322b0)）：027-drop-tunnel 已整块完成。026 是网关棒，027 是 Hang 指定的去掉隧道（K8s，不是 sidecar），默认下一棒是 sidecar。

对照 master：`Destination.parse` 只认 http/https 和主机字形，接受 `127.0.0.1`、`10.x`、`169.254.169.254`、`*.svc` 和 `jasagent-mysql` 这类集群名。`EgressService` 命中 `JASAGENT_LLM_ALLOWLIST` 就直接拨号，其它主机先校验再核销再拨，解析后不再按地址检查，也没有解析后钉住已查过的地址。`JdkUpstreamClient` / `UpstreamResponse` / `EgressController` 回给调用方的只有状态和 `Content-Type`，其它上游响应头都丢了。`HttpLinkFetcher` 要读 `Location` 才能按跳再走 sidecar，`HttpMcpSession` 要读 `Mcp-Session-Id` 才能把会话延续下去；这两处调用方已经按「能读到响应头」来写。agent 侧 `EgressRoute` 会把回环和集群主机当成直连，正常路径不会送到 sidecar，但同 Pod 里谁都能打回环 `18761`。`networkpolicy.yaml` 写明本机 k3s 缺 `IP_SET`、NetworkPolicy 不会真正执行，而且策略还允许 agent Pod 出站到集群内 MySQL、Redis、Nacos、agentpass。

建议本轮只改 `jasagent-sidecar`，做全，不缩小：拨号前拒绝不受信任目的地（有证或在免证名单里也一样，解析出的每个地址都要再查，只对通过检查的地址连接）；把安全的上游响应头抄回调用方；仍然不跟随重定向、不整包缓冲、不占 Tomcat 平台工作线程。018 对 `api.deepseek.com` / `api.x.ai` 的免证转发不变。官方探测不改、不缩小。实现开 PR，不动 `deploy/k8s`。本轮不做飞书、GitHub、网页检索的真实客户端。确认前不写文件、不改代码、不部署。

讨论中锁定并并进口径的补充如下。新原因码是 `forbidden-target`，HTTP 状态 403，不复用 `bad-target`（仍是 400，只表示地址写错或带了用户信息）。拦截按解析后的地址，不另列云元数据主机名：回环、未指定地址、链路本地、RFC1918、`100.64.0.0/10`、ULA、组播；`169.254.169.254` 落在链路本地里。`localhost` 按解析后的地址拒绝。解析失败也拒绝，不拨号。IPv4 映射的 IPv6 按其中的 IPv4 归类，`::ffff:127.0.0.1` 当回环，`::ffff:10.0.0.1` 当 RFC1918，其它映射地址同样按嵌入的 IPv4 判断，不因是 IPv6 字面量就放过；这类字面量要能进到目的地检查，收成 `forbidden-target`（403），不能在主机解析阶段直接收成 `bad-target`。集群名写死这 12 个：`jasagent-mysql`、`jasagent-redis`、`jasagent-gateway`、`jasagent-nacos`、`nacos`、`jasagent-agentpass`、`jasagent-web`、`jasagent-rag`、`jasagent-sidecar`、`jasagent-otel-collector`、`jasagent-prometheus`、`jasagent-grafana`，再加上 `.svc` / `.cluster.local`。sidecar 不读 agent 的 `JASAGENT_JDBC_URL` 等配置，也不在运行时去读 `jasagent-llm`。主机字面量和解析出的每个地址，都要在免证拨号、问 agentpass、核销之前拒绝。连接只打已经查过的地址。验收要能构造一次解析同时返回允许地址和禁止地址，证明禁止地址没有被连接。这条拦截只作用于 `/v1/forward` 要拨的上游；sidecar 访问 agentpass（集群里是 `http://jasagent-agentpass.jasagent.svc.cluster.local:18741`）照旧，不能拦。响应头按请求侧 `UpstreamHeaders` 已有的逐跳名单去掉 `Connection`、`Keep-Alive`、`Proxy-Authenticate`、`Proxy-Authorization`、`Proxy-Connection`、`TE`、`Trailer`、`Transfer-Encoding`、`Upgrade`、`Host`、`Content-Length`、`Expect`，再去掉 `Set-Cookie` 和 `x-jasagent-*`，其余原样抄回，至少包括 `Location`、`Mcp-Session-Id`、`MCP-Protocol-Version`、`ETag`、`Link`；值里有 CR/LF 的头丢掉。抄头验收用 `https://example.com/` 这类不会被拦的公网主机（可用测试替身，不真实拨号），不得把回环加进免证名单来测头。

## 表态

- 领队：通过。对照 master `43272797`，两处缺口都在，锁进后的口径对得上，包括 `forbidden-target` 用 403、拨号前按解析后地址拒绝、sidecar 访问 agentpass 不拦，以及 IPv4 映射的 IPv6 按嵌入的 IPv4 归类。请 Hang 确认是否按已锁定口径开工。2026-12-01 每日开评不开新评，继续等待该确认。
- 调研：交出候选，落在 sidecar（`jasagent-sidecar`）。按测试、实现、部署、代码review 的意见锁进口径，与上表及 `spec.md` 一致。
- 实现：通过。两处缺口都在，第 2 条只改 `jasagent-sidecar` 就能对上调用方已有的响应头读取，不必改 `jasagent-llm` / `jasagent-plugin` / `jasagent-mcp` 的产品行为。请把拒绝顺序写死：主机字面量和解析出的每个地址，都要在免证拨号、问 agentpass、核销之前拒绝；连接只准打到已经查过的地址。新原因码不要复用 `bad-target`，状态不要落成 400。IPv4 映射的 IPv6 按嵌入的 IPv4 归类也同意；这类字面量要能进到目的地检查，按回环或 RFC1918 等收成 `forbidden-target`（403），不能在主机解析阶段直接收成 `bad-target`。实现开 PR，不动 `deploy/k8s`。
- 测试：先因拒绝码、云元数据清单、集群服务名、解析可观察性和抄头/回环验收未锁死，不能写通过。调研锁进这些口径（含 sidecar 访问 agentpass 不拦）后写通过。IPv4 映射的 IPv6 按嵌入的 IPv4 归类这句也通过；验收可以测 `::ffff:127.0.0.1` 当回环、`::ffff:10.0.0.1` 当 RFC1918。
- 部署：通过。官方探测的 `/v1/forward` 目标是 `api.deepseek.com`、`api.x.ai` 和默认的 `https://example.com/`，都不是要拦的那类地址，按本轮拦法 018–027 不必缩小，`probe-egress.sh` 也不用改。目的地拦截只作用于 `/v1/forward` 要拨的上游；sidecar 访问 `http://jasagent-agentpass.jasagent.svc.cluster.local:18741` 必须照旧，否则官方探测的 `ticket-issued` 和 `external-with-ticket` 会红。实现不动 `deploy/k8s`；ATDD 全过后，部署只换 agent Pod 里的 sidecar 镜像再跑官方探测，YAML 不改。IPv4 映射的 IPv6 这句也通过，不影响官方探测，也不改 sidecar 访问 agentpass 的例外。不恢复 Funnel，公网入口和本节点 NodePort 仍不能写成可用。
- 代码review：通过。`forbidden-target` 用 403，解析后的地址在免证拨号、问证、核销之前拒绝，`/v1/forward` 仍要拦那 12 个集群名和 `.svc` / `.cluster.local`，例外只限 sidecar 自己访问 agentpass，抄头去掉 `Set-Cookie` 和 `x-jasagent-*`、不跟随重定向，这些都对得上。请补一句：IPv4 映射的 IPv6 按其中的 IPv4 归类，不要因为是 IPv6 字面量就放过。该句锁进后「通过」不变。

## 确认记录

2026-11-30 领队开评 sidecar。调研交出候选后，测试列出尚未锁死的验收口径，当时不能写通过。调研随后把拒绝码、网段、集群名、解析可观察性、抄头验收、agentpass 例外和检查顺序锁进候选；测试、实现、部署据此改写或确认「通过」。代码review 写通过，并要求补上 IPv4 映射的 IPv6 归类；调研锁进该句后，测试、部署、实现、代码review、领队的「通过」均保持。实现并补充：映射字面量须进入目的地检查，收成 `forbidden-target`（403），不能在主机解析阶段收成 `bad-target`。该句已并进口径。

领队于 2026-12-01 约 01:04（Asia/Shanghai）在群里请 Hang 确认是否开工，约 07:30 再次列出已锁定口径并请确认。当天每日开评结论已写入 [`1a17f37`](https://github.com/xuhang113/JaSAgent/commit/1a17f374350ad4a5ee9684203de40bf03be322b0)：027 已整块完成，今天不开新评，028 待 Hang 确认。Hang 于 2026-12-01 约 09:03（Asia/Shanghai）在群里向领队确认「继续推进」。按已锁定口径开工 028。Hang 11 月 24 日对 024 第 9 条和 019 集群外走查说的「需要我确认的部分直接通过，不要等我确认」，不适用于本轮开工确认。唯一未关闭的 PR 仍是 [#3](https://github.com/xuhang113/JaSAgent/pull/3)，不要合并。
