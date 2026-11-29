# 部署清单把账号和会话指到已有 MySQL

> **已废除（027）**：Funnel / Tailscale 方案已废除。下文若出现 Funnel、Tailscale、历史 `*.ts.net` 或宿主机 NodePort，只是当时记录，不是现行公网入口，也不能当作开通或恢复步骤。公网入口仍不能写成可用。019 的受信任转发头、Secure Cookie 和相对跳转仍然有效，废除的只是这条隧道。

- 日期：2026-11-18（Asia/Shanghai）
- 做了什么：核对 020 的网关实现。账号表 `jasagent_account`、登录会话表 `jasagent_login_session` 和聊天会话表 `agent_session` 与粘性表共用 `jasagent.gateway.affinity.jdbc-url`、用户名和口令文件。`deploy/k8s/gateway.yaml` 已从 Secret `jasagent-mysql` 注入 JDBC 地址和用户名，本轮补上 `JASAGENT_GATEWAY_AFFINITY_PASSWORD_FILE`，并写明网关 `home` 的 emptyDir 不是这些数据的权威存储。agent 的 `JASAGENT_JDBC_*` 继续用同一份 `jdbc-url`。MySQL 仍是栈里已有的那一个，数据目录类型不变。公网路径、网关单副本、`JASAGENT_GATEWAY_WEB_ORIGIN` 和只信任 Ingress 的转发名单都没有改。官方探测脚本没有删检查。没有把口令、令牌或 Cookie 写入仓库。
- 涉及模块：deploy/k8s/gateway.yaml、deploy/k8s/agent.yaml、deploy/k8s/mysql.yaml、deploy/k8s/secret.yaml、requirements/020-c-end-tenant-im/deploy.md
- 怎么验证：本轮没有在云代理上部署，也没有跑官方探测。计划在部署云电脑上执行 `bash scripts/k8s/prepare-cluster.sh`、`bash scripts/up-stack.sh`，再跑 `bash scripts/k8s/probe-egress.sh`。Funnel / Tailscale 方案已废除，不再执行开通脚本，也不把历史主机名当成注册登录入口。规格第 14 到第 16 条的集群结果以当时的 deploy.md 为准，公网入口仍不能写成可用。
