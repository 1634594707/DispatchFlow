## 变更摘要

<!-- 说明这个 PR 解决什么问题，以及为什么采用当前方案。 -->

## 改动范围

- [ ] 后端 / 领域逻辑
- [ ] 前端 / 交互
- [ ] 数据库迁移或数据包
- [ ] 部署 / CI / 脚本
- [ ] 文档

## 验证方式

<!-- 列出实际执行过的命令和结果，不要只写“测试通过”。 -->

- [ ] `cd back && mvn -pl fsd-bootstrap -am test`
- [ ] `cd front && npm run build`
- [ ] `cd front && npm run test:e2e`（涉及前端流程时）
- [ ] `node scripts/db/check-migration-names.js`（涉及迁移时）
- [ ] 手动验证：

## 检查清单

- [ ] 没有提交真实密钥、令牌、证书或生产环境地址
- [ ] 新增迁移使用 `V<YYYY.MM.DD.NN>__<snake_case>.sql`，且没有修改已应用迁移
- [ ] 环境变量已在 `.env.example` / `.env.production` 中补齐占位说明
- [ ] 行为变更已同步 README / CHANGELOG / API 文档
- [ ] 改动保持聚焦，没有混入无关重构
