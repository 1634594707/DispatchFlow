"use strict";

// 数据包验收（P0-02）：
//   空库基线 → base → park-default → demo-business → 再导入一遍
// 检查：同一版本连续导入两次，记录数/业务键/内容指纹一致；运行态字段不被覆盖；
//       关联孤儿、重复业务键、坐标系范围、站点吸附节点；演示业务固定数量。
//
//   node scripts/db/verify-data-packs.js
//   node scripts/db/verify-data-packs.js --keep

const crypto = require("crypto");
const fs = require("fs");
const path = require("path");
const lib = require("./lib");

const CONTAINER = process.env.DATAPACK_VERIFY_CONTAINER || "fsd-datapack-verify";
const KEEP = process.argv.includes("--keep");
const PACKS = ["base", "park-default", "demo-business"];

const TABLES = [
  "t_admin_user",
  "t_park",
  "t_dispatch_strategy_profile",
  "t_dispatch_automation_rule",
  "t_dispatch_pause_state",
  "t_peak_mode_state",
  "t_report_schedule",
  "t_map_data_version",
  "t_park_geofence",
  "t_road_node",
  "t_road_segment",
  "t_station",
  "t_parking_slot",
  "t_charging_pile",
  "t_battery_swap_cabinet",
  "t_order",
  "t_dispatch_task",
  "t_dispatch_exception_record",
  "t_report_history",
];

function packDir(name) {
  return path.join(lib.REPO_ROOT, "deploy", "data-packs", name);
}

function readPack(name) {
  const manifest = JSON.parse(fs.readFileSync(path.join(packDir(name), "manifest.json"), "utf8"));
  const file = path.join(packDir(name), manifest.file);
  const content = fs.readFileSync(file);
  const actual = crypto.createHash("sha256").update(content).digest("hex");
  if (actual !== manifest.sha256) {
    throw new Error(`${name} 的 ${manifest.file} 校验和不匹配（manifest ${manifest.sha256}，实际 ${actual}）`);
  }
  return { manifest, content };
}

const KEY_COLUMNS = {
  t_admin_user: ["username"],
  t_park: ["park_code"],
  t_dispatch_strategy_profile: ["id"],
  t_dispatch_automation_rule: ["id"],
  t_dispatch_pause_state: ["id"],
  t_peak_mode_state: ["id"],
  t_report_schedule: ["id"],
  t_map_data_version: ["id"],
  t_park_geofence: ["fence_code"],
  t_road_node: ["park_id", "node_code"],
  t_road_segment: ["from_node_code", "to_node_code", "direction"],
  t_station: ["station_code"],
  t_parking_slot: ["slot_code"],
  t_charging_pile: ["pile_code"],
  t_battery_swap_cabinet: ["cabinet_code"],
  t_order: ["order_no"],
  t_dispatch_task: ["task_no"],
  t_dispatch_exception_record: ["id"],
  t_report_history: ["id"],
};

function snapshot(container) {
  const result = {};
  for (const table of TABLES) {
    const keys = KEY_COLUMNS[table];
    const concat = keys.map((column) => `IFNULL(\`${column}\`,'')`).join(",'|',");
    const order = keys.map((column) => `\`${column}\``).join(",");
    const count = lib.scalar(container, `SELECT COUNT(*) FROM \`${table}\``);
    // 只对业务键做指纹：seed 的 ON DUPLICATE KEY UPDATE 会刷新 updated_at，
    // 用 CHECKSUM TABLE 会把"时间戳被重写"误报成"内容变了"。
    const fingerprint = lib.scalar(
      container,
      `SET SESSION group_concat_max_len=67108864; SELECT IFNULL(MD5(GROUP_CONCAT(CONCAT(${concat}) ORDER BY ${order} SEPARATOR '#')),'-') FROM \`${table}\``
    );
    result[table] = { count: Number(count), fingerprint };
  }
  return result;
}

function compareSnapshots(first, second) {
  const differences = [];
  for (const table of TABLES) {
    if (first[table].count !== second[table].count || first[table].fingerprint !== second[table].fingerprint) {
      differences.push(
        `${table}: first=${first[table].count}/${first[table].fingerprint} second=${second[table].count}/${second[table].fingerprint}`
      );
    }
  }
  return differences;
}

function expectZero(container, checks) {
  for (const [label, sql] of checks) {
    const value = Number(lib.scalar(container, sql));
    if (value !== 0) throw new Error(`${label} 期望 0，实际 ${value}\n${sql}`);
    console.log(`    [ok] ${label}=0`);
  }
}

function expectCount(container, label, sql, expected) {
  const value = Number(lib.scalar(container, sql));
  if (value !== expected) throw new Error(`${label} 期望 ${expected}，实际 ${value}`);
  console.log(`    [ok] ${label}=${value}`);
}

