"use strict";

// 为 deploy/data-packs 下的每个数据包写 manifest（版本、schema 版本、文件校验和）。
// 数据包内容变更后必须重跑：node scripts/db/write-pack-manifests.js
//
// 为什么 manifest 里要有 schemaVersion：装载脚本会把它和 flyway_schema_history 的末条比较，
// 防止把 V64 才有的列写进只迁到 V60 的库，报出来却像"seed 写坏了"。

const crypto = require("crypto");
const fs = require("fs");
const path = require("path");

const REPO_ROOT = path.resolve(__dirname, "..", "..");
const PACKS_DIR = path.join(REPO_ROOT, "deploy", "data-packs");
const BASELINE_MANIFEST = path.join(REPO_ROOT, "back", "sql", "baseline", "manifest.json");
const PACK_VERSION = process.env.DATA_PACK_VERSION || "1.0.0";

const PACKS = [
  {
    name: "base",
    file: "base-data.sql",
    description: "默认管理员、园区、派车策略、自动化规则、状态与线路等基础记录",
  },
  {
    name: "park-default",
    file: "park-default.sql",
    description: "DEFAULT 园区当前态：围栏、路网、站点、泊位、充电桩、换电柜、补能站点",
  },
  {
    name: "demo-business",
    file: "demo-business.sql",
    description: "可选演示业务：12 单/10 任务/3 异常/4 报表历史，固定标识与时间",
  },
];

function sha256(file) {
  return crypto.createHash("sha256").update(fs.readFileSync(file)).digest("hex");
}

function readNormalized(file) {
  let content = fs.readFileSync(file);
  if (content.includes(0x0d)) {
    const text = content.toString("utf8").replace(/\r\n/g, "\n");
    fs.writeFileSync(file, text, "utf8");
    content = Buffer.from(text, "utf8");
    console.log(`  normalized CRLF -> LF: ${path.relative(REPO_ROOT, file)}`);
  }
  return content;
}

function main() {
  const baseline = JSON.parse(fs.readFileSync(BASELINE_MANIFEST, "utf8"));
  const schemaVersion = baseline.schemaVersion;
  const top = {
    packVersion: PACK_VERSION,
    schemaVersion,
    createdAt: new Date().toISOString(),
    loadOrder: PACKS.map((pack) => pack.name),
    packs: [],
  };

  for (const pack of PACKS) {
    const packDir = path.join(PACKS_DIR, pack.name);
    const file = path.join(packDir, pack.file);
    if (!fs.existsSync(file)) throw new Error(`缺少数据包文件 ${path.relative(REPO_ROOT, file)}`);
    const content = readNormalized(file);
    const manifest = {
      pack: pack.name,
      version: PACK_VERSION,
      schemaVersion,
      description: pack.description,
      file: pack.file,
      sizeBytes: content.length,
      sha256: crypto.createHash("sha256").update(content).digest("hex"),
      generatedAt: new Date().toISOString(),
    };
    fs.writeFileSync(path.join(packDir, "manifest.json"), `${JSON.stringify(manifest, null, 2)}\n`, "utf8");
    top.packs.push({
      name: pack.name,
      version: PACK_VERSION,
      path: `${pack.name}/${pack.file}`,
      sha256: manifest.sha256,
      sizeBytes: manifest.sizeBytes,
      description: pack.description,
    });
    console.log(`  ${pack.name}: ${manifest.sizeBytes} B  sha256=${manifest.sha256.slice(0, 16)}…`);
  }

  fs.writeFileSync(path.join(PACKS_DIR, "manifest.json"), `${JSON.stringify(top, null, 2)}\n`, "utf8");
  console.log(`  loadOrder: ${top.loadOrder.join(" → ")}  schemaVersion=V${schemaVersion}`);
}

main();
