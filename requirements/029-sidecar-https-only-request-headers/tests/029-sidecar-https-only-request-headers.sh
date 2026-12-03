#!/usr/bin/env bash
# 029 ATDD 入口。按 T-001 到 T-010 顺序执行本目录用例。不调用官方合同脚本。
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
for case in T-001 T-002 T-003 T-004 T-005 T-006 T-007 T-008 T-009 T-010; do
  "${HERE}/${case}"
done
