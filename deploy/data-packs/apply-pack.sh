#!/usr/bin/env bash
# 应用一个版本化数据包：校验 manifest 的 sha256/schemaVersion，再通过 mysql 客户端导入。
#
#   bash deploy/data-packs/apply-pack.sh deploy/data-packs/base
#
# 环境变量：DB_HOST / DB_PORT / DB_USERNAME / DB_PASSWORD / DB_NAME（默认与 compose 对齐）。
# 装载前会等 MySQL 就绪；如果 flyway_schema_history 存在，末条版本必须 >= 数据包 schemaVersion，
# 防止把新列写进旧库。空库直接导入（ALLOW_NO_HISTORY=1）只用于基线 SQL 已灌、后端还没启动的场景。
set -euo pipefail

PACK_DIR="${1:?用法: apply-pack.sh <pack-dir>}"
DB_HOST="${DB_HOST:-mysql}"
DB_PORT="${DB_PORT:-3306}"
DB_NAME="${DB_NAME:-fsd_core}"
DB_USERNAME="${DB_USERNAME:-root}"
DB_PASSWORD="${DB_PASSWORD:-root}"

MANIFEST="$PACK_DIR/manifest.json"
[ -f "$MANIFEST" ] || { echo "  [FAIL] 缺少 $MANIFEST" >&2; exit 1; }

json_value() { # 取 manifest 里第一个字符串/数字字段，避免为一行值引入 jq
  grep -o "\"$1\"[[:space:]]*:[[:space:]]*\([^,}]*\)" "$MANIFEST" | head -1 \
    | sed 's/^[^:]*:[[:space:]]*//; s/^"//; s/"$//'
}
PACK="$(json_value pack)"
VERSION="$(json_value version)"
SCHEMA_VERSION="$(json_value schemaVersion)"
FILE="$(json_value file)"
SHA256="$(json_value sha256)"
[ -f "$PACK_DIR/$FILE" ] || { echo "  [FAIL] 缺少数据文件 $PACK_DIR/$FILE" >&2; exit 1; }

echo "  [pack] $PACK v$VERSION (schema V$SCHEMA_VERSION) file=$FILE"
echo "$SHA256  $PACK_DIR/$FILE" | sha256sum -c - >/dev/null \
  || { echo "  [FAIL] $FILE 校验和不匹配：数据包被改过但没有重写 manifest" >&2; exit 1; }

mysql_q() {
  mysql -N -B --default-character-set=utf8mb4 \
    -h "$DB_HOST" -P "$DB_PORT" -u"$DB_USERNAME" -p"$DB_PASSWORD" -D "$DB_NAME" -e "$1"
}

ready=0
for _ in $(seq 1 60); do
  if mysqladmin ping -h "$DB_HOST" -P "$DB_PORT" -u"$DB_USERNAME" -p"$DB_PASSWORD" --silent >/dev/null 2>&1; then
    ready=1; break
  fi
  sleep 2
done
[ "$ready" = 1 ] || { echo "  [FAIL] 等 $DB_HOST:$DB_PORT 就绪超时" >&2; exit 1; }

has_history=$(mysql_q "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='flyway_schema_history'" 2>/dev/null || true)
if [ "${has_history:-0}" = "1" ]; then
  last=$(mysql_q "SELECT version FROM flyway_schema_history WHERE success=1 ORDER BY installed_rank DESC LIMIT 1" 2>/dev/null || true)
  last_num=$(printf '%s' "${last:-0}" | grep -oE '^[0-9]+' || echo 0)
  if [ "${last_num:-0}" -lt "$SCHEMA_VERSION" ]; then
    echo "  [FAIL] flyway 只到 V${last_num:-0}，数据包要求 V$SCHEMA_VERSION" >&2
    exit 1
  fi
  echo "  [ok] flyway 已到 V${last_num}"
elif [ "${ALLOW_NO_HISTORY:-0}" != "1" ]; then
  echo "  [FAIL] 没有 flyway_schema_history：先让后端跑完 Flyway，或显式 ALLOW_NO_HISTORY=1" >&2
  exit 1
else
  echo "  [warn] 没有 flyway_schema_history（ALLOW_NO_HISTORY=1），按基线库直接导入"
fi

mysql --default-character-set=utf8mb4 \
  -h "$DB_HOST" -P "$DB_PORT" -u"$DB_USERNAME" -p"$DB_PASSWORD" "$DB_NAME" < "$PACK_DIR/$FILE"

# 记录本包完成状态：load-all 用它做断点续跑，避免"base 成功、park-default 失败"后
# 下次看到 t_park 有记录就整段跳过。表由 loader 管理，不进入结构基线。
mysql --default-character-set=utf8mb4 \
  -h "$DB_HOST" -P "$DB_PORT" -u"$DB_USERNAME" -p"$DB_PASSWORD" "$DB_NAME" <<SQL
CREATE TABLE IF NOT EXISTS t_data_pack_applied (
  pack_name VARCHAR(64) NOT NULL,
  pack_version VARCHAR(32) NOT NULL,
  sha256 CHAR(64) NOT NULL,
  applied_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (pack_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;
INSERT INTO t_data_pack_applied (pack_name, pack_version, sha256, applied_at)
VALUES ('$PACK', '$VERSION', '$SHA256', NOW())
ON DUPLICATE KEY UPDATE pack_version=VALUES(pack_version), sha256=VALUES(sha256), applied_at=NOW();
SQL
echo "  [ok] $PACK v$VERSION 已导入并记录完成状态"
