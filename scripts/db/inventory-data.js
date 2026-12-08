"use strict";

// 只读数据盘点（P1-01）。默认对 fsd-demo-mysql 执行；也可指定容器。
//
//   node scripts/db/inventory-data.js
//   node scripts/db/inventory-data.js --container fsd-mysql
//
// 输出：表体积、状态/日期分布、孤儿关系、重复业务键、无效坐标、运行态滞留。
// 本脚本不写库；清理/归档必须先拿这份报告让项目方确认保留周期与范围，再在备份副本上干跑。

const { spawnSync } = require("child_process");

function arg(name, fallback) {
  const index = process.argv.indexOf(name);
  return index >= 0 && process.argv[index + 1] ? process.argv[index + 1] : fallback;
}

const CONTAINER = arg("--container", "fsd-demo-mysql");
const PASSWORD = arg("--password", "demo");
const DATABASE = arg("--database", "fsd_core");

function query(sql) {
  const result = spawnSync(
    "docker",
    ["exec", "-i", CONTAINER, "mysql", "--default-character-set=utf8mb4", "-N", "-B", "-uroot", `-p${PASSWORD}`, DATABASE],
    { input: `${sql};`, encoding: "utf8" }
  );
  if (result.status !== 0) {
    throw new Error(`查询失败: ${sql}\n${result.stderr || result.stdout}`);
  }
  return (result.stdout || "").trim();
}

function table(label, rows) {
  console.log(`\n## ${label}`);
  if (!rows) {
    console.log("  （空）");
    return;
  }
  for (const line of rows.split("\n")) {
    console.log(`  ${line.split("\t").join(" | ")}`);
  }
}

