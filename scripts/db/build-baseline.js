"use strict";

// 生成空库唯一结构基线：起一次性 MySQL 8.4 → 灌 V01–V20 → Flyway 跑到最新 → 导出纯结构 SQL。
//
//   node scripts/db/build-baseline.js
//   node scripts/db/build-baseline.js --keep   # 保留容器，便于进去查
//
// 产物：
//   back/sql/baseline/schema.sql       只有 DDL（含 DROP TABLE IF EXISTS），不含 flyway_schema_history
//   back/sql/baseline/manifest.json    源版本、生成提交、校验和、生成命令
//
// 为什么导出时排除 flyway_schema_history：空库第一次启动由后端 Flyway 以
// FLYWAY_BASELINE_VERSION=<最新版本> 建基线记录；如果基线 SQL 自己带一张空的 history 表，
// Flyway 会认为"历史存在"，不再 baseline，转身重放 V21+ ⇒ Table already exists。
// 存量库有完整 history，不受这条影响。

const crypto = require("crypto");
const fs = require("fs");
const path = require("path");
const lib = require("./lib");

const CONTAINER = process.env.BASELINE_BUILD_CONTAINER || "fsd-baseline-build";
const KEEP = process.argv.includes("--keep");

function git(args) {
  const result = lib.run("git", args, { cwd: lib.REPO_ROOT, allowFailure: true, stdio: "ignore" });
  return result.status === 0 ? (result.stdout || "").trim() : "";
}

function main() {
  console.log("[1/6] 起一次性 MySQL 8.4");
  lib.ensureNetwork();
  lib.startMysql(CONTAINER);

  console.log("[2/6] 应用 V01–V20 前置迁移");
  const preCount = lib.applyPreFlyway(CONTAINER);

  console.log("[3/6] Flyway 应用 V21–最新");
  lib.flywayMigrate({ container: CONTAINER, baselineVersion: 20, locations: lib.MIGRATIONS_DIR });
  const lastVersion = lib.scalar(
    CONTAINER,
    "SELECT version FROM flyway_schema_history WHERE success=1 ORDER BY installed_rank DESC LIMIT 1"
  );
  if (!lastVersion) throw new Error("flyway_schema_history 没有成功记录");
  console.log(`    当前版本：V${lastVersion}`);

  console.log("[4/6] 导出结构");
  const dump = lib.dumpSchema(CONTAINER);
  const mysqlVersion = lib.scalar(CONTAINER, "SELECT VERSION()");
  const commit = git(["rev-parse", "--short", "HEAD"]) || "unknown";
  const dirty = git(["status", "--porcelain"]) ? "dirty" : "clean";

  const header = [
    "-- DispatchFlow 空库结构基线（single source of truth for empty databases）",
    "-- 由 scripts/db/build-baseline.js 生成，请勿手工编辑；后续结构变更必须通过新的 Flyway 迁移交付。",
    `-- 源迁移：back/sql/migrations V01–V${lastVersion}；前置 V01–V20 共 ${preCount} 个文件（含 legacy/ 的 V13b/V20b），其余由 Flyway 应用`,
    `-- 生成环境：MySQL ${mysqlVersion} / Flyway 10.10.0 / 提交 ${commit} (${dirty})`,
    "-- 校验和与生成命令见 back/sql/baseline/manifest.json",
    "-- 空库入口：MySQL 容器的 /docker-entrypoint-initdb.d，或 mysql fsd_core < schema.sql",
    "-- 存量库不要执行本文件：继续使用历史迁移链与 Flyway 升级入口。",
    "",
  ].join("\n");

  fs.mkdirSync(lib.BASELINE_DIR, { recursive: true });
  const content = `${header}${dump}\n`;
  fs.writeFileSync(lib.BASELINE_FILE, content, "utf8");
  // 后端在未显式设置 FLYWAY_BASELINE_VERSION 时读取这份文件；
  // 三份 Compose 不再各写一个数字，下一次重建基线不会与部署入口分叉。
  fs.writeFileSync(path.join(lib.BASELINE_DIR, "VERSION"), `${lastVersion}\n`, "utf8");

  console.log("[5/6] 写入 manifest");
  const manifest = {
    pack: "dispatchflow-schema-baseline",
    schemaVersion: Number(lastVersion),
    createdAt: new Date().toISOString(),
    source: {
      migrations: "back/sql/migrations",
      legacy: "back/sql/legacy",
      preFlywayCount: preCount,
      migrationFileCount: fs.readdirSync(lib.MIGRATIONS_DIR).filter((name) => name.endsWith(".sql")).length,
      commit: `${commit}${dirty === "dirty" ? " (dirty worktree)" : ""}`,
    },
    generator: {
      command: "node scripts/db/build-baseline.js",
      mysql: mysqlVersion,
      flyway: "10.10.0",
    },
    file: "back/sql/baseline/schema.sql",
    sizeBytes: Buffer.byteLength(content, "utf8"),
    sha256: crypto.createHash("sha256").update(content, "utf8").digest("hex"),
  };
  fs.writeFileSync(
    path.join(lib.BASELINE_DIR, "manifest.json"),
    `${JSON.stringify(manifest, null, 2)}\n`,
    "utf8"
  );

  console.log("[6/6] 完成");
  console.log(`    文件：${path.relative(lib.REPO_ROOT, lib.BASELINE_FILE)}`);
  console.log(`    版本：V${lastVersion}，大小：${manifest.sizeBytes} B，sha256：${manifest.sha256}`);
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
