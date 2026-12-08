# 迁移目录

这里只放 Flyway 能识别的、**不可变**的版本迁移。V01–V67 已冻结，V67 之后使用日期版本。

不要逐个读这 67 个文件：

- 当前结构看 [`../baseline/schema.sql`](../baseline/schema.sql)；
- 各版本段解决什么问题看 [`../README.md`](../README.md) 的「迁移分段索引」；
- 存量库升级由 Flyway 按版本自动执行，人只需要确认目标版本和变更说明。

修改规则：

- 已应用的迁移永远只读，改错用新迁移修，否则 `flyway.validate` 会报 checksum mismatch；
- 新迁移命名 `V<YYYY.MM.DD.NN>__<snake_case>.sql`，由 `scripts/db/check-migration-names.js` 守卫；
- 迁移只做 DDL；园区、站点、路网和演示数据走 `deploy/data-packs/`。

`V13b`/`V20b` 不在这个目录：它们不符合 Flyway 命名，是旧初始化脚本在 Flyway 之前
手动执行的历史补丁，归档在 [`../legacy/`](../legacy/)。
