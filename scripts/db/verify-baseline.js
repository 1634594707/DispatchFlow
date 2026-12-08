"use strict";

// 空库基线验收：
//   路径 A：空库 + 一份 back/sql/baseline/schema.sql
//   路径 B：空库 + V01–V20 + Flyway V21–最新（历史链）
//   1) 比对两条路径的表/列/默认值/索引/约束/引擎/字符集指纹；
//   2) 给两条路径各应用同一个"后续迁移" V999，确认升级入口没有分叉。
//
//   node scripts/db/verify-baseline.js
//   node scripts/db/verify-baseline.js --keep

const crypto = require("crypto");
const fs = require("fs");
const path = require("path");
const lib = require("./lib");

const BASELINE = process.env.BASELINE_VERIFY_CONTAINER || "fsd-baseline-verify-a";
const CHAIN = process.env.CHAIN_VERIFY_CONTAINER || "fsd-baseline-verify-b";
const KEEP = process.argv.includes("--keep");
const NEXT_DIR = path.join(lib.REPO_ROOT, "tmp", "db-verify-next");
const NEXT_VERSION = "999";

function digest(text) {
  return crypto.createHash("sha256").update(text, "utf8").digest("hex").slice(0, 16);
}

function compareFingerprints(left, right) {
  const leftLines = left.split("\n").filter(Boolean);
  const rightLines = right.split("\n").filter(Boolean);
  const same = leftLines.length === rightLines.length && leftLines.every((line, index) => line === rightLines[index]);
  if (same) return { same, leftLines, rightLines };

  const rightSet = new Set(rightLines);
  const leftOnly = leftLines.filter((line) => !rightSet.has(line));
  const leftSet = new Set(leftLines);
  const rightOnly = rightLines.filter((line) => !leftSet.has(line));
  return { same, leftLines, rightLines, leftOnly, rightOnly };
}

function categoryCounts(lines) {
  const counts = new Map();
  for (const line of lines) {
    const key = line.split("\t")[0];
    counts.set(key, (counts.get(key) || 0) + 1);
  }
  return [...counts.entries()].map(([key, count]) => `${key}=${count}`).join(" ");
}

function prepareNextMigration() {
  fs.mkdirSync(NEXT_DIR, { recursive: true });
  for (const name of fs.readdirSync(NEXT_DIR)) {
    fs.rmSync(path.join(NEXT_DIR, name), { recursive: true, force: true });
  }
  // 必须把历史迁移一起放进来：Flyway 校验的是"历史表里已应用的版本能否在 locations 里找到"，
  // 只挂一份 V999 会让路径 B 报 46 条 applied migration not resolved locally。
  for (const name of fs.readdirSync(lib.MIGRATIONS_DIR)) {
    if (name.endsWith(".sql")) {
      fs.copyFileSync(path.join(lib.MIGRATIONS_DIR, name), path.join(NEXT_DIR, name));
    }
  }
  fs.writeFileSync(
    path.join(NEXT_DIR, `V${NEXT_VERSION}__baseline_verify.sql`),
    "CREATE TABLE `t_baseline_verify_next` (`id` BIGINT NOT NULL PRIMARY KEY) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;\n",
    "utf8"
  );
}

