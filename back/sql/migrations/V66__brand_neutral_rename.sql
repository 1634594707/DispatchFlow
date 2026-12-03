-- V66: 品牌中立化 —— 历史 DDL/DML 产出的 ZJF-* 编码与"找家纺"字样统一收敛为 PARK-* / 园区口径。
-- 幂等性：新库由 V21 起的迁移已直接产出 PARK-* 编码，下列 UPDATE 的 WHERE 过滤后零行命中；
--         旧库执行一遍即完成编码与名称迁移，重复执行零行命中。
-- 已部署环境注意：本版本同时重命名了 V21–V44 中多个历史迁移文件（Flyway 描述变更），
--         需先执行 `flyway repair` 修复校验和与描述后再应用本迁移。

-- 1. 园区：名称、场景编码、备注
UPDATE `t_park`
SET `park_name` = REPLACE(REPLACE(REPLACE(`park_name`, '找家纺网', '园区'), '找家纺', '园区'), '叠石桥', '园区'),
    `scenario_code` = 'PARK_PILOT',
    `remark` = REPLACE(`remark`, 'ZJF', 'PARK')
WHERE `park_name` LIKE '%找家纺%' OR `park_name` LIKE '%叠石桥%'
   OR `scenario_code` LIKE 'ZJF%' OR `remark` LIKE '%ZJF%';

-- 2. 围栏：编码前缀与名称
UPDATE `t_park_geofence`
SET `fence_code` = REPLACE(`fence_code`, 'ZJF-', 'PARK-'),
    `fence_name` = REPLACE(REPLACE(REPLACE(`fence_name`, '找家纺网', '园区'), '找家纺', '园区'), '叠石桥', '园区'),
    `remark` = REPLACE(`remark`, 'ZJF', 'PARK')
WHERE `fence_code` LIKE 'ZJF-%' OR `fence_name` LIKE '%找家纺%' OR `fence_name` LIKE '%叠石桥%'
   OR `remark` LIKE '%ZJF%';

-- 3. 站点（含充电站/换电柜站点行）：编码前缀、区域、名称、备注
UPDATE `t_station`
SET `station_code` = REPLACE(`station_code`, 'ZJF-', 'PARK-'),
    `area` = 'PARK',
    `station_name` = REPLACE(REPLACE(`station_name`, '找家纺网', '园区'), '找家纺', '园区'),
    `remark` = REPLACE(REPLACE(`remark`, '找家纺网', '园区'), '找家纺', '园区')
WHERE `station_code` LIKE 'ZJF-%' OR `area` = 'ZJF'
   OR `station_name` LIKE '%找家纺%' OR `remark` LIKE '%找家纺%';

-- 4. 车辆：编码前缀与名称
UPDATE `t_vehicle`
SET `vehicle_code` = REPLACE(`vehicle_code`, 'ZJF-', 'PARK-'),
    `vehicle_name` = REPLACE(`vehicle_name`, '找家纺短驳车', '无人配送车'),
    `remark` = REPLACE(`remark`, 'ZJF', 'PARK')
WHERE `vehicle_code` LIKE 'ZJF-%' OR `vehicle_name` LIKE '%找家纺%' OR `remark` LIKE '%ZJF%';

-- 5. 车位与充电桩：名称与备注
UPDATE `t_parking_slot`
SET `slot_name` = REPLACE(`slot_name`, '找家纺网基地车位', '调度基地车位'),
    `remark` = REPLACE(REPLACE(`remark`, '找家纺网', '园区'), '找家纺', '园区')
WHERE `slot_name` LIKE '%找家纺%' OR `remark` LIKE '%找家纺%';

UPDATE `t_charging_pile`
SET `pile_name` = REPLACE(`pile_name`, '找家纺网基地充电桩', '调度基地充电桩'),
    `remark` = REPLACE(REPLACE(`remark`, '找家纺网', '园区'), '找家纺', '园区')
WHERE `pile_name` LIKE '%找家纺%' OR `remark` LIKE '%找家纺%';
