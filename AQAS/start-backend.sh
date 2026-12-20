#!/usr/bin/env bash
# 加载本地 .env 中的敏感配置后启动后端。.env 不进 git，参考 .env.example。
set -euo pipefail
cd "$(dirname "$0")"
if [ ! -f .env ]; then
  echo "错误：缺少 .env 文件。请复制 .env.example 为 .env 并填入真实值。" >&2
  exit 1
fi
set -a
. ./.env
set +a
mvn -DskipTests spring-boot:run