function main() {
  if (!fs.existsSync(lib.BASELINE_FILE)) {
    throw new Error(`缺少基线文件 ${path.relative(lib.REPO_ROOT, lib.BASELINE_FILE)}，先跑 node scripts/db/build-baseline.js`);
  }
  const baselineSql = fs.readFileSync(lib.BASELINE_FILE);
  const baselineVersion = Number(
    JSON.parse(fs.readFileSync(path.join(lib.BASELINE_DIR, "manifest.json"), "utf8")).schemaVersion
  );
  if (!Number.isFinite(baselineVersion) || baselineVersion <= 0) {
    throw new Error("manifest.json 缺少有效的 schemaVersion");
  }

  console.log("[1/6] 起两个一次性 MySQL 8.4");
  lib.ensureNetwork();
  lib.startMysql(BASELINE);
  lib.startMysql(CHAIN);

  console.log("[2/6] 路径 A：应用单份结构基线");
  lib.applySql(BASELINE, baselineSql, "baseline/schema.sql");
  const baselineTables = Number(
    lib.scalar(
      BASELINE,
      "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME<>'flyway_schema_history'"
    )
  );
  const baselineHistory = Number(
    lib.scalar(BASELINE, "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='flyway_schema_history'")
  );
  console.log(`    A 表数=${baselineTables}，flyway_schema_history=${baselineHistory}（应为 0）`);

  console.log("[3/6] 路径 B：V01–V20 + Flyway 历史链");
  lib.applyPreFlyway(CHAIN);
  lib.flywayMigrate({ container: CHAIN, baselineVersion: 20, locations: lib.MIGRATIONS_DIR });
  const chainLast = lib.scalar(
    CHAIN,
    "SELECT version FROM flyway_schema_history WHERE success=1 ORDER BY installed_rank DESC LIMIT 1"
  );
  const chainTables = Number(
    lib.scalar(
      CHAIN,
      "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME<>'flyway_schema_history'"
    )
  );
  // 模拟存量实例里已有业务记录：升级只允许加结构，不能把行洗掉。
  lib.applySql(
    CHAIN,
    "INSERT INTO `t_dispatch_event_outbox` (`event_id`,`event_type`,`business_key`,`payload`,`status`) " +
      "VALUES ('baseline-verify-legacy','baseline.verify','PARK:1',JSON_OBJECT('k','v'),'PUBLISHED');",
    "legacy row"
  );
  console.log(`    B 表数=${chainTables}，末条迁移=V${chainLast}，已写入存量业务行`);

  console.log("[4/6] 结构指纹比对");
  const left = lib.schemaFingerprint(BASELINE);
  const right = lib.schemaFingerprint(CHAIN);
  console.log(`    A ${categoryCounts(left.split("\n"))}`);
  console.log(`    B ${categoryCounts(right.split("\n"))}`);
  console.log(`    A sha256=${digest(left)}  B sha256=${digest(right)}`);
  const diff = compareFingerprints(left, right);
  if (baselineTables !== chainTables) {
    throw new Error(`表数量不一致：A=${baselineTables} B=${chainTables}`);
  }
  if (baselineHistory !== 0) {
    throw new Error("基线 SQL 里不应包含 flyway_schema_history —— 会让后端跳过 baseline 并重放 V21+");
  }
  if (!diff.same) {
    const leftOnly = diff.leftOnly.slice(0, 20).map((line) => `  A-only: ${line.split("\t").join(" | ")}`);
    const rightOnly = diff.rightOnly.slice(0, 20).map((line) => `  B-only: ${line.split("\t").join(" | ")}`);
    throw new Error(`两条路径结构不一致（A-only ${diff.leftOnly.length} 行，B-only ${diff.rightOnly.length} 行）\n${[...leftOnly, ...rightOnly].join("\n")}`);
  }

  console.log("[5/6] 两条路径各应用同一个后续迁移 V999");
  prepareNextMigration();
  // A：基线库没有 history，baselineVersion=最新版本 ⇒ V01–V66 被 baseline 覆盖，只跑 V999。
  // B：history 已在 V66，V01–V66 被校验为已应用，同样只跑 V999。
  lib.flywayMigrate({ container: BASELINE, baselineVersion, locations: NEXT_DIR });
  lib.flywayMigrate({ container: CHAIN, baselineVersion: 20, locations: NEXT_DIR });
  for (const [name, container] of [
    ["A", BASELINE],
    ["B", CHAIN],
  ]) {
    const last = lib.scalar(
      container,
      "SELECT version FROM flyway_schema_history WHERE success=1 ORDER BY installed_rank DESC LIMIT 1"
    );
    const applied = Number(
      lib.scalar(container, "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='t_baseline_verify_next'")
    );
    if (applied !== 1 || last !== NEXT_VERSION) {
      throw new Error(`${name} 未正确应用后续迁移：末条=V${last}，验证表=${applied}`);
    }
    if (name === "B") {
      const legacy = Number(
        lib.scalar(CHAIN, "SELECT COUNT(*) FROM t_dispatch_event_outbox WHERE event_id='baseline-verify-legacy'")
      );
      if (legacy !== 1) {
        throw new Error("后续迁移把存量业务记录洗掉了（baseline-verify-legacy 不见了）");
      }
    }
    console.log(`    ${name} 末条=V${last}，后续迁移表已建`);
  }

  console.log("[6/6] 通过：空库基线与历史链结构一致，且都能应用同一份后续迁移");
  if (KEEP) {
    console.log(`    --keep：容器 ${BASELINE} / ${CHAIN} 保留`);
  } else {
    lib.assertCleanup([BASELINE, CHAIN]);
    fs.rmSync(NEXT_DIR, { recursive: true, force: true });
  }
}

try {
  main();
} catch (error) {
  console.error(`\n[FAIL] ${error.message}`);
  if (!KEEP) {
    lib.assertCleanup([BASELINE, CHAIN]);
    fs.rmSync(NEXT_DIR, { recursive: true, force: true });
  }
  process.exit(1);
}
