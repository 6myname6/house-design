#!/usr/bin/env bash
# 云端种子数据刷新：备份 → 导入 → 校验（一次性执行，失败即停）
set -euo pipefail

ROOT=/opt/house-design
cd "$ROOT/deploy"          # docker-compose.yml 在 deploy/ 下，不是在仓库根
mkdir -p backups
rm -f backups/pre-seed-.sql.gz

TS=$(date +%F-%H%M%S)
echo "==> 1/3 备份当前库"
docker compose exec -T mysql sh -c 'mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --databases house_design --single-transaction --routines --triggers' \
  | gzip > "backups/pre-seed-${TS}.sql.gz"
ls -lh "backups/pre-seed-${TS}.sql.gz"

echo "==> 2/3 导入新种子数据"
docker compose exec -T mysql sh -c 'mysql --default-character-set=utf8mb4 -uroot -p"$MYSQL_ROOT_PASSWORD" house_design' < "$ROOT/seed_community.sql"

echo "==> 3/3 校验"
docker compose exec -T mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" house_design -N -B' < "$ROOT/server_check.sql"