function main() {
  console.log("[1/7] 起一次性 MySQL 并应用空库基线");
  lib.ensureNetwork();
  lib.startMysql(CONTAINER);
  const baselineSql = fs.readFileSync(lib.BASELINE_FILE);
  lib.applySql(CONTAINER, baselineSql, "baseline/schema.sql");

  console.log("[2/7] 首次导入 base → park-default → demo-business");
  const packs = PACKS.map((name) => ({ name, ...readPack(name) }));
  for (const pack of packs) {
    lib.applySql(CONTAINER, pack.content, `${pack.name}/v${pack.manifest.version}`);
    console.log(`    [ok] ${pack.name} v${pack.manifest.version}`);
  }
  const first = snapshot(CONTAINER);

  console.log("[3/7] 写入运行态标记（模拟运营中的泊位/充电桩占用）");
  const slotId = lib.scalar(CONTAINER, "SELECT id FROM t_parking_slot WHERE slot_code='P1' LIMIT 1");
  if (!slotId) throw new Error("找不到泊位 P1，无法验证运行态");
  lib.applySql(
    CONTAINER,
    `UPDATE t_parking_slot SET status='OCCUPIED', occupied_vehicle_id=123456 WHERE id=${slotId};`,
    "slot runtime marker"
  );
  const pileCode = lib.scalar(CONTAINER, "SELECT pile_code FROM t_charging_pile WHERE deleted=0 ORDER BY id LIMIT 1");
  if (!pileCode) throw new Error("找不到充电桩，无法验证运行态");
  lib.applySql(
    CONTAINER,
    `UPDATE t_charging_pile SET status='CHARGING', occupied_vehicle_id=123456, ` +
      `reservation_state='CHARGING', estimated_release_at='2026-12-04 12:00:00' WHERE pile_code='${pileCode}';`,
    "pile runtime marker"
  );
  console.log(`    [ok] slot P1=OCCUPIED:123456，pile ${pileCode}=CHARGING:123456`);

  console.log("[4/7] 第二次导入同一版本");
  for (const pack of packs) {
    lib.applySql(CONTAINER, pack.content, `${pack.name}/v${pack.manifest.version}（重复导入）`);
  }
  const second = snapshot(CONTAINER);
  const differences = compareSnapshots(first, second);
  if (differences.length) {
    throw new Error(`重复导入后数据发生变化：\n${differences.join("\n")}`);
  }
  const slotRuntime = lib.scalar(
    CONTAINER,
    `SELECT CONCAT(status,'|',IFNULL(occupied_vehicle_id,'NULL')) FROM t_parking_slot WHERE id=${slotId}`
  );
  if (slotRuntime !== "OCCUPIED|123456") {
    throw new Error(`重复导入覆盖了泊位运行态：期望 OCCUPIED|123456，实际 ${slotRuntime}`);
  }
  const pileRuntime = lib.scalar(
    CONTAINER,
    `SELECT CONCAT(status,'|',IFNULL(occupied_vehicle_id,'NULL'),'|',reservation_state,'|',` +
      `IFNULL(estimated_release_at,'NULL')) FROM t_charging_pile WHERE pile_code='${pileCode}'`
  );
  if (pileRuntime !== "CHARGING|123456|CHARGING|2026-12-04 12:00:00") {
    throw new Error(`重复导入覆盖了充电桩运行态：期望 CHARGING|123456|CHARGING|2026-12-04 12:00:00，实际 ${pileRuntime}`);
  }
  console.log("    [ok] 两次导入的记录数与内容指纹完全一致，运行态字段未被覆盖");

  console.log("[5/7] 关联孤儿 / 重复业务键 / 坐标系");
  expectZero(CONTAINER, [
    [
      "station 缺园区",
      "SELECT COUNT(*) FROM t_station s LEFT JOIN t_park p ON p.id=s.park_id AND p.deleted=0 WHERE s.deleted=0 AND p.id IS NULL",
    ],
    [
      "slot 缺园区",
      "SELECT COUNT(*) FROM t_parking_slot s LEFT JOIN t_park p ON p.id=s.park_id AND p.deleted=0 WHERE s.deleted=0 AND p.id IS NULL",
    ],
    [
      "pile 缺园区",
      "SELECT COUNT(*) FROM t_charging_pile c LEFT JOIN t_park p ON p.id=c.park_id AND p.deleted=0 WHERE c.deleted=0 AND p.id IS NULL",
    ],
    [
      "swap cabinet 缺园区",
      "SELECT COUNT(*) FROM t_battery_swap_cabinet c LEFT JOIN t_park p ON p.id=c.park_id AND p.deleted=0 WHERE c.deleted=0 AND p.id IS NULL",
    ],
    [
      "geofence 缺园区",
      "SELECT COUNT(*) FROM t_park_geofence f LEFT JOIN t_park p ON p.id=f.park_id AND p.deleted=0 WHERE f.deleted=0 AND p.id IS NULL",
    ],
    [
      "segment 端点缺失",
      "SELECT COUNT(*) FROM t_road_segment s WHERE s.deleted=0 AND (NOT EXISTS (SELECT 1 FROM t_road_node n WHERE n.deleted=0 AND n.park_id=s.park_id AND n.node_code=s.from_node_code) OR NOT EXISTS (SELECT 1 FROM t_road_node n WHERE n.deleted=0 AND n.park_id=s.park_id AND n.node_code=s.to_node_code))",
    ],
    [
      "ACTIVE 站点吸附节点缺失",
      "SELECT COUNT(*) FROM t_station s WHERE s.deleted=0 AND s.status='ACTIVE' AND s.station_type<>'GEO_POINT' AND s.anchor_node_code IS NOT NULL AND NOT EXISTS (SELECT 1 FROM t_road_node n WHERE n.deleted=0 AND n.park_id=s.park_id AND n.node_code=s.anchor_node_code)",
    ],
    [
      "ACTIVE 站点无吸附节点",
      "SELECT COUNT(*) FROM t_station s WHERE s.deleted=0 AND s.status='ACTIVE' AND s.station_type<>'GEO_POINT' AND s.anchor_node_code IS NULL",
    ],
    [
      "站点越出围栏外接框",
      "SELECT COUNT(*) FROM t_station s, (SELECT MIN(jt.lng) minLng,MAX(jt.lng) maxLng,MIN(jt.lat) minLat,MAX(jt.lat) maxLat FROM t_park_geofence f, JSON_TABLE(f.polygon_json, '$[*]' COLUMNS (lng DECIMAL(12,7) PATH '$[0]', lat DECIMAL(12,7) PATH '$[1]')) jt WHERE f.deleted=0 AND f.status='ACTIVE') b WHERE s.deleted=0 AND s.status='ACTIVE' AND s.station_type<>'GEO_POINT' AND s.coord_lng IS NOT NULL AND (s.coord_lng < b.minLng-0.001 OR s.coord_lng > b.maxLng+0.001 OR s.coord_lat < b.minLat-0.001 OR s.coord_lat > b.maxLat+0.001)",
    ],
    [
      "t_order 缺园区",
      "SELECT COUNT(*) FROM t_order o LEFT JOIN t_park p ON p.id=o.park_id AND p.deleted=0 WHERE o.deleted=0 AND p.id IS NULL",
    ],
    [
      "t_dispatch_task 缺订单",
      "SELECT COUNT(*) FROM t_dispatch_task t LEFT JOIN t_order o ON o.id=t.order_id AND o.deleted=0 WHERE t.deleted=0 AND o.id IS NULL",
    ],
    [
      "异常缺订单",
      "SELECT COUNT(*) FROM t_dispatch_exception_record e LEFT JOIN t_order o ON o.id=e.order_id AND o.deleted=0 WHERE e.order_id IS NOT NULL AND o.id IS NULL",
    ],
  ]);

  const duplicateChecks = [
    ["t_park", "park_code"],
    ["t_station", "station_code"],
    ["t_road_node", "park_id,node_code"],
    ["t_parking_slot", "slot_code"],
    ["t_charging_pile", "pile_code"],
    ["t_battery_swap_cabinet", "cabinet_code"],
    ["t_park_geofence", "fence_code"],
    ["t_order", "order_no"],
    ["t_dispatch_task", "task_no"],
  ];
  for (const [table, columns] of duplicateChecks) {
    const duplicate = lib.scalar(
      CONTAINER,
      `SELECT COUNT(*) FROM (SELECT ${columns} FROM \`${table}\` WHERE deleted=0 GROUP BY ${columns} HAVING COUNT(*)>1) d`
    );
    if (Number(duplicate) !== 0) throw new Error(`${table} 存在重复业务键 ${columns}: ${duplicate} 组`);
  }
  console.log("    [ok] 业务键无重复");

  console.log("[6/7] 固定数量与版本记录");
  expectCount(CONTAINER, "t_order", "SELECT COUNT(*) FROM t_order WHERE deleted=0", 12);
  expectCount(CONTAINER, "t_dispatch_task", "SELECT COUNT(*) FROM t_dispatch_task WHERE deleted=0", 10);
  expectCount(
    CONTAINER,
    "t_dispatch_exception_record",
    "SELECT COUNT(*) FROM t_dispatch_exception_record",
    3
  );
  expectCount(CONTAINER, "t_report_history", "SELECT COUNT(*) FROM t_report_history", 4);
  expectCount(
    CONTAINER,
    "GEO_POINT（冷库应为 0）",
    "SELECT COUNT(*) FROM t_station WHERE deleted=0 AND station_type='GEO_POINT'",
    0
  );
  const mapVersion = lib.scalar(
    CONTAINER,
    "SELECT CONCAT(road_node_count,'/',road_segment_count,'/',station_count,'/',building_block_count) FROM t_map_data_version WHERE id=1"
  );
  if (mapVersion !== "802/1334/86/7") {
    throw new Error(`t_map_data_version 计数未对齐当前数据包：${mapVersion}`);
  }
  console.log(`    [ok] t_map_data_version=${mapVersion}`);

  console.log("[7/7] 通过：数据包可重复导入，运行态不被覆盖，关联与坐标系检查通过");
  if (KEEP) {
    console.log(`    --keep：容器 ${CONTAINER} 保留`);
  } else {
    lib.assertCleanup([CONTAINER]);
  }
}

try {
  main();
} catch (error) {
  console.error(`\n[FAIL] ${error.message}`);
  if (!KEEP) lib.assertCleanup([CONTAINER]);
  process.exit(1);
}
