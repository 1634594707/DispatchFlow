# SQL 目录说明

先看目录导航，再决定改哪里：

```text
back/sql/
├── baseline/     新库唯一结构入口（schema.sql + VERSION + manifest.json）
├── migrations/   存量库升级链（V01–V67，只追加）
├── seed/         园区数据源（数据包的输入）
├── legacy/       旧初始化脚本的历史补丁（不再执行）
└── README.md     本文件
```

| 目录 | 用途 | 谁在用 | 可以改吗 |
| --- | --- | --- | --- |
| `baseline/` | 空库唯一结构入口：`schema.sql` + `VERSION` + `manifest.json` | 全新部署、本地/演示/发布包 | 只允许由生成脚本重建 |
| `migrations/` | 存量库升级链：V01–V67 已冻结 | 已有 Flyway history 的实例 | **不允许修改已应用文件** |
| `seed/` | 园区地理当前态（供数据包构建/对账） | 数据包与校验脚本 | 按业务键 upsert，不写运行态 |
| `legacy/` | 旧初始化脚本手动执行的 V13b/V20b 补丁 | 仅基线重建/历史链校验 | 只读归档，不再执行 |

## 为什么保留 67 个历史版本

V01–V67 是历史实例真实应用过的 Flyway 链，校验和已经写进各实例的
`flyway_schema_history`。**删掉、合并或改名都会让存量实例启动时报
`Migration checksum mismatch`**。所以它们保留为“归档链”，只有存量库升级时才执行；
全新数据库只跑 `baseline/schema.sql` 这一份结构文件，不会重放这 67 个版本。

`legacy/` 里的 V13b、V20b 不是合法 Flyway 命名，从未进过 history，只被旧初始化
脚本在 Flyway 之前手动执行。它们的内容已经包含在基线里；保留原文件只是为了让
`build-baseline.js` / `verify-baseline.js` 能重建完整历史链，Flyway 不会扫描该目录。

## 迁移分段索引

日常只有两种读法：新库/查当前结构只看 `baseline/schema.sql`；老库升级由 Flyway
自动执行，不需要逐个读迁移。要查某个版本做了什么，先按下面的分段定位：

| 版本段 | 主题 | 说明 |
| --- | --- | --- |
| V01–V20 | 初始结构与基础域 | 订单、调度、Outbox、园区、站点、泊位、车辆、管理员。空库不再重放，统一由 `baseline/` 提供 |
| V21–V32 | 园区地理与站点 | 围栏、站台、路网、移动演示。这段反复修坐标，是后来把地理内容改成数据包的直接原因 |
| V33–V47 | 调度、路网与运行态清理 | 异常聚合、配送区、真实路网、导航模型；V45–V47 是历史数据重置，只对存量库有意义 |
| V48–V63 | 一致性与可观测性 | 车辆园区范围、Outbox 租约、订单幂等、决策快照、候选漏斗、保留期索引、历史列/注释清理 |
| V64–V67 | 近期结构演进 | 任意坐标下单、删除配送区、品牌中性化、个人历史索引 |

## 新改动怎么命名（2026-12-04 起）

不要再写 `V68__xxx.sql` 这种裸序号。新迁移统一用 **UTC 日期 + 当日序号 + 小写下划线描述**：

```text
V2026.12.04.01__add_dispatch_task_retry_index.sql
V2026.12.04.02__add_order_owner_history_index.sql
```

- 版本号可排序、跨团队不撞号，和 Flyway 的 `V<version>__<description>.sql` 兼容；
- 一个文件只做一件事，描述写“动词 + 对象”，例如 `add_` / `drop_` / `backfill_`；
- 描述只用 `[a-z0-9_]`，不要中文、空格和临时词（`fix`、`tmp`、`test`）；
- 数据类变更（园区、站点、路网）走 `deploy/data-packs/`，不要塞进迁移；
- 已应用的迁移永远只读，改错用新迁移修。

`scripts/db/check-migration-names.js` 会拒绝 V67 之后的裸序号文件名，CI/评审前可先跑：

```bash
node scripts/db/check-migration-names.js
```

## 改完迁移之后

```bash
node scripts/db/build-baseline.js      # 重建 baseline/schema.sql、VERSION、manifest
node scripts/db/verify-baseline.js     # 基线 vs 历史链结构指纹 + 后续迁移验收
node scripts/db/write-pack-manifests.js
```

`baseline/VERSION` 会打进后端 jar；三份 Compose 不再写死基线版本。K8s 仍从
`db-baseline-version` ConfigMap 注入。存量库升级继续走 `migrations/`，不执行
`baseline/schema.sql`（它包含 `DROP TABLE`，只用于空库）。
