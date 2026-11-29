# 当时记录：集群恢复后曾开启公网 Funnel（方案已废除）

> **已废除（027）**：Funnel / Tailscale 方案已废除。下文若出现 Funnel、Tailscale、历史 `*.ts.net` 或宿主机 NodePort，只是当时记录，不是现行公网入口，也不能当作开通或恢复步骤。公网入口仍不能写成可用。019 的受信任转发头、Secure Cookie 和相对跳转仍然有效，废除的只是这条隧道。

- 日期：2026-11-18（Asia/Shanghai）
- 做了什么：云电脑集群状态再次被抹后，按 11-17 的恢复路径重新拉起 Docker、gVisor、k3s 与官方一键栈。当时曾把入口指到 Ingress。Funnel / Tailscale 方案已废除，开通脚本已删除，不再留下可执行步骤。历史主机名不是现行入口。凭证不进仓库。
- 涉及模块：当时的开通脚本（027 已删除）、requirements/019-gateway-public-ingress/deploy.md
- 怎么验证：当时官方 `bash scripts/k8s/probe-egress.sh`（08:39:39 Asia/Shanghai，`PROBE PASSED`）和 015 风格 I-001 至 I-016（08:41:42，`016 IT PASSED`）。Funnel / Tailscale 方案已废除，历史主机名和宿主机 NodePort 都不是现行入口，不再按公网边缘复验。详见 `requirements/019-gateway-public-ingress/deploy.md`。
