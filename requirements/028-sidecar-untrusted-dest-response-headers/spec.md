# 需求 028 sidecar 不受信任目的地与响应头

- 编号：028-sidecar-untrusted-dest-response-headers
- 块：sidecar（`jasagent-sidecar`）
- 日期：2026-12-01（Asia/Shanghai）
- 确认：Hang 于 2026-12-01 约 09:03（Asia/Shanghai）在群里向领队确认「继续推进」。领队、调研、实现、测试、部署、代码review 均已写「通过」，讨论中补充的口径已并入。对照确认时的 master [`1a17f37`](https://github.com/xuhang113/JaSAgent/commit/1a17f374350ad4a5ee9684203de40bf03be322b0)（docs-only status，父提交 [`43272797`](https://github.com/xuhang113/JaSAgent/commit/43272797ba4de9dc4f417a519f5fab9e2eccb5c9)；产品/部署基线仍为 [`966adf86`](https://github.com/xuhang113/JaSAgent/commit/966adf86f202be82c208610508c55b302dccb48f)）。

## 背景

027-drop-tunnel 已整块完成。026 是网关棒，027 是 Hang 指定的去掉隧道（K8s，不是 sidecar），本轮推进 sidecar。Funnel 尚未恢复，公网入口和本节点 NodePort 仍不能写成可用。唯一未关闭的 PR 仍是 [#3](https://github.com/xuhang113/JaSAgent/pull/3)，不要合并。

对照确认时的 master：`jasagent-sidecar` 的 `/v1/forward` 有两处缺口。

第一，`Destination.parse` 只认 http/https 和主机字形，接受 `127.0.0.1`、私网 IPv4、`169.254.169.254`、`localhost`、`*.svc` 和 `jasagent-mysql` 这类集群名。`EgressService` 命中大模型免证名单就直接拨号，其它主机先问 agentpass、核销成功再拨，都不看解析后的地址，也没有把连接钉在已经查过的地址上。018 约定 Nacos、MySQL、Redis、网关和本集群服务不经 sidecar，但这是 agent 侧 `EgressRoute` 的分类，sidecar 自己没有拦住。同 Pod 里谁都能打回环 `18761`。`deploy/k8s/networkpolicy.yaml` 写明本机 k3s 缺 `IP_SET`、NetworkPolicy 不会真正执行，而且策略还允许 agent Pod 出站到集群内 MySQL、Redis、Nacos、agentpass。

第二，`JdkUpstreamClient` 只取出 `content-type`，`UpstreamResponse` 和 `EgressController` 回给调用方的也只有状态和 `Content-Type`，其它上游响应头都丢了。`jasagent-plugin` 的 `HttpLinkFetcher` 要读 `Location` 才能按跳再走 sidecar，`jasagent-mcp` 的 `HttpMcpSession` 要读 `Mcp-Session-Id` 才能把会话延续下去。这两处调用方已经按「能读到响应头」来写，不必为本轮去改它们的产品行为。

## 本轮做什么

只推进 sidecar 这一块，做不受信任目的地拦截，并把安全的上游响应头抄回调用方。不顺延运行时或其它块。有证或在免证名单里也要按地址拒绝，解析出的每个地址都要再查，只对通过检查的地址连接。仍然不跟随重定向、不整包缓冲、不占 Tomcat 平台工作线程。018 对 `api.deepseek.com` / `api.x.ai` 的免证转发不变。官方探测不改、不缩小。本轮不做飞书、GitHub、网页检索的真实客户端。

## 改哪些模块

**实现阶段（开 PR，只改 `jasagent-sidecar`，不动 `deploy/k8s`）**

- `/v1/forward` 要拨的上游：在免证拨号、问 agentpass、核销之前，检查主机字面量和解析出的每个地址。命中不受信任目的地时拒绝，不拨号，也不问 agentpass、不核销。新原因码是 `forbidden-target`，HTTP 状态 403。不复用 `bad-target`；`bad-target` 仍是 400，只表示地址不是可用的 http 或 https 绝对地址，或带了用户信息。
- 拦截按解析后的地址，不另列云元数据主机名。禁止范围是：回环、未指定地址、链路本地、RFC1918、CGNAT `100.64.0.0/10`、ULA、组播。`169.254.169.254` 落在链路本地里。`localhost` 这类名字按解析后的地址拒绝，不能只挡字面 `127.0.0.1`。解析失败也拒绝，不拨号，原因码同样是 `forbidden-target`。
- IPv4 映射的 IPv6 按其中的 IPv4 归类：`::ffff:127.0.0.1` 当回环，`::ffff:10.0.0.1` 当 RFC1918，其它映射地址同样按嵌入的 IPv4 判断，不因是 IPv6 字面量就放过。这类字面量要能进到目的地检查，收成 `forbidden-target`（403），不能在主机解析阶段直接收成 `bad-target`。
- 集群名写死这 12 个：`jasagent-mysql`、`jasagent-redis`、`jasagent-gateway`、`jasagent-nacos`、`nacos`、`jasagent-agentpass`、`jasagent-web`、`jasagent-rag`、`jasagent-sidecar`、`jasagent-otel-collector`、`jasagent-prometheus`、`jasagent-grafana`。另加后缀 `.svc` 和 `.cluster.local`。主机对得上这些名字或后缀时，按 `forbidden-target` 拒绝。sidecar 不读 agent 进程的 `JASAGENT_JDBC_URL`、`JASAGENT_REDIS_HOST`、`JASAGENT_NACOS_SERVER_ADDR` 等配置主机，也不在运行时去读 `jasagent-llm`。
- 连接只打已经查过并且通过检查的地址，不能再让 `HttpClient` 按 URI 解析一次。验收要能构造一次解析同时返回允许地址和禁止地址，证明禁止地址没有被连接。
- 这条拦截只作用于 `/v1/forward` 要拨的上游。sidecar 自己访问 agentpass 必须照旧，包括集群里的 `http://jasagent-agentpass.jasagent.svc.cluster.local:18741`，不能被上面的集群名或 `.svc` / `.cluster.local` 规则拦住。
- 把上游响应头原样抄回调用方。按请求侧 `UpstreamHeaders` 已有的逐跳名单去掉 `Connection`、`Keep-Alive`、`Proxy-Authenticate`、`Proxy-Authorization`、`Proxy-Connection`、`TE`、`Trailer`、`Transfer-Encoding`、`Upgrade`、`Host`、`Content-Length`、`Expect`，再去掉 `Set-Cookie` 和 `x-jasagent-*`。其余头原样抄回，至少包括 `Location`、`Mcp-Session-Id`、`MCP-Protocol-Version`、`ETag`、`Link`。值里有 CR/LF 的头丢掉。仍然不跟随重定向，不整包缓冲，等待 agentpass、上游或抄写响应时不占 Tomcat 平台工作线程。请求侧 018、021 的约定不变。
- 抄头验收用 `https://example.com/` 这类不会被拦的公网主机，可用测试替身，不要求真实拨号。不得把回环或内网地址加入免证名单来测头。现有用 `JASAGENT_LLM_ALLOWLIST=127.0.0.1`、上游也放在 `127.0.0.1` 的测法，按本轮第 1 条会被拒绝，必须改掉。
- 不改 `jasagent-app`、`jasagent-llm`、`jasagent-plugin`、`jasagent-mcp`、`jasagent-gateway`、`jasagent-web`、`jasagent-agentpass` 的产品行为。
- 按 `changelog/_template.md` 写变更记录，模块和验证方式必须对得上本规格。本轮改到的类、常量、方法都要有注释。票据、口令和密钥不写进仓库、日志、异常或响应。

**部署阶段（ATDD 全部通过后，另开 PR）**

- 实现和测试提交不得修改 `deploy/k8s`。ATDD 全部通过后，由部署更换 agent Pod 里的 sidecar 镜像，再跑官方探测。YAML 规格不改（端口、环境变量、NetworkPolicy 等约定不变）。
- 在部署的云电脑上按本规格第 13 到第 16 条验收，写出 `requirements/028-sidecar-untrusted-dest-response-headers/deploy.md`。本轮不恢复 Funnel。

## 必须保留

- 018：离开集群的 HTTP 仍经 sidecar `/v1/forward` 流式转发；Nacos（含 gRPC 9848）、MySQL、Redis、网关和本集群服务不经 sidecar；`api.deepseek.com` 和 `api.x.ai` 免证转发；其它主机先校验再核销再拨号；不跟随重定向；每 Pod sidecar、回环约定仍然有效。
- 021：`/v1/forward` 在等待 agentpass、上游或抄写流式响应期间，不得占用 Tomcat 平台工作线程。生产清单不得把线程上限永久改低。
- 019 受信任转发头、Secure Cookie、相对跳转，以及 Ingress 仍只转到 `jasagent-gateway:18721`。
- 官方 `scripts/k8s/probe-egress.sh` 仍须整体为 `PROBE PASSED`，018–027 既有项不缩小、不跳过，探测脚本不改。

## 不做

- 不改 `jasagent-app`、`jasagent-llm`、`jasagent-plugin`、`jasagent-mcp`、`jasagent-gateway`、`jasagent-web`、`jasagent-agentpass` 的产品行为。
- 本轮不做飞书、GitHub、网页检索的真实客户端，那是插件块。
- 不改 `deploy/k8s` 的 YAML 规格，不改官方探测脚本。
- 不恢复 Funnel，不把公网入口、历史 `*.ts.net`、宿主机 NodePort 或任何新主机名写成可用。
- 不合并 [#3](https://github.com/xuhang113/JaSAgent/pull/3)。
- 界面仍只用 `jasagent-web`，本轮不改它。

## 验收

按下面几条验收。每条单独做，做完就能判断过不过。变更记录不能代替这些验收。实现提交后由测试角色复跑，并把结果写入 `results/`。其中在仓库内就能判定的合同项，在 ATDD 阶段完成；必须在云电脑集群上观察的项，在部署阶段由部署执行，并写入 `deploy.md`。

1. 不受信任目的地的拒绝原因码是 `forbidden-target`，HTTP 状态是 403。地址写错或带了用户信息时仍是 `bad-target`，状态仍是 400，两条不得混用。
2. 主机字面量和解析出的每个地址，都要在免证拨号、问 agentpass、核销之前检查。目标落入回环、未指定地址、链路本地、RFC1918、`100.64.0.0/10`、ULA 或组播时，即使带有效证或写在 `JASAGENT_LLM_ALLOWLIST` 里，也以 `forbidden-target` 拒绝，不拨号，也不问 agentpass、不核销。不另列云元数据主机名；`169.254.169.254` 按链路本地拒绝。
3. `localhost` 这类名字按解析后的地址拒绝，不能只挡字面 `127.0.0.1`。解析失败也以 `forbidden-target` 拒绝，不拨号。
4. IPv4 映射的 IPv6 按其中的 IPv4 归类。`::ffff:127.0.0.1` 当回环，`::ffff:10.0.0.1` 当 RFC1918，其它映射地址同样按嵌入的 IPv4 判断，不因是 IPv6 字面量就放过。这类字面量必须进入目的地检查，响应为 `forbidden-target` 和 403，不能在主机解析阶段直接收成 `bad-target`。
5. 主机为 `jasagent-mysql`、`jasagent-redis`、`jasagent-gateway`、`jasagent-nacos`、`nacos`、`jasagent-agentpass`、`jasagent-web`、`jasagent-rag`、`jasagent-sidecar`、`jasagent-otel-collector`、`jasagent-prometheus`、`jasagent-grafana`，或带 `.svc` / `.cluster.local` 后缀时，以 `forbidden-target` 拒绝，不拨号，也不问 agentpass。sidecar 不读 agent 的 `JASAGENT_JDBC_URL` 等配置，也不在运行时去读 `jasagent-llm`。
6. 连接只打已经查过并且通过检查的地址，不能再让 `HttpClient` 按 URI 解析一次。验收须能构造一次解析同时返回允许地址和禁止地址，证明禁止地址没有被连接。只测字面量 IP 不够。
7. 第 2 到第 5 条的拦截只作用于 `/v1/forward` 要拨的上游。sidecar 访问 agentpass（集群里是 `http://jasagent-agentpass.jasagent.svc.cluster.local:18741`）照旧，不能被拦住。
8. 转发成功时，上游响应头按请求侧 `UpstreamHeaders` 已有名单去掉 `Connection`、`Keep-Alive`、`Proxy-Authenticate`、`Proxy-Authorization`、`Proxy-Connection`、`TE`、`Trailer`、`Transfer-Encoding`、`Upgrade`、`Host`、`Content-Length`、`Expect`，再去掉 `Set-Cookie` 和 `x-jasagent-*`，其余原样抄回调用方。至少 `Location`、`Mcp-Session-Id`、`MCP-Protocol-Version`、`ETag`、`Link` 要在。值里有 CR/LF 的头丢掉。sidecar 仍然不跟随重定向，不整包缓冲，等待和抄写时不占 Tomcat 平台工作线程。
9. 第 8 条的抄头验收用 `https://example.com/` 这类不会被拦的公网主机（可用测试替身，不真实拨号）。不得把回环或内网地址加入免证名单来测头。
10. 018 对 `api.deepseek.com` 和 `api.x.ai` 的免证转发仍然成立：不带证也转发，并且不去问 agentpass、不核销出示的证。请求侧 018、021 的其它约定保持不变。
11. 实现改动只覆盖 `jasagent-sidecar` 以及对应测试和脚本，不改 `jasagent-app` / `jasagent-llm` / `jasagent-plugin` / `jasagent-mcp` / `jasagent-gateway` / `jasagent-web` / `jasagent-agentpass` 的产品行为，不改运行时执行模型。
12. 实现和测试提交不修改 `deploy/k8s` 下的清单文件。本轮改到的模块有注释，有自动测试，并且有可执行的测试脚本。按 `changelog/_template.md` 写变更记录，模块和验证方式对得上本规格。口令、令牌、票据和密钥不出现在仓库、说明或日志里。实现开 PR 提交，不直接推产品代码到 master。

第 1 到第 12 条在 ATDD 阶段验收。下面几条在部署阶段验收。

13. 官方 `scripts/k8s/probe-egress.sh` 整体为 `PROBE PASSED`。018–027 的检查范围没有被缩小，也没有跳过既有项，探测脚本没有被改。`ticket-issued` 和 `external-with-ticket` 仍须通过，证明 sidecar 访问 agentpass 没有被本轮拦住。
14. 部署只更换 agent Pod 里的 sidecar 镜像再跑官方探测，不改 YAML 规格。Ingress 仍只转到 `jasagent-gateway:18721`。不另暴露 sidecar、agentpass、web、Nacos、MySQL、Redis、agent 或监控。
15. 本轮不恢复 Funnel，不把公网入口、历史主机名、宿主机 NodePort 或任何新主机名写成可用。不合并 [#3](https://github.com/xuhang113/JaSAgent/pull/3)。
16. `requirements/028-sidecar-untrusted-dest-response-headers/deploy.md` 写有环境地址、命令和集成测试结果。清单若有必要变动，由部署开 PR 提交，而不是直接推 master。验收环境是部署的云电脑，不再依赖 Hang 的 Mac。

## 还没定

没有还没定的口径。
