# 去掉 Funnel/Tailscale 可执行开通路径

- 日期：2026-11-29（Asia/Shanghai）
- 做了什么：Funnel / Tailscale 方案已废除。删除开通脚本。其余脚本不再调用它，不再执行开通或恢复，也不再打印就绪字样。官方探测脚本只改了一行注释，Ingress-nginx、只转到网关、受信任转发头仅限 Ingress，以及 018–026 既有检查都还在。已完成需求的现行文档和既有变更记录标明该方案已废除，不再把历史主机名、宿主机 NodePort 或新主机名写成可用公网入口，也不再留下可复制的开通命令。网关只去掉仍把受信任转发头写成这条隧道的注释。019 的受信任转发头、Secure Cookie 和相对跳转保持不变。没有改 sidecar、运行时、agentpass 和 jasagent-web 的产品行为，没有改部署清单，也没有接入替代入口。
- 涉及模块：scripts/k8s、scripts/test-027-drop-tunnel.sh、已完成需求目录中的 review.md / spec.md / deploy.md / tdd.md / status.md、既有 changelog、jasagent-gateway 注释（TrustedForwardedHeaderFilter、TrustedProxyList、GatewayConfiguration、application.properties）、changelog/2026-11-29-drop-tunnel.md
- 怎么验证：`bash scripts/test-027-drop-tunnel.sh` 覆盖规格第 1 到第 6 条，包括全库检索、开通脚本已删除、现行文档不再把该方案写成可用入口、历史文档标明已废除、网关只改注释且 019 的 Cookie、转发头和相对跳转合同仍由既有测试覆盖、本变更记录存在。第 7 到第 10 条留给后续只动 deploy/k8s 的部署 PR，本记录不代替那一轮。
