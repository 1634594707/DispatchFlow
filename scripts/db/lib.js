"use strict";

// 迁移链基线工具的公共部分：起一次性 MySQL、按历史顺序灌迁移、跑 Flyway、读 schema 指纹。
// 之所以用 Node 而不是 bash：仓库里现有 .sh 只能在 Git Bash/WSL 下跑，而本机 WSL 不可用；
// Node 在 Windows 与 Linux 上都能直接执行 docker CLI，生成/校验基线不再依赖某台机器的 shell。

const { spawnSync } = require("child_process");
const fs = require("fs");
const os = require("os");
const path = require("path");

const REPO_ROOT = path.resolve(__dirname, "..", "..");
const MIGRATIONS_DIR = path.join(REPO_ROOT, "back", "sql", "migrations");
const LEGACY_DIR = path.join(REPO_ROOT, "back", "sql", "legacy");
const BASELINE_DIR = path.join(REPO_ROOT, "back", "sql", "baseline");
const BASELINE_FILE = path.join(BASELINE_DIR, "schema.sql");
const MYSQL_IMAGE = process.env.MYSQL_IMAGE || "mysql:8.4";
const FLYWAY_IMAGE = process.env.FLYWAY_IMAGE || "flyway/flyway:10.10-alpine";
const NETWORK = process.env.BASELINE_NETWORK || "fsd-baseline-net";
const MYSQL_ROOT_PASSWORD = "root";
const DATABASE = "fsd_core";

function log(message) {
  console.log(`  ${message}`);
}

function run(command, args, options = {}) {
  const result = spawnSync(command, args, { encoding: "utf8", ...options });
  if (result.error) throw result.error;
  if (result.status !== 0 && !options.allowFailure) {
    const detail = [result.stdout, result.stderr].filter(Boolean).join("\n").trim();
    throw new Error(`${command} ${args.join(" ")} 失败（exit=${result.status}）${detail ? `\n${detail}` : ""}`);
  }
  return result;
}

function docker(args, options = {}) {
  return run("docker", args, options);
}

function dockerPath(absolutePath) {
  return absolutePath.replace(/\\/g, "/");
}

function ensureNetwork() {
  const existing = docker(["network", "inspect", NETWORK], { allowFailure: true });
  if (existing.status !== 0) {
    docker(["network", "create", NETWORK], { stdio: "ignore" });
  }
}

function removeContainer(name) {
  docker(["rm", "-f", name], { allowFailure: true, stdio: "ignore" });
}

function startMysql(name) {
  removeContainer(name);
  docker(
    [
      "run",
      "-d",
      "--name",
      name,
      "--network",
      NETWORK,
      "-e",
      `MYSQL_ROOT_PASSWORD=${MYSQL_ROOT_PASSWORD}`,
      "-e",
      `MYSQL_DATABASE=${DATABASE}`,
      MYSQL_IMAGE,
      "--character-set-server=utf8mb4",
      "--collation-server=utf8mb4_general_ci",
    ],
    { stdio: "ignore" }
  );
  waitForMysql(name);
}

function waitForMysql(name) {
  for (let attempt = 1; attempt <= 90; attempt += 1) {
    const ping = docker(
      ["exec", name, "mysqladmin", "ping", "-h127.0.0.1", `-uroot`, `-p${MYSQL_ROOT_PASSWORD}`, "--silent"],
      { allowFailure: true, stdio: "ignore" }
    );
    if (ping.status === 0) {
      log(`MySQL ${name} 就绪（${attempt} 次探测）`);
      return;
    }
    Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0, 2000);
  }
  throw new Error(`等待 MySQL ${name} 就绪超时`);
}

function copyDirectory(source, container, target) {
  docker(["exec", container, "rm", "-rf", target], { stdio: "ignore", allowFailure: true });
  docker(["cp", source, `${container}:${target}`], { stdio: "ignore" });
}

// V01–V20 的挑选与顺序沿用历史初始化脚本（已从空库路径移除）：
// 先 V01..V09、再 V10..V19、最后 V13b、V20、V20b。
// V13b/V20b 不符合 Flyway 命名，从未进过 flyway_schema_history，因此放在 legacy/：
// 它们只用于重建历史链（V13b 依赖 V13 的列，插到 V14 前会报 1054）。
function preFlywayFiles() {
  const migrations = fs.readdirSync(MIGRATIONS_DIR).filter((name) => name.endsWith(".sql"));
  const legacy = fs.readdirSync(LEGACY_DIR).filter((name) => name.endsWith(".sql"));
  const pick = (pool, dir, pattern) => pool.filter((name) => pattern.test(name)).sort().map((name) => ({ name, dir }));
  const picked = [
    ...pick(migrations, MIGRATIONS_DIR, /^V0[1-9]__/),
    ...pick(migrations, MIGRATIONS_DIR, /^V1[0-9]__/),
    ...pick(legacy, LEGACY_DIR, /^V13b__/),
    ...pick(migrations, MIGRATIONS_DIR, /^V20__/),
    ...pick(legacy, LEGACY_DIR, /^V20b__/),
  ];
  if (picked.length < 20) {
    throw new Error(`V01–V20 只匹配到 ${picked.length} 个文件（应 ≥20），基线不会成立`);
  }
  return picked;
}

function applySql(container, sql, label) {
  const result = docker(
    [
      "exec",
      "-i",
      container,
      "mysql",
      "--default-character-set=utf8mb4",
      "-uroot",
      `-p${MYSQL_ROOT_PASSWORD}`,
      DATABASE,
    ],
    { input: sql, allowFailure: true }
  );
  if (result.status !== 0) {
    throw new Error(`应用 ${label} 失败：\n${result.stderr || result.stdout}`);
  }
}

