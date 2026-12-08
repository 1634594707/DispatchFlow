-- P1-01：地图发布版本要能被"内容摘要"驱动，而不是人工填的数字。
--
-- 原来的 t_map_data_version 只有 road_node_count / road_segment_count / station_count /
-- building_block_count 四个计数和一个人工传入的 checksum，发布接口允许调用方自己报版本号与
-- 指纹 —— 于是"改了方向还是同一版"在库里根本查不出来（改方向不改计数）。
-- 本次补三列：围栏条数（受理判据的一半在围栏上）、摘要覆盖范围（事后能解释这一版算了什么）、
-- 以及按发布时间取"上一版"的索引（回滚要用）。
ALTER TABLE `t_map_data_version`
    ADD COLUMN `geofence_count` int NOT NULL DEFAULT 0 COMMENT '可派单围栏条数（摘要覆盖）' AFTER `building_block_count`,
    ADD COLUMN `charging_pile_count` int NOT NULL DEFAULT 0 COMMENT '充电桩条数（摘要覆盖）' AFTER `geofence_count`,
    ADD COLUMN `swap_cabinet_count` int NOT NULL DEFAULT 0 COMMENT '换电柜条数（摘要覆盖）' AFTER `charging_pile_count`,
    ADD COLUMN `digest_scope` varchar(128) COLLATE utf8mb4_general_ci DEFAULT NULL
        COMMENT '内容摘要覆盖范围（如 nodes+segments+geofences+stations+buildings）' AFTER `checksum`,
    MODIFY COLUMN `checksum` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL
        COMMENT '内容摘要 SHA-256（MapContentDigest：节点/路段/围栏/站点/楼块逐字段规范化后哈希）',
    ADD INDEX `idx_park_published` (`park_id`, `published_at`);
