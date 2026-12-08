#!/usr/bin/env bash
# 按 manifest 的 loadOrder 装载版本化数据包（支持断点续跑）。
#
#   bash deploy/data-packs/load-all.sh
#   LOAD_DEMO_DATA=0 bash deploy/data-packs/load-all.sh   # 不装演示业务数据
#   PACK_UPDATE=1 bash deploy/data-packs/load-all.sh      # 显式更新已完成但内容变化的包
#   FORCE_SEED=1 bash deploy/data-packs/load-all.sh       # 全量重放（演示重置用）
#
# 断点续跑：每个包成功后写入 t_data_pack_applied（包名/版本/sha256）。
# 若 base 成功、park-default 失败，下次运行会看到 base 已完成、park-default 缺失，
# 只补跑缺失的包；不会因为 t_park 已有记录而整段跳过。
#
# 默认只补装未完成的包：已完成包的版本/校验和变化只告警跳过，不自动重导。
# park-default 会刷新大量配置行，自动重导可能覆盖运营中的泊位/桩占用；
# 内容确实需要更新时显式设置 PACK_UPDATE=1，且 seed 的 upsert 不更新运行态列。
#
# 兼容旧实例：没有任何完成记录且园区/站点/路网/泊位都已存在时，视为已完成的历史实例，直接跳过。
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
LOAD_DEMO_DATA="${LOAD_DEMO_DATA:-1}"
DB_HOST="${DB_HOST:-mysql}"
DB_PORT="${DB_PORT:-3306}"
DB_NAME="${DB_NAME:-fsd_core}"
DB_USERNAME="${DB_USERNAME:-root}"
DB_PASSWORD="${DB_PASSWORD:-root}"

db_query() {
  mysql -N -B --default-character-set=utf8mb4 \
    -h "$DB_HOST" -P "$DB_PORT" -u"$DB_USERNAME" -p"$DB_PASSWORD" -D "$DB_NAME" \
    -e "$1" 2>/dev/null
}

json_value() {
  grep -o "\"$2\"[[:space:]]*:[[:space:]]*\([^,}]*\)" "$1" | head -1 \
    | sed 's/^[^:]*:[[:space:]]*//; s/^"//; s/"$//'
}

wait_mysql() {
  for _ in $(seq 1 60); do
    mysqladmin ping -h "$DB_HOST" -P "$DB_PORT" -u"$DB_USERNAME" -p"$DB_PASSWORD" --silent >/dev/null 2>&1 \
      && return 0
    sleep 2
  done
  return 1
}

pack_state() { # 返回 "version|sha256"，没有记录/表不存在返回空
  local name="$1"
  db_query "SELECT CONCAT(pack_version,'|',sha256) FROM t_data_pack_applied WHERE pack_name='$name'" || true
}

apply_if_needed() { # $1=包目录名
  local name="$1" dir manifest version sha current
  dir="$HERE/$name"
  manifest="$dir/manifest.json"
  [ -f "$manifest" ] || { echo "  [FAIL] 缺少 $manifest" >&2; exit 1; }
  version=$(json_value "$manifest" version)
  sha=$(json_value "$manifest" sha256)

  current=$(pack_state "$name")

  if [ "${FORCE_SEED:-0}" = "1" ]; then
    echo "  [force] $name v$version（FORCE_SEED=1）"
  elif [ "$current" = "$version|$sha" ]; then
    echo "  [skip] $name v$version 已完成"
    return 0
  elif [ -n "$current" ] && [ "${PACK_UPDATE:-0}" != "1" ]; then
    # 已完成包的版本/校验和变化不自动重导：park-default 会刷新大量配置行，
    # 默认启动必须避免覆盖运营中的泊位/桩占用。更新走显式 PACK_UPDATE=1。
    echo "  [skip] $name 已完成（${current}），manifest 为 $version|$sha；默认不自动更新，显式 PACK_UPDATE=1 才更新" >&2
    return 0
  elif [ -n "$current" ]; then
    echo "  [update] $name ${current} -> $version|$sha"
  fi

  bash "$HERE/apply-pack.sh" "$dir"
  current=$(pack_state "$name")
  if [ "$current" != "$version|$sha" ]; then
    echo "  [FAIL] $name 导入后完成记录不一致（期望 $version|$sha，实际 ${current:-空}）" >&2
    exit 1
  fi
}

wait_mysql || { echo "  [FAIL] 等 $DB_HOST:$DB_PORT 就绪超时（60×2s）" >&2; exit 1; }

has_history_table=$(db_query "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='t_data_pack_applied'")
applied_count=0
if [ "${has_history_table:-0}" = "1" ]; then
  applied_count=$(db_query "SELECT COUNT(*) FROM t_data_pack_applied")
fi

# 旧实例没有完成记录：四类数据都在就视为已装载完成；缺任何一类则继续补跑。
if [ "${applied_count:-0}" = "0" ] && [ "${FORCE_SEED:-0}" != "1" ] && [ "${PACK_UPDATE:-0}" != "1" ]; then
  counters=$(db_query "SELECT CONCAT(
      (SELECT COUNT(*) FROM t_park WHERE deleted=0),'|',
      (SELECT COUNT(*) FROM t_station WHERE deleted=0),'|',
      (SELECT COUNT(*) FROM t_road_node WHERE deleted=0),'|',
      (SELECT COUNT(*) FROM t_parking_slot WHERE deleted=0))")
  IFS='|' read -r parks stations nodes slots <<< "${counters:-0|0|0|0}"
  if [ "${parks:-0}" -gt 0 ] && [ "${stations:-0}" -gt 0 ] && [ "${nodes:-0}" -gt 0 ] && [ "${slots:-0}" -gt 0 ]; then
    echo "  [skip] $DB_NAME 已有完整园区数据（park=$parks station=$stations node=$nodes slot=$slots），不重复装载"
    exit 0
  fi
fi

apply_if_needed base
apply_if_needed park-default
if [ "$LOAD_DEMO_DATA" = "1" ]; then
  apply_if_needed demo-business
else
  echo "  [skip] demo-business（LOAD_DEMO_DATA=0）"
fi
