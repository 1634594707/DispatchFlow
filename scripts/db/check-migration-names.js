"use strict";

// 迁移文件命名守卫：V01–V67 是已冻结的历史链；V67 之后必须使用
// V<UTC 日期>.<当日序号>__<小写下划线描述>.sql，例如：
//   V2026.12.04.01__add_dispatch_task_retry_index.sql
//
//   node scripts/db/check-migration-names.js
//
// 目的：避免继续堆 V68、V69 这种裸序号，也避免中文/空格/临时词进入迁移名。

const fs = require("fs");
const path = require("path");

const REPO_ROOT = path.resolve(__dirname, "..", "..");
const MIGRATIONS_DIR = path.join(REPO_ROOT, "back", "sql", "migrations");
const LEGACY_MAX = 67;
const DATE_STYLE = /^V(\d{4})\.(\d{2})\.(\d{2})\.(\d{2})__[a-z0-9_]+\.sql$/;

function legacyVersion(name) {
  const match = /^V(\d+)[a-z]?__/.exec(name);
  return match ? Number(match[1]) : null;
}

function main() {
  const failures = [];
  const files = fs.readdirSync(MIGRATIONS_DIR).filter((name) => name.endsWith(".sql")).sort();
  for (const name of files) {
    const version = legacyVersion(name);
    if (version !== null && version <= LEGACY_MAX) continue;
    const match = DATE_STYLE.exec(name);
    if (!match) {
      failures.push(`${name}：V${LEGACY_MAX} 之后的新迁移必须使用 V<YYYY.MM.DD.NN>__<snake_case>.sql`);
      continue;
    }
    const [, year, month, day, seq] = match;
    const date = new Date(Date.UTC(Number(year), Number(month) - 1, Number(day)));
    if (date.getUTCFullYear() !== Number(year) || date.getUTCMonth() !== Number(month) - 1
      || date.getUTCDate() !== Number(day)) {
      failures.push(`${name}：日期 ${year}-${month}-${day} 不存在`);
    }
    if (Number(seq) < 1) {
      failures.push(`${name}：当日序号必须从 01 开始`);
    }
  }

  if (failures.length === 0) {
    console.log(`OK: ${files.length} 个迁移文件命名合规（V01–V${LEGACY_MAX} 为冻结历史，之后使用日期版本）`);
    return 0;
  }
  for (const failure of failures) console.error(`[FAIL] ${failure}`);
  console.error("\n命名规范见 back/sql/README.md。");
  return 1;
}

process.exit(main());
