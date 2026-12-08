#!/usr/bin/env bash
# 把版本化数据包装进压测/演示库（P0-02）。
#
# 数据源是 deploy/data-packs（由 scripts/db/write-pack-manifests.js 生成 manifest）：
#   base          基础记录（管理员/园区/策略/规则/状态）
#   park-default  DEFAULT 园区当前态（围栏/路网/站点/泊位/充电桩/换电柜/补能站点）
#   demo-business 可选演示业务（12 单/10 任务/3 异常/4 报表）
#
# 顺序固定为 base → park-default → demo-business；park-default 内部顺序由构建时的
# seed 依赖顺序决定（park_energy_sites 必须在 park_standby_slots 之前，否则 CHG-11/12
# 还不存在，P16–P18/P22–P24 这些待命位会在第一次导入时被 JOIN 漏掉）。
#
# 必须在后端 Flyway 之后跑：manifest 里的 schemaVersion 会和 flyway_schema_history 末条比较，
# 防止把 V64 才有的列写进只迁到 V60 的库。
set -euo pipefail

DB_HOST="${DB_HOST:-mysql}"
DB_PORT="${DB_PORT:-3306}"
MYSQL_DATABASE="${MYSQL_DATABASE:-fsd_core}"
PACKS_DIR="${PACKS_DIR:-/packs}"
LOAD_DEMO_DATA="${LOAD_DEMO_DATA:-0}"

mysql_q() {
  mysql -N -B --default-character-set=utf8mb4 \
    -h "$DB_HOST" -P "$DB_PORT" -uroot -p"$MYSQL_ROOT_PASSWORD" -D "$MYSQL_DATABASE" -e "$1"
}

json_value() {
  grep -o "\"$2\"[[:space:]]*:[[:space:]]*\([^,}]*\)" "$1" | head -1 \
    | sed 's/^[^:]*:[[:space:]]*//; s/^"//; s/"$//'
}

wait_mysql() {
  for _ in $(seq 1 60); do
    if mysqladmin ping -h "$DB_HOST" -P "$DB_PORT" -uroot -p"$MYSQL_ROOT_PASSWORD" --silent >/dev/null 2>&1; then
      return 0
    fi
    sleep 3
  done
  return 1
}

wait_mysql || { echo "  [FAIL] 等 $DB_HOST:$DB_PORT 就绪超时（60×3s）" >&2; exit 1; }

# Flyway 必须已到数据包要求的版本
base_manifest="$PACKS_DIR/park-default/manifest.json"
[ -f "$base_manifest" ] || { echo "  [FAIL] 缺少 $base_manifest" >&2; exit 1; }
want=$(json_value "$base_manifest" schemaVersion)
have=$(mysql_q "SELECT version FROM flyway_schema_history WHERE success=1 ORDER BY installed_rank DESC LIMIT 1" 2>/dev/null || true)
if [ -z "${have:-}" ]; then
  echo "  [FAIL] flyway_schema_history 里没有版本 —— 后端 Flyway 还没跑过（FLYWAY_ENABLED?）" >&2
  exit 1
fi
have_num=$(printf '%s' "$have" | grep -oE '^[0-9]+' || echo 0)
if [ "$have_num" -lt "$want" ]; then
  echo "  [FAIL] 迁移只到 V$have（数据包要求 V$want），拒绝导入" >&2
  exit 1
fi
echo "  迁移已到 V$have（数据包要求 V$want）—— 可以装载"

# 复用统一的 loader：完成记录/断点续跑/旧实例跳过都在 load-all.sh 一处维护。
export DB_HOST DB_PORT
export DB_NAME="$MYSQL_DATABASE"
export DB_USERNAME=root
export DB_PASSWORD="$MYSQL_ROOT_PASSWORD"
export LOAD_DEMO_DATA
# 默认只补装未完成的包；已完成包要显式更新时在 Job 环境里设 PACK_UPDATE=1。
export PACK_UPDATE="${PACK_UPDATE:-0}"
bash "$PACKS_DIR/load-all.sh"

# 灌完自证：这几张表的行数就是后端能不能派单、k6 能不能取到坐标的前提。
census_sql="
SELECT 't_park', COUNT(*) FROM t_park WHERE deleted=0
UNION ALL SELECT 'fence_PARK-ZONE_ACTIVE', COUNT(*) FROM t_park_geofence WHERE deleted=0 AND status='ACTIVE' AND fence_code LIKE 'PARK-ZONE-%'
UNION ALL SELECT 't_road_node', COUNT(*) FROM t_road_node WHERE deleted=0
UNION ALL SELECT 'station_ACTIVE', COUNT(*) FROM t_station WHERE deleted=0 AND status='ACTIVE'
UNION ALL SELECT 'station_SWAP_ACTIVE', COUNT(*) FROM t_station WHERE deleted=0 AND status='ACTIVE' AND station_type='SWAP_CABINET'
UNION ALL SELECT 'station_CHARGING_ACTIVE', COUNT(*) FROM t_station WHERE deleted=0 AND status='ACTIVE' AND station_type='CHARGING_STATION'
UNION ALL SELECT 'slot_STANDBY', COUNT(*) FROM t_parking_slot WHERE deleted=0 AND slot_type='STANDBY'
UNION ALL SELECT 't_charging_pile', COUNT(*) FROM t_charging_pile WHERE deleted=0
UNION ALL SELECT 't_battery_swap_cabinet', COUNT(*) FROM t_battery_swap_cabinet WHERE deleted=0"
mysql_q "$census_sql" | sed 's/^/  /'
zero=$(mysql_q "$census_sql" | awk '$2+0==0 {c++} END{print c+0}')
if [ "${zero:-1}" != "0" ]; then
  echo "  [FAIL] 上面有 $zero 项为 0 —— 地理内容没起来，别把这轮当成可用环境" >&2
  exit 1
fi

geo=$(mysql_q "SELECT COUNT(*) FROM t_station WHERE deleted=0 AND station_type='GEO_POINT'")
echo "  [note] GEO_POINT 落点数 = $geo（冷库应为 0；下单一次后才会出现）"