function applyPreFlyway(container) {
  copyDirectory(MIGRATIONS_DIR, container, "/migrations");
  const files = preFlywayFiles();
  for (const { name, dir } of files) {
    const sql = fs.readFileSync(path.join(dir, name));
    applySql(container, sql, name);
  }
  log(`已应用前置迁移 ${files.length} 个（${files[0].name} … ${files[files.length - 1].name}）`);
  return files.length;
}

function flywayMigrate({ container, baselineVersion, locations, extraArgs = [] }) {
  const args = [
    "run",
    "--rm",
    "--network",
    NETWORK,
    "-v",
    `${dockerPath(locations)}:/flyway/sql:ro`,
    FLYWAY_IMAGE,
    `-url=jdbc:mysql://${container}:3306/${DATABASE}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai`,
    "-user=root",
    `-password=${MYSQL_ROOT_PASSWORD}`,
    "-locations=filesystem:/flyway/sql",
    ...(baselineVersion == null ? [] : [`-baselineVersion=${baselineVersion}`, "-baselineOnMigrate=true"]),
    ...extraArgs,
    "migrate",
  ];
  const result = docker(args, { allowFailure: true });
  if (result.status !== 0) {
    throw new Error(`Flyway migrate 失败：\n${result.stdout || ""}\n${result.stderr || ""}`);
  }
  return result;
}

function scalar(container, sql) {
  const result = docker(
    [
      "exec",
      "-i",
      container,
      "mysql",
      "--default-character-set=utf8mb4",
      "-N",
      "-B",
      "-uroot",
      `-p${MYSQL_ROOT_PASSWORD}`,
      DATABASE,
    ],
    { input: `${sql};`, allowFailure: true }
  );
  if (result.status !== 0) {
    throw new Error(`查询失败：${sql}\n${result.stderr || result.stdout}`);
  }
  return (result.stdout || "").trim();
}

function dumpSchema(container) {
  docker(
    [
      "exec",
      container,
      "sh",
      "-c",
      `mysqldump -uroot -p${MYSQL_ROOT_PASSWORD} --no-data --routines --triggers --skip-comments ` +
        `--set-gtid-purged=OFF --ignore-table=${DATABASE}.flyway_schema_history --single-transaction ${DATABASE} > /tmp/schema.sql`,
    ],
    { stdio: "ignore" }
  );
  const temp = path.join(os.tmpdir(), `fsd-schema-${Date.now()}.sql`);
  docker(["cp", `${container}:/tmp/schema.sql`, temp], { stdio: "ignore" });
  const content = fs.readFileSync(temp, "utf8").replace(/\r\n/g, "\n");
  fs.unlinkSync(temp);
  return content;
}

// 只比"结构"，不比数据；flyway_schema_history 是两条路径必然不同的一张表，显式排除。
function schemaFingerprint(container) {
  const sql = `
SELECT 'table', TABLE_NAME, IFNULL(ENGINE,''), IFNULL(TABLE_COLLATION,'')
FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME<>'flyway_schema_history'
UNION ALL
SELECT 'column', CONCAT(TABLE_NAME,'.',COLUMN_NAME), ORDINAL_POSITION,
       CONCAT(IFNULL(COLUMN_DEFAULT,'<null>'),'|',IS_NULLABLE,'|',COLUMN_TYPE,'|',
              IFNULL(CHARACTER_SET_NAME,''),'|',IFNULL(COLLATION_NAME,''),'|',EXTRA,'|',COLUMN_KEY)
FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME<>'flyway_schema_history'
UNION ALL
SELECT 'index', CONCAT(TABLE_NAME,'.',INDEX_NAME,'.',SEQ_IN_INDEX), IFNULL(COLUMN_NAME,'<expr>'),
       CONCAT(NON_UNIQUE,'|',INDEX_TYPE,'|',IFNULL(SUB_PART,''))
FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME<>'flyway_schema_history'
UNION ALL
SELECT 'constraint', CONCAT(TABLE_NAME,'.',CONSTRAINT_NAME), CONSTRAINT_TYPE, ''
FROM information_schema.TABLE_CONSTRAINTS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME<>'flyway_schema_history'
UNION ALL
SELECT 'fk', CONCAT(TABLE_NAME,'.',CONSTRAINT_NAME),
       CONCAT(REFERENCED_TABLE_NAME,'.',REFERENCED_COLUMN_NAME), ''
FROM information_schema.KEY_COLUMN_USAGE
WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME<>'flyway_schema_history' AND REFERENCED_TABLE_NAME IS NOT NULL
ORDER BY 1,2,3,4;`;
  const result = docker(
    [
      "exec",
      "-i",
      container,
      "mysql",
      "--default-character-set=utf8mb4",
      "-N",
      "-B",
      "-uroot",
      `-p${MYSQL_ROOT_PASSWORD}`,
      DATABASE,
    ],
    { input: sql, allowFailure: true }
  );
  if (result.status !== 0) {
    throw new Error(`读取 schema 指纹失败：\n${result.stderr || result.stdout}`);
  }
  return (result.stdout || "").trim();
}

function assertCleanup(names) {
  for (const name of names) removeContainer(name);
}

module.exports = {
  REPO_ROOT,
  MIGRATIONS_DIR,
  LEGACY_DIR,
  BASELINE_DIR,
  BASELINE_FILE,
  NETWORK,
  DATABASE,
  log,
  run,
  docker,
  ensureNetwork,
  removeContainer,
  startMysql,
  waitForMysql,
  copyDirectory,
  preFlywayFiles,
  applySql,
  applyPreFlyway,
  flywayMigrate,
  scalar,
  dumpSchema,
  schemaFingerprint,
  assertCleanup,
};