function main() {
  console.log(`数据盘点（只读） container=${CONTAINER} database=${DATABASE} at=${new Date().toISOString()}`);

  table(
    "表体积 Top 20（data+index MB，行数）",
    query(`
      SELECT table_name, ROUND((data_length+index_length)/1024/1024,2) AS mb, table_rows
      FROM information_schema.tables
      WHERE table_schema=DATABASE() AND table_type='BASE TABLE'
      ORDER BY (data_length+index_length) DESC
      LIMIT 20`)
  );

  table(
    "订单状态分布",
    query(`SELECT status, COUNT(*) FROM t_order WHERE deleted=0 GROUP BY status ORDER BY status`)
  );
  table(
    "任务状态分布",
    query(`SELECT status, COUNT(*) FROM t_dispatch_task WHERE deleted=0 GROUP BY status ORDER BY status`)
  );
  table(
    "异常状态分布",
    query(`SELECT exception_status, severity, COUNT(*) FROM t_dispatch_exception_record GROUP BY exception_status, severity ORDER BY exception_status`)
  );
  table(
    "Outbox 状态与重试",
    query(`SELECT status, COUNT(*), IFNULL(MAX(retry_count),0) FROM t_dispatch_event_outbox GROUP BY status ORDER BY status`)
  );
  table(
    "订单时间分布（7/30/90 天）",
    query(`
      SELECT
        SUM(created_at >= NOW() - INTERVAL 7 DAY) AS d7,
        SUM(created_at >= NOW() - INTERVAL 30 DAY) AS d30,
        SUM(created_at >= NOW() - INTERVAL 90 DAY) AS d90,
        SUM(created_at <  NOW() - INTERVAL 90 DAY) AS older90
      FROM t_order WHERE deleted=0`)
  );

  table(
    "孤儿关系（应全为 0）",
    query(`
      SELECT 'order_missing_park' k, COUNT(*) v FROM t_order o LEFT JOIN t_park p ON p.id=o.park_id AND p.deleted=0 WHERE o.deleted=0 AND p.id IS NULL
      UNION ALL SELECT 'task_missing_order', COUNT(*) FROM t_dispatch_task t LEFT JOIN t_order o ON o.id=t.order_id AND o.deleted=0 WHERE t.deleted=0 AND o.id IS NULL
      UNION ALL SELECT 'exception_missing_order', COUNT(*) FROM t_dispatch_exception_record e LEFT JOIN t_order o ON o.id=e.order_id AND o.deleted=0 WHERE e.order_id IS NOT NULL AND o.id IS NULL
      UNION ALL SELECT 'station_missing_park', COUNT(*) FROM t_station s LEFT JOIN t_park p ON p.id=s.park_id AND p.deleted=0 WHERE s.deleted=0 AND p.id IS NULL
      UNION ALL SELECT 'segment_missing_node', COUNT(*) FROM t_road_segment s WHERE s.deleted=0 AND (NOT EXISTS (SELECT 1 FROM t_road_node n WHERE n.deleted=0 AND n.park_id=s.park_id AND n.node_code=s.from_node_code) OR NOT EXISTS (SELECT 1 FROM t_road_node n WHERE n.deleted=0 AND n.park_id=s.park_id AND n.node_code=s.to_node_code))
      UNION ALL SELECT 'vehicle_task_missing', COUNT(*) FROM t_vehicle v LEFT JOIN t_dispatch_task t ON t.id=v.current_task_id AND t.deleted=0 WHERE v.deleted=0 AND v.current_task_id IS NOT NULL AND t.id IS NULL`)
  );

  table(
    "重复业务键（应无输出）",
    query(`
      SELECT 'order_no' k, order_no v, COUNT(*) c FROM t_order WHERE deleted=0 GROUP BY order_no HAVING c>1
      UNION ALL SELECT 'task_no', task_no, COUNT(*) FROM t_dispatch_task WHERE deleted=0 GROUP BY task_no HAVING COUNT(*)>1
      UNION ALL SELECT 'station_code', station_code, COUNT(*) FROM t_station WHERE deleted=0 GROUP BY station_code HAVING COUNT(*)>1
      UNION ALL SELECT 'slot_code', slot_code, COUNT(*) FROM t_parking_slot WHERE deleted=0 GROUP BY slot_code HAVING COUNT(*)>1
      UNION ALL SELECT 'pile_code', pile_code, COUNT(*) FROM t_charging_pile WHERE deleted=0 GROUP BY pile_code HAVING COUNT(*)>1`)
  );

  table(
    "无效坐标",
    query(`
      SELECT 'station_coord_null' k, COUNT(*) v FROM t_station WHERE deleted=0 AND status='ACTIVE' AND station_type<>'GEO_POINT' AND (coord_lng IS NULL OR coord_lat IS NULL)
      UNION ALL SELECT 'station_out_of_bbox', COUNT(*) FROM t_station s, (SELECT MIN(jt.lng) minLng,MAX(jt.lng) maxLng,MIN(jt.lat) minLat,MAX(jt.lat) maxLat FROM t_park_geofence f, JSON_TABLE(f.polygon_json, '$[*]' COLUMNS (lng DECIMAL(12,7) PATH '$[0]', lat DECIMAL(12,7) PATH '$[1]')) jt WHERE f.deleted=0 AND f.status='ACTIVE') b WHERE s.deleted=0 AND s.status='ACTIVE' AND s.station_type<>'GEO_POINT' AND s.coord_lng IS NOT NULL AND (s.coord_lng < b.minLng-0.001 OR s.coord_lng > b.maxLng+0.001 OR s.coord_lat < b.minLat-0.001 OR s.coord_lat > b.maxLat+0.001)
      UNION ALL SELECT 'vehicle_coord_null', COUNT(*) FROM t_vehicle WHERE deleted=0 AND online_status='ONLINE' AND (current_latitude IS NULL OR current_longitude IS NULL)`)
  );

  table(
    "运行态滞留",
    query(`
      SELECT 'vehicles_with_terminal_task' k, COUNT(*) v FROM t_vehicle v JOIN t_dispatch_task t ON t.id=v.current_task_id WHERE v.deleted=0 AND t.status IN ('SUCCESS','FAILED','CANCELLED')
      UNION ALL SELECT 'slots_occupied_without_vehicle', COUNT(*) FROM t_parking_slot s LEFT JOIN t_vehicle v ON v.id=s.occupied_vehicle_id AND v.deleted=0 WHERE s.deleted=0 AND s.occupied_vehicle_id IS NOT NULL AND v.id IS NULL
      UNION ALL SELECT 'slots_occupied_no_active_session', COUNT(*) FROM t_parking_slot s WHERE s.deleted=0 AND s.status IN ('OCCUPIED','CHARGING') AND s.occupied_vehicle_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM t_charging_session cs WHERE cs.deleted=0 AND cs.session_status='ACTIVE' AND cs.vehicle_id=s.occupied_vehicle_id)
      UNION ALL SELECT 'active_charging_over_24h', COUNT(*) FROM t_charging_session WHERE deleted=0 AND session_status='ACTIVE' AND start_time < NOW() - INTERVAL 24 HOUR
      UNION ALL SELECT 'pending_outbox_over_24h', COUNT(*) FROM t_dispatch_event_outbox WHERE status IN ('PENDING','PROCESSING','FAILED') AND created_at < NOW() - INTERVAL 24 HOUR`)
  );

  console.log("\n完成：本脚本未修改任何数据。清理/归档前请先备份并在隔离副本上干跑。");
}

try {
  main();
} catch (error) {
  console.error(`[FAIL] ${error.message}`);
  process.exit(1);
}
