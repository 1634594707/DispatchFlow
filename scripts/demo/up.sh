#!/usr/bin/env bash
# DispatchFlow 一键演示入口（P0-03）。
#   bash scripts/demo/up.sh            # 启动 + 健康等待 + 数据版本 + 冒烟
#   bash scripts/demo/up.sh --reset    # 先清理 dispatchflow-demo 的容器与卷
#   bash scripts/demo/up.sh --no-smoke # 只把环境立起来
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
COMPOSE="$ROOT/docker-compose.demo.yml"
BACKEND_PORT="${DEMO_BACKEND_PORT:-18080}"
FRONTEND_PORT="${DEMO_FRONTEND_PORT:-8081}"
MYSQL_PASSWORD="${DEMO_MYSQL_PASSWORD:-demo}"
RESET=0
SMOKE=1
for arg in "$@"; do
  case "$arg" in
    --reset) RESET=1 ;;
    --no-smoke) SMOKE=0 ;;
    *) echo "[ERROR] 未知参数 $arg（--reset/--no-smoke）" >&2; exit 2 ;;
  esac
done

cd "$ROOT"
if [ "$RESET" = 1 ]; then
  echo "[reset] 只清理 dispatchflow-demo 的容器与数据卷"
  docker compose -f "$COMPOSE" down -v --remove-orphans
fi

echo "[1/4] 启动演示环境（首次会构建后端 jar 与前端静态包）"
docker compose -f "$COMPOSE" up -d --build

echo "[2/4] 等待后端健康"
healthy=0
for _ in $(seq 1 60); do
  if curl -fsS "http://127.0.0.1:$BACKEND_PORT/internal/actuator/health" 2>/dev/null | grep -q '"status":"UP"'; then
    healthy=1; break
  fi
  sleep 5
done
[ "$healthy" = 1 ] || { echo "[FAIL] 后端 5 分钟内未就绪：docker compose -f $COMPOSE logs backend" >&2; exit 1; }

echo "[3/4] 数据库版本与数据包"
flyway=$(docker exec fsd-demo-mysql mysql -uroot -p"$MYSQL_PASSWORD" -N -B -D fsd_core \
  -e "SELECT version FROM flyway_schema_history WHERE success=1 ORDER BY installed_rank DESC LIMIT 1" 2>/dev/null || true)
counts=$(docker exec fsd-demo-mysql mysql -uroot -p"$MYSQL_PASSWORD" -N -B -D fsd_core \
  -e "SELECT CONCAT('park=',(SELECT COUNT(*) FROM t_park WHERE deleted=0),' station=',(SELECT COUNT(*) FROM t_station WHERE deleted=0),' slot=',(SELECT COUNT(*) FROM t_parking_slot WHERE deleted=0),' order=',(SELECT COUNT(*) FROM t_order WHERE deleted=0))" 2>/dev/null || true)
echo "    flyway=V${flyway:-?}  ${counts:-?}"
for manifest in "$ROOT"/deploy/data-packs/*/manifest.json; do
  [ -f "$manifest" ] || continue
  pack=$(grep -o '"pack"[^,]*' "$manifest" | head -1 | sed 's/.*"\([^"]*\)"$/\1/')
  version=$(grep -o '"version"[^,]*' "$manifest" | head -1 | sed 's/.*"\([^"]*\)"$/\1/')
  schema=$(grep -o '"schemaVersion"[^,]*' "$manifest" | head -1 | sed 's/.*:[[:space:]]*//')
  echo "    pack $pack v$version (schema V$schema)"
done

echo "[4/4] 冒烟：登录 / 园区 / 车辆 / 下单 / 派车 / 追踪"
if [ "$SMOKE" = 1 ]; then
  node "$ROOT/scripts/demo/smoke.js" --base "http://127.0.0.1:$BACKEND_PORT"
else
  echo "    [skip] --no-smoke"
fi

echo
echo "演示入口：   http://127.0.0.1:$FRONTEND_PORT"
echo "后端直连：   http://127.0.0.1:$BACKEND_PORT"
echo "管理员：     admin / admin123（operator/operator123、viewer/viewer123）"
echo "重置：       bash scripts/demo/up.sh --reset"
