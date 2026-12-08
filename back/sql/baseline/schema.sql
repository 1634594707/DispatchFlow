-- DispatchFlow 空库结构基线（single source of truth for empty databases）
-- 由 scripts/db/build-baseline.js 生成，请勿手工编辑；后续结构变更必须通过新的 Flyway 迁移交付。
-- 源迁移：back/sql/migrations V01–V67；前置 V01–V20 共 22 个文件（含 legacy/ 的 V13b/V20b），其余由 Flyway 应用
-- 生成环境：MySQL 8.4.13 / Flyway 10.10.0 / 提交 unknown (clean)
-- 校验和与生成命令见 back/sql/baseline/manifest.json
-- 空库入口：MySQL 容器的 /docker-entrypoint-initdb.d，或 mysql fsd_core < schema.sql
-- 存量库不要执行本文件：继续使用历史迁移链与 Flyway 升级入口。

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;
DROP TABLE IF EXISTS `t_admin_session`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_admin_session` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `token` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '会话令牌',
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `expires_at` datetime NOT NULL COMMENT '过期时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_token` (`token`),
  KEY `idx_user_id` (`user_id`),
  KEY `idx_expires_at` (`expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='管理后台会话表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_admin_user`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_admin_user` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `username` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '登录用户名',
  `password_hash` varchar(128) COLLATE utf8mb4_general_ci NOT NULL COMMENT '密码哈希',
  `totp_secret` varchar(128) COLLATE utf8mb4_general_ci DEFAULT NULL,
  `totp_enabled` tinyint NOT NULL DEFAULT '0',
  `display_name` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '显示名称',
  `role` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT '角色: VIEWER/OPERATOR/ADMIN',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'ACTIVE' COMMENT '状态: ACTIVE/DISABLED',
  `last_login_at` datetime DEFAULT NULL COMMENT '最后登录时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_username` (`username`),
  KEY `idx_role_status` (`role`,`status`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='管理后台用户表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_battery_swap_cabinet`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_battery_swap_cabinet` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '园区ID',
  `cabinet_code` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '换电柜编码',
  `cabinet_name` varchar(128) COLLATE utf8mb4_general_ci NOT NULL COMMENT '换电柜名称',
  `coord_x` decimal(12,4) NOT NULL COMMENT 'X坐标',
  `coord_y` decimal(12,4) NOT NULL COMMENT 'Y坐标',
  `slot_count` int NOT NULL DEFAULT '4' COMMENT '槽位数',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/INACTIVE',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_park_cabinet_code` (`park_id`,`cabinet_code`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='换电柜';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_battery_swap_session`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_battery_swap_session` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `vehicle_id` bigint NOT NULL COMMENT '车辆ID',
  `cabinet_id` bigint NOT NULL COMMENT '换电柜ID',
  `park_id` bigint NOT NULL COMMENT '园区ID',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT 'IN_PROGRESS/COMPLETED/CANCELLED',
  `started_at` datetime NOT NULL COMMENT '开始时间',
  `finished_at` datetime DEFAULT NULL COMMENT '结束时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_vehicle_status` (`vehicle_id`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='换电会话';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_building_block`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_building_block` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '所属园区ID',
  `block_code` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '建筑/障碍物编码（园区内唯一）',
  `block_name` varchar(128) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '建筑/障碍物名称',
  `block_type` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'BUILDING' COMMENT '类型：BUILDING/WALL/RIVER/GREENBELT/CONSTRUCTION/PARKING_OBSTACLE/GATEHOUSE',
  `polygon_geojson` json NOT NULL COMMENT 'Polygon GeoJSON（GCJ-02 坐标系，外环逆时针）',
  `centroid_lng` decimal(12,7) DEFAULT NULL COMMENT '中心经度（GCJ-02，便于查询）',
  `centroid_lat` decimal(12,7) DEFAULT NULL COMMENT '中心纬度（GCJ-02，便于查询）',
  `source` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'OSM' COMMENT '数据来源：OSM/MANUAL/SURVEY/AERIAL',
  `map_version_id` bigint DEFAULT NULL COMMENT '关联地图数据版本ID（t_map_data_version.id）',
  `valid_from` datetime DEFAULT NULL COMMENT '生效起始时间（NULL=永久）',
  `valid_until` datetime DEFAULT NULL COMMENT '生效结束时间（NULL=永久有效）',
  `is_hard_forbidden` tinyint NOT NULL DEFAULT '1' COMMENT '是否硬禁行（1=车辆包络不得进入；0=仅警告）',
  `default_expansion_buffer_meters` decimal(5,2) NOT NULL DEFAULT '0.50' COMMENT '默认膨胀缓冲（米），按车辆宽度/朝向额外膨胀',
  `height_meters` decimal(6,2) DEFAULT NULL COMMENT '建筑物高度（米），用于限高检查',
  `gate_code` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '关联门禁编码（block_type=GATEHOUSE 时）',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE/DEPRECATED/SUPERSEDED',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_park_block_code` (`park_id`,`block_code`),
  KEY `idx_park_type` (`park_id`,`block_type`),
  KEY `idx_park_status` (`park_id`,`status`),
  KEY `idx_map_version` (`map_version_id`)
) ENGINE=InnoDB AUTO_INCREMENT=8 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='建筑物与障碍物 Polygon 表（真实几何，非近似矩形）';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_charging_pile`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_charging_pile` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '所属园区ID',
  `pile_code` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '充电桩编码',
  `pile_name` varchar(128) COLLATE utf8mb4_general_ci NOT NULL COMMENT '充电桩名称',
  `parking_slot_id` bigint NOT NULL COMMENT '绑定车位ID',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'FREE' COMMENT '状态: FREE/OCCUPIED/RESERVED/CHARGING/FAULT',
  `occupied_vehicle_id` bigint DEFAULT NULL COMMENT '当前占用车辆ID',
  `max_power_kw` decimal(8,2) DEFAULT NULL COMMENT '额定功率(kW)',
  `entry_node_code` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '进站点（充电区入口道路节点编码）',
  `exit_node_code` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '出站点（充电区出口道路节点编码；与 entry 不同则需单向循环）',
  `plug_type` varchar(32) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '充电枪类型：CCS2/GB_T_DC/CHAOJI/AC_GENERIC/WIRELESS',
  `reservation_state` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'FREE' COMMENT '预约状态：FREE/RESERVED/CHARGING/FAULT',
  `estimated_release_at` datetime DEFAULT NULL COMMENT '预计释放时间（用于调度成本与排队估算）',
  `sort_order` int NOT NULL DEFAULT '0' COMMENT '排序',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_park_pile_code` (`park_id`,`pile_code`),
  UNIQUE KEY `uk_parking_slot` (`parking_slot_id`),
  KEY `idx_park_pile_status` (`park_id`,`status`),
  KEY `idx_pile_occupied_vehicle` (`occupied_vehicle_id`)
) ENGINE=InnoDB AUTO_INCREMENT=2103 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='充电桩表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_charging_session`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_charging_session` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '园区ID',
  `vehicle_id` bigint NOT NULL COMMENT '车辆ID',
  `charging_pile_id` bigint DEFAULT NULL COMMENT '充电桩ID',
  `parking_slot_id` bigint DEFAULT NULL COMMENT '车位ID',
  `session_status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/COMPLETED',
  `start_soc` int NOT NULL COMMENT '开始SOC',
  `end_soc` int DEFAULT NULL COMMENT '结束SOC',
  `start_time` datetime NOT NULL COMMENT '开始时间',
  `end_time` datetime DEFAULT NULL COMMENT '结束时间',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  KEY `idx_vehicle_status` (`vehicle_id`,`session_status`),
  KEY `idx_park_start_time` (`park_id`,`start_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='充电会话表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_dispatch_automation_rule`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_dispatch_automation_rule` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '园区ID',
  `rule_name` varchar(128) COLLATE utf8mb4_general_ci NOT NULL COMMENT '规则名称',
  `condition_type` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '条件类型',
  `condition_value` varchar(128) COLLATE utf8mb4_general_ci NOT NULL COMMENT '条件值',
  `action_type` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '动作类型',
  `action_params_json` text COLLATE utf8mb4_general_ci COMMENT '动作参数',
  `enabled` tinyint NOT NULL DEFAULT '1' COMMENT '是否启用',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_park_enabled` (`park_id`,`enabled`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='IF-THEN自动化规则';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_dispatch_automation_rule_audit`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_dispatch_automation_rule_audit` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `rule_id` bigint NOT NULL COMMENT '规则ID',
  `action` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT 'CREATE/UPDATE/DELETE/ENABLE/DISABLE',
  `operator` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '操作人',
  `detail` varchar(512) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '详情',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_rule_created` (`rule_id`,`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='规则变更审计';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_dispatch_decision_snapshot`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_dispatch_decision_snapshot` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '园区ID',
  `task_id` bigint DEFAULT NULL COMMENT '调度任务ID（派单时可能尚未生成）',
  `order_id` bigint DEFAULT NULL COMMENT '订单ID',
  `order_no` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '订单号（便于人工核对）',
  `policy_id` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '命中的决策策略标识，如 RULE',
  `policy_version` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '策略版本，用于影子对照与回滚定位',
  `shadow_policy_id` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '影子策略标识，NULL=本单未跑影子',
  `shadow_policy_version` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '影子策略版本',
  `shadow_winner_code` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '影子策略的 top-1 车辆编码',
  `shadow_agreed` tinyint DEFAULT NULL COMMENT 'top-1 是否与在位策略一致：1 是 0 否 NULL 未跑',
  `shadow_regret` decimal(14,4) DEFAULT NULL COMMENT '影子选择按在位策略标尺的分差（≥0，越小越可晋级）',
  `profile_id` bigint DEFAULT NULL COMMENT '命中的策略档案ID，NULL 表示走 YAML 默认',
  `profile_type` varchar(16) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '档案类型 PRODUCTION/EXPERIMENT',
  `gray_bucket` int DEFAULT NULL COMMENT '稳定分桶号 0-99',
  `experiment_side` tinyint DEFAULT NULL COMMENT '0=生产侧 1=实验侧',
  `candidate_total` int NOT NULL DEFAULT '0' COMMENT '进入打分的候选车数',
  `fresh_telemetry_count` int DEFAULT NULL COMMENT '遥测未过期的候选车数',
  `soc_eligible_count` int DEFAULT NULL COMMENT 'SOC 与硬条件通过的候选车数',
  `soc_chain_eligible_count` int DEFAULT NULL COMMENT '全链路 SOC（取-送-回桩）通过的候选车数',
  `reachable_count` int DEFAULT NULL COMMENT '路网可达的候选车数',
  `candidate_evaluated` int NOT NULL DEFAULT '0' COMMENT '完成打分并有分数的候选车数',
  `candidates_json` text COLLATE utf8mb4_general_ci COMMENT '候选清单与分项分数（top-N，含车辆/距离/SOC/加分/总分）',
  `winner_vehicle_id` bigint DEFAULT NULL COMMENT '最终选中车辆ID',
  `winner_vehicle_code` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '最终选中车辆编码',
  `winner_score` decimal(14,4) DEFAULT NULL COMMENT '选中车总分',
  `runner_up_score` decimal(14,4) DEFAULT NULL COMMENT '次优车总分',
  `score_gap` decimal(14,4) DEFAULT NULL COMMENT '选中与次优的分差（含并列=0）',
  `tie_count` int DEFAULT NULL COMMENT '与本单最优同分的候选数',
  `match_algorithm` varchar(32) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '撮合算法标识 GREEDY/HUNGARIAN',
  `road_graph_version` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '路网图版本（缓存键/节点路段计数指纹）',
  `fail_reason` varchar(32) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '派单失败原因，成功为 NULL',
  `duration_micros` bigint DEFAULT NULL COMMENT '选车决策耗时（微秒）',
  `confidence` decimal(6,4) DEFAULT NULL COMMENT '决策置信度，学习/Jev 策略用',
  `generated_at` datetime NOT NULL COMMENT '决策发生时间（业务时间，非写入时间）',
  `remark` varchar(512) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '决策解释原文',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  KEY `idx_snapshot_task` (`task_id`),
  KEY `idx_snapshot_order` (`order_id`),
  KEY `idx_snapshot_park_time` (`park_id`,`generated_at`),
  KEY `idx_snapshot_policy_time` (`policy_id`,`generated_at`),
  KEY `idx_snapshot_fail_time` (`fail_reason`,`generated_at`),
  KEY `idx_snapshot_shadow_time` (`shadow_policy_id`,`generated_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='派单决策快照表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_dispatch_event_outbox`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_dispatch_event_outbox` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Primary key ID',
  `event_id` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT 'Event unique ID',
  `event_type` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT 'Event type',
  `business_key` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT 'Business key',
  `payload` json NOT NULL COMMENT 'Serialized payload',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT 'PENDING/PUBLISHED/FAILED',
  `retry_count` int NOT NULL DEFAULT '0' COMMENT 'Retry count',
  `last_error` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT 'Last publish error',
  `next_retry_time` datetime DEFAULT NULL COMMENT 'Next retry time',
  `claim_token` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT 'Current publisher lease token',
  `claimed_at` datetime DEFAULT NULL COMMENT 'Lease acquisition time',
  `lease_until` datetime DEFAULT NULL COMMENT 'Lease expiry time',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT 'Updated at',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_event_id` (`event_id`),
  KEY `idx_status_next_retry_time` (`status`,`next_retry_time`),
  KEY `idx_event_type_created_at` (`event_type`,`created_at`),
  KEY `idx_outbox_processing_lease` (`status`,`lease_until`),
  KEY `idx_outbox_status_created_at` (`status`,`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Dispatch event outbox';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_dispatch_exception_record`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_dispatch_exception_record` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `task_id` bigint DEFAULT NULL COMMENT '调度任务ID',
  `order_id` bigint DEFAULT NULL COMMENT '订单ID',
  `vehicle_id` bigint DEFAULT NULL COMMENT '车辆ID',
  `exception_type` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT '异常类型',
  `exception_status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT '异常处理状态',
  `exception_msg` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '异常说明',
  `severity` varchar(16) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'WARN' COMMENT 'INFO/WARN/ERROR/CRITICAL',
  `occur_time` datetime NOT NULL COMMENT '异常发生时间',
  `resolved_time` datetime DEFAULT NULL COMMENT '处理完成时间',
  `escalated_at` datetime DEFAULT NULL COMMENT 'OPEN timeout escalated to ADMIN',
  `resolver_id` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '处理人ID',
  `resolve_remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '处理备注',
  `resolve_action` varchar(32) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT 'REASSIGN/MARK_FAILED/CLOSE/VEHICLE_OFFLINE',
  `agg_count` int NOT NULL DEFAULT '1' COMMENT '聚合计数: 同一车辆同类异常聚合次数',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_task_id` (`task_id`),
  KEY `idx_order_id` (`order_id`),
  KEY `idx_exception_type_status` (`exception_type`,`exception_status`),
  KEY `idx_occur_time` (`occur_time`),
  KEY `idx_exception_status_occur_time` (`exception_status`,`occur_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='调度异常记录表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_dispatch_pause_state`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_dispatch_pause_state` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '园区ID；0 = 全局暂停档（所有园区一并暂停）',
  `is_paused` tinyint NOT NULL DEFAULT '0' COMMENT '是否暂停派单（1=暂停，0=正常）',
  `pause_reason` varchar(128) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '暂停原因',
  `paused_by` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '暂停操作人',
  `paused_at` datetime DEFAULT NULL COMMENT '暂停时间',
  `resumed_at` datetime DEFAULT NULL COMMENT '恢复时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_park` (`park_id`)
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='暂停派单全局开关';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_dispatch_route`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_dispatch_route` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '园区ID',
  `route_code` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '线路编码',
  `route_name` varchar(128) COLLATE utf8mb4_general_ci NOT NULL COMMENT '线路名称',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/INACTIVE',
  `service_start_time` time DEFAULT NULL COMMENT '运营开始',
  `service_end_time` time DEFAULT NULL COMMENT '运营结束',
  `required_vehicle_type` varchar(32) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '所需车型',
  `max_concurrent_tasks` int DEFAULT NULL COMMENT '最大并发任务数',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_park_route_code` (`park_id`,`route_code`),
  KEY `idx_park_status` (`park_id`,`status`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='调度线路';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_dispatch_route_station`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_dispatch_route_station` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `route_id` bigint NOT NULL COMMENT '线路ID',
  `station_id` bigint NOT NULL COMMENT '站点ID',
  `sequence_no` int NOT NULL COMMENT '顺序号',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_route_station` (`route_id`,`station_id`),
  KEY `idx_route_seq` (`route_id`,`sequence_no`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='线路站点顺序';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_dispatch_strategy_change_log`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_dispatch_strategy_change_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `profile_id` bigint NOT NULL COMMENT '策略ID',
  `profile_name` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '策略名称',
  `change_type` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT 'CREATE/UPDATE/ACTIVATE/DEACTIVATE',
  `operator_name` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '操作人',
  `change_summary` varchar(512) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '变更摘要',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_profile_created` (`profile_id`,`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='策略变更日志';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_dispatch_strategy_profile`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_dispatch_strategy_profile` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `profile_name` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '策略名称',
  `profile_type` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'PRODUCTION' COMMENT 'PRODUCTION/EXPERIMENT',
  `active_flag` tinyint NOT NULL DEFAULT '0' COMMENT '是否当前生效',
  `gray_percent` int NOT NULL DEFAULT '0' COMMENT '灰度流量百分比 0-100',
  `park_id` bigint DEFAULT NULL COMMENT '适用园区，空表示全局',
  `weight_distance` decimal(10,4) NOT NULL DEFAULT '1.0000' COMMENT '距离权重',
  `weight_soc_margin` decimal(10,4) NOT NULL DEFAULT '0.1500' COMMENT '电量惩罚权重',
  `weight_plugged_standby_bonus` decimal(10,4) NOT NULL DEFAULT '80.0000' COMMENT '插枪待命奖励',
  `min_assignable_soc` int NOT NULL DEFAULT '30' COMMENT '最低可派 SOC',
  `full_soc` int NOT NULL DEFAULT '100' COMMENT '满电 SOC',
  `energy_recovery_mode` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'CHARGE' COMMENT 'CHARGE/SWAP/AUTO',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_active_park` (`active_flag`,`park_id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='派车策略配置';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_dispatch_task`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_dispatch_task` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `task_no` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '调度任务号',
  `order_id` bigint NOT NULL COMMENT '订单ID',
  `vehicle_id` bigint DEFAULT NULL COMMENT '车辆ID',
  `dispatch_type` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT '派单方式',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT '任务状态',
  `fail_reason_code` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '失败原因编码',
  `fail_reason_msg` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '失败原因说明',
  `assign_time` datetime DEFAULT NULL COMMENT '派单时间',
  `start_time` datetime DEFAULT NULL COMMENT '执行开始时间',
  `finish_time` datetime DEFAULT NULL COMMENT '执行完成时间',
  `peak_mode_at_finish` varchar(32) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT 'NORMAL/PEAK at task completion',
  `manual_flag` tinyint NOT NULL DEFAULT '0' COMMENT '是否人工处理任务',
  `retry_count` int NOT NULL DEFAULT '0' COMMENT '重试次数',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_task_no` (`task_no`),
  UNIQUE KEY `uk_order_id` (`order_id`),
  KEY `idx_order_id` (`order_id`),
  KEY `idx_vehicle_id` (`vehicle_id`),
  KEY `idx_status_created_at` (`status`,`created_at`),
  KEY `idx_task_pool_status` (`deleted`,`status`,`updated_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='调度任务表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_dispatch_task_operate_log`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_dispatch_task_operate_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `task_id` bigint NOT NULL COMMENT '调度任务ID',
  `operate_type` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT '操作类型',
  `before_status` varchar(32) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '变更前状态',
  `after_status` varchar(32) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '变更后状态',
  `operator_type` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT '操作人类型',
  `operator_id` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '操作人ID',
  `operator_name` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '操作人名称',
  `operate_remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '操作备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_task_id_created_at` (`task_id`,`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='调度任务操作日志表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_energy_forecast`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_energy_forecast` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '园区ID',
  `station_id` bigint NOT NULL COMMENT '站点ID',
  `station_code` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '站点编码（便于人工核对）',
  `forecast_date` date NOT NULL COMMENT '预测日期',
  `hour_of_day` int NOT NULL COMMENT '预测小时（0-23）',
  `demand_p50` decimal(10,4) NOT NULL DEFAULT '0.0000' COMMENT '补能需求 P50（次/小时）',
  `demand_p90` decimal(10,4) NOT NULL DEFAULT '0.0000' COMMENT '补能需求 P90 上界（次/小时）',
  `pressure_p95` decimal(10,4) NOT NULL DEFAULT '0.0000' COMMENT '滑动窗口 P95 到站压力峰值',
  `sample_count` int NOT NULL DEFAULT '0' COMMENT '训练样本数（可追溯性）',
  `model_version` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '模型版本/轮次标识',
  `generated_at` datetime NOT NULL COMMENT '预测生成时间（超期后视为失效）',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_park_station_slot` (`park_id`,`station_id`,`forecast_date`,`hour_of_day`,`model_version`),
  KEY `idx_park_slot` (`park_id`,`forecast_date`,`hour_of_day`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='站点补能需求预测结果表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_external_api_key`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_external_api_key` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `key_name` varchar(128) COLLATE utf8mb4_general_ci NOT NULL COMMENT '密钥名称',
  `api_key` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT 'API Key',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DISABLED',
  `rate_limit_per_minute` int NOT NULL DEFAULT '120' COMMENT '每分钟限流',
  `total_calls` bigint NOT NULL DEFAULT '0' COMMENT '累计调用次数',
  `rate_limit_hits` bigint NOT NULL DEFAULT '0' COMMENT '限流触发次数',
  `last_used_at` datetime DEFAULT NULL COMMENT '最后使用时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_api_key` (`api_key`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='外部系统 API Key';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_field_ops_ticket`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_field_ops_ticket` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `exception_id` bigint NOT NULL,
  `assignee_user_id` bigint NOT NULL,
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/IN_PROGRESS/DONE',
  `notes` varchar(512) COLLATE utf8mb4_general_ci DEFAULT NULL,
  `created_by` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_assignee_status` (`assignee_user_id`,`status`),
  KEY `idx_exception_id` (`exception_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='现场运维工单';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_fleet_telemetry_point`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_fleet_telemetry_point` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `vehicle_id` bigint NOT NULL COMMENT '车辆ID',
  `park_id` bigint DEFAULT NULL COMMENT '园区ID',
  `coord_x` decimal(12,4) NOT NULL COMMENT 'X坐标',
  `coord_y` decimal(12,4) NOT NULL COMMENT 'Y坐标',
  `soc` int DEFAULT NULL COMMENT '电量',
  `recorded_at` datetime NOT NULL COMMENT '记录时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_vehicle_recorded` (`vehicle_id`,`recorded_at`),
  KEY `idx_telemetry_recorded_at` (`recorded_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='车队遥测历史点';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_map_data_version`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_map_data_version` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '所属园区ID',
  `version_code` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '版本编码（如 PARK-MAP-2026Q3-v1）',
  `version_label` varchar(128) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '版本名称（如 园区试点-2026Q3）',
  `road_node_count` int NOT NULL DEFAULT '0' COMMENT '路网节点数量',
  `road_segment_count` int NOT NULL DEFAULT '0' COMMENT '路网路段数量',
  `station_count` int NOT NULL DEFAULT '0' COMMENT '站点数量',
  `building_block_count` int NOT NULL DEFAULT '0' COMMENT '建筑物障碍块数量',
  `published_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发布时间',
  `published_by` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '发布人',
  `is_active` tinyint NOT NULL DEFAULT '0' COMMENT '是否当前激活版本（1=是）',
  `checksum` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '数据指纹（SHA-256 of nodes+segments+buildings）',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_park_version` (`park_id`,`version_code`),
  KEY `idx_park_active` (`park_id`,`is_active`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='地图数据版本表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_order`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_order` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `order_no` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '订单号',
  `external_order_no` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '外部订单号',
  `source_type` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT '订单来源',
  `biz_type` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT '业务类型',
  `park_id` bigint DEFAULT NULL COMMENT '所属园区ID',
  `route_id` bigint DEFAULT NULL COMMENT '绑定调度线路',
  `pickup_point_id` bigint DEFAULT NULL COMMENT '取货站点ID；与 pickup_lng/lat 二选一，站点退化为常用点',
  `dropoff_point_id` bigint DEFAULT NULL COMMENT '送货站点ID；与 dropoff_lng/lat 二选一',
  `pickup_lng` decimal(10,6) DEFAULT NULL COMMENT '取货点 GCJ-02 经度（用户下单原始坐标，非吸附后）',
  `pickup_lat` decimal(10,6) DEFAULT NULL COMMENT '取货点 GCJ-02 纬度',
  `dropoff_lng` decimal(10,6) DEFAULT NULL COMMENT '送货点 GCJ-02 经度（用户下单原始坐标，非吸附后）',
  `dropoff_lat` decimal(10,6) DEFAULT NULL COMMENT '送货点 GCJ-02 纬度',
  `pickup_node_code` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '取货点吸附到的可派单路网节点（派单端点，t_road_node.node_code）',
  `dropoff_node_code` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '送货点吸附到的可派单路网节点',
  `pickup_snap_meters` decimal(8,2) DEFAULT NULL COMMENT '取货点吸附距离（米）；受理时量得，用于校准吸附半径',
  `dropoff_snap_meters` decimal(8,2) DEFAULT NULL COMMENT '送货点吸附距离（米）',
  `priority` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT '优先级',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT '订单状态',
  `dispatch_task_id` bigint DEFAULT NULL COMMENT '关联调度任务ID',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_by` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '创建人',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  `weight` decimal(10,2) DEFAULT NULL COMMENT '货物重量(kg)',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_no` (`order_no`),
  KEY `idx_external_order_no` (`external_order_no`),
  KEY `idx_park_id` (`park_id`),
  KEY `idx_status_created_at` (`status`,`created_at`),
  KEY `idx_dispatch_task_id` (`dispatch_task_id`),
  KEY `idx_created_by_deleted_id` (`created_by`,`deleted`,`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='订单表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_order_idempotency`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_order_idempotency` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `idempotency_key` varchar(128) COLLATE utf8mb4_general_ci NOT NULL COMMENT '客户端幂等键',
  `request_hash` char(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '请求语义字段 SHA-256 指纹',
  `park_id` bigint DEFAULT NULL COMMENT '园区ID',
  `status` varchar(16) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'PROCESSING' COMMENT '状态：PROCESSING/COMPLETED',
  `order_id` bigint DEFAULT NULL COMMENT '订单ID',
  `task_id` bigint DEFAULT NULL COMMENT '调度任务ID',
  `response_snapshot` text COLLATE utf8mb4_general_ci COMMENT '首次成功响应 JSON 快照',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_idempotency_key` (`idempotency_key`),
  KEY `idx_park_id_created_at` (`park_id`,`created_at`),
  KEY `idx_idempotency_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='订单创建幂等记录表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_park`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_park` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_code` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '园区编码',
  `park_name` varchar(128) COLLATE utf8mb4_general_ci NOT NULL COMMENT '园区名称',
  `map_width` int DEFAULT NULL COMMENT '地图宽度(px)',
  `map_height` int DEFAULT NULL COMMENT '地图高度(px)',
  `min_zoom` int DEFAULT NULL COMMENT '最小缩放',
  `max_zoom` int DEFAULT NULL COMMENT '最大缩放',
  `vehicle_speed_px_per_second` decimal(10,2) DEFAULT NULL COMMENT '仿真车速(px/s)',
  `center_lng` decimal(10,6) DEFAULT NULL COMMENT '地图中心经度 GCJ-02',
  `center_lat` decimal(10,6) DEFAULT NULL COMMENT '地图中心纬度 GCJ-02',
  `anchor_lng` decimal(10,6) DEFAULT NULL COMMENT '坐标转换锚点经度（GCJ-02）',
  `anchor_lat` decimal(10,6) DEFAULT NULL COMMENT '坐标转换锚点纬度（GCJ-02）',
  `park_width_meters` decimal(10,2) DEFAULT NULL COMMENT '园区真实宽度（米）',
  `park_height_meters` decimal(10,2) DEFAULT NULL COMMENT '园区真实高度（米）',
  `scenario_code` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '场景编码（如 PARK_PILOT）',
  `map_provider` varchar(32) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '地图提供商: AMAP 等',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'ACTIVE' COMMENT '状态: ACTIVE/INACTIVE',
  `default_flag` tinyint NOT NULL DEFAULT '0' COMMENT '是否默认园区',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_park_code` (`park_code`),
  KEY `idx_status_default` (`status`,`default_flag`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='园区表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_park_geofence`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_park_geofence` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '园区ID',
  `fence_code` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '围栏编码',
  `fence_name` varchar(128) COLLATE utf8mb4_general_ci NOT NULL COMMENT '围栏名称',
  `fence_type` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'BOUNDARY' COMMENT 'BOUNDARY=越界告警, RESTRICTED=禁入告警',
  `response_level` varchar(20) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'WARN' COMMENT '响应级别：INFO=仅日志, WARN=告警不升级, BLOCK=触发紧急停车',
  `buffer_meters` decimal(10,2) NOT NULL DEFAULT '15.00' COMMENT 'GPS 缓冲距离（米），用于 GEOFENCE_EXIT 边界容差',
  `polygon_json` json NOT NULL COMMENT 'GCJ-02 多边形 [[lng,lat],...]',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/INACTIVE',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_park_fence_code` (`park_id`,`fence_code`),
  KEY `idx_park_status` (`park_id`,`status`)
) ENGINE=InnoDB AUTO_INCREMENT=7 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='园区地理围栏';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_parking_slot`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_parking_slot` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '所属园区ID',
  `slot_code` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '车位编码',
  `slot_name` varchar(128) COLLATE utf8mb4_general_ci NOT NULL COMMENT '车位名称',
  `slot_type` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'STANDBY' COMMENT '车位类型: STANDBY/CHARGING_ONLY',
  `facing_direction` varchar(8) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '车位朝向：NORTH/SOUTH/EAST/WEST/NE/NW/SE/SW',
  `entry_node_code` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '进站节点编码',
  `exit_node_code` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '出站节点编码',
  `blocking_main_road` tinyint NOT NULL DEFAULT '0' COMMENT '是否阻塞主路（1=是，禁止长时间占用）',
  `coord_x` decimal(12,4) NOT NULL COMMENT '园区坐标X',
  `coord_y` decimal(12,4) NOT NULL COMMENT '园区坐标Y',
  `coord_lng` decimal(10,6) DEFAULT NULL COMMENT 'GCJ-02 经度',
  `coord_lat` decimal(10,6) DEFAULT NULL COMMENT 'GCJ-02 纬度',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'FREE' COMMENT '状态: FREE/OCCUPIED/RESERVED/CHARGING/FAULT',
  `occupied_vehicle_id` bigint DEFAULT NULL COMMENT '当前占用车辆ID',
  `sort_order` int NOT NULL DEFAULT '0' COMMENT '排序',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_park_slot_code` (`park_id`,`slot_code`),
  KEY `idx_park_status` (`park_id`,`status`),
  KEY `idx_occupied_vehicle` (`occupied_vehicle_id`)
) ENGINE=InnoDB AUTO_INCREMENT=1103 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='车位表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_peak_mode_state`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_peak_mode_state` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '园区ID',
  `mode` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL/PEAK',
  `template_code` varchar(64) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'DAILY' COMMENT '预案模板',
  `schedule_cron` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '定时 cron',
  `schedule_end_cron` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '高峰结束 cron',
  `last_schedule_peak_at` datetime DEFAULT NULL COMMENT '上次高峰 cron 触发',
  `last_schedule_end_at` datetime DEFAULT NULL COMMENT '上次结束 cron 触发',
  `enabled_at` datetime DEFAULT NULL COMMENT '启用时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_park_id` (`park_id`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='高峰模式状态';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_report_history`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_report_history` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `report_type` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT 'PDF / CSV',
  `report_name` varchar(256) COLLATE utf8mb4_general_ci NOT NULL COMMENT '文件名/报表名称',
  `dataset` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT 'CSV dataset 类型',
  `period` varchar(16) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '时间周期',
  `date` date DEFAULT NULL COMMENT 'PDF 日报日期',
  `park_id` bigint DEFAULT NULL COMMENT '园区 ID',
  `file_size_bytes` bigint DEFAULT NULL COMMENT '文件大小',
  `generated_by` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '生成人',
  `generated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '生成时间',
  PRIMARY KEY (`id`),
  KEY `idx_generated_at` (`generated_at` DESC),
  KEY `idx_report_type` (`report_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='报表历史记录';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_report_schedule`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_report_schedule` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `park_id` bigint DEFAULT NULL COMMENT 'NULL=全园区',
  `cron_expression` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT 'Spring cron',
  `recipients` varchar(512) COLLATE utf8mb4_general_ci NOT NULL COMMENT '逗号分隔邮箱',
  `enabled` tinyint NOT NULL DEFAULT '1',
  `last_sent_at` datetime DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='定时报表邮件';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_road_node`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_road_node` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '所属园区ID',
  `node_code` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '路网节点编码',
  `coord_x` decimal(12,4) NOT NULL COMMENT '园区坐标X',
  `coord_y` decimal(12,4) NOT NULL COMMENT '园区坐标Y',
  `coord_lng` decimal(12,7) DEFAULT NULL COMMENT 'GCJ-02 经度',
  `coord_lat` decimal(12,7) DEFAULT NULL COMMENT 'GCJ-02 纬度',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'ACTIVE' COMMENT '状态: ACTIVE/DISABLED',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_park_node_code` (`park_id`,`node_code`),
  KEY `idx_park_status` (`park_id`,`status`)
) ENGINE=InnoDB AUTO_INCREMENT=3156 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='路网节点表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_road_node_component`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_road_node_component` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '园区ID',
  `node_code` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '路网节点编码',
  `component_id` int NOT NULL COMMENT '分量编号（按规模降序，1 = 最大分量）',
  `component_size` int NOT NULL COMMENT '该分量节点数',
  `is_largest` tinyint NOT NULL DEFAULT '0' COMMENT '1 = 属于最大连通分量，可作为派单/落位子集',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_park_node` (`park_id`,`node_code`),
  KEY `idx_component` (`park_id`,`component_id`),
  KEY `idx_largest` (`park_id`,`is_largest`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='路网节点连通分量（可派子集与断点记录）';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_road_segment`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_road_segment` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '所属园区ID',
  `from_node_code` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '起点节点编码',
  `to_node_code` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '终点节点编码',
  `direction` varchar(20) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'BIDIRECTIONAL' COMMENT '方向：BIDIRECTIONAL=双向, FORWARD=仅正向, REVERSE=仅反向',
  `connecting_park_id` bigint DEFAULT NULL COMMENT '跨园区连接段的对端园区ID（NULL=园内路段）',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'ACTIVE' COMMENT '状态: ACTIVE/DISABLED',
  `speed_limit_kmh` int DEFAULT '15' COMMENT '限速 km/h',
  `congestion_level` int NOT NULL DEFAULT '0' COMMENT '拥堵等级 0-3',
  `width_meters` decimal(6,2) DEFAULT NULL COMMENT '道路可行驶宽度（米），用于车辆外接矩形碰撞检查',
  `road_class` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'SECONDARY' COMMENT '道路等级：HIGHWAY/ARTERIAL/SECONDARY/SERVICE_ROAD/PEDESTRIAN/FIRE_LANE',
  `access_state` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'DRIVABLE' COMMENT '通行语义：DRIVABLE/PEDESTRIAN_ONLY/SERVICE_ONLY/RESTRICTED/BLOCKED/NO_STOP/LOADING_ONLY/CHARGING_ACCESS',
  `polyline_geojson` json DEFAULT NULL COMMENT '道路中心线 GeoJSON LineString（GCJ-02），NULL 表示用 from/to 节点连线',
  `allowed_vehicle_types` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '允许车辆类型（逗号分隔，NULL=全部；如 SMALL_TRUCK,DELIVERY_BOT）',
  `turn_restriction` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'NONE' COMMENT '转向限制：NONE/NO_LEFT/NO_RIGHT/NO_U_TURN/NO_STRAIGHT',
  `gate_code` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '关联门禁/闸机/消防通道编码（NULL=无门禁）',
  `block_reason` varchar(128) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '临时封路原因（施工/事故/活动/消防管控）',
  `blocked_from` datetime DEFAULT NULL COMMENT '封路起始时间（NULL=未封路或永久）',
  `blocked_until` datetime DEFAULT NULL COMMENT '封路结束时间（NULL=永久或未封路）',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_park_segment` (`park_id`,`from_node_code`,`to_node_code`),
  KEY `idx_park_segment_status` (`park_id`,`status`)
) ENGINE=InnoDB AUTO_INCREMENT=4187 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='路网边表（无向，服务层双向建图）';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_route_audit`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_route_audit` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `route_id` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '路线ID（UUID 或业务编码）',
  `task_id` bigint DEFAULT NULL COMMENT '关联任务ID',
  `vehicle_id` bigint DEFAULT NULL COMMENT '关联车辆ID',
  `park_id` bigint NOT NULL COMMENT '所属园区ID',
  `map_version_id` bigint DEFAULT NULL COMMENT '地图数据版本ID',
  `map_version_code` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '地图版本编码（冗余）',
  `route_mode` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'REAL_ROAD' COMMENT '路线模式: REAL_ROAD/STRAIGHT_LINE。SCHEMATIC 已停用(Java 侧字面量与枚举均已清, §13.70 ③); 本表实测 0 行',
  `source` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'LOCAL_GRAPH' COMMENT '路线来源：AMAP/LOCAL_GRAPH/STRAIGHT_LINE',
  `origin_lng` decimal(12,7) NOT NULL COMMENT '起点经度（GCJ-02）',
  `origin_lat` decimal(12,7) NOT NULL COMMENT '起点纬度（GCJ-02）',
  `destination_lng` decimal(12,7) NOT NULL COMMENT '终点经度（GCJ-02）',
  `destination_lat` decimal(12,7) NOT NULL COMMENT '终点纬度（GCJ-02）',
  `planned_polyline` json DEFAULT NULL COMMENT '规划路线 polyline（GCJ-02 坐标点数组）',
  `actual_polyline` json DEFAULT NULL COMMENT '实际轨迹 polyline（运行后回填）',
  `planned_length_meters` decimal(10,2) DEFAULT NULL COMMENT '规划路线长度（米）',
  `actual_length_meters` decimal(10,2) DEFAULT NULL COMMENT '实际轨迹长度（米）',
  `deviation_meters` decimal(10,2) DEFAULT NULL COMMENT '最大偏航距离（米）',
  `reroute_count` int NOT NULL DEFAULT '0' COMMENT '重规划次数',
  `collision_checked` tinyint NOT NULL DEFAULT '0' COMMENT '是否经过碰撞校验（1=是）',
  `crosses_building` tinyint NOT NULL DEFAULT '0' COMMENT '是否穿越建筑（1=是）',
  `crosses_river` tinyint NOT NULL DEFAULT '0' COMMENT '是否穿越河道（1=是）',
  `unreachable_reason` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '不可达原因编码（RouteUnreachableReason）',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'PLANNED' COMMENT '状态：PLANNED/EXECUTING/COMPLETED/FAILED/DEVIATED',
  `planned_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '规划时间',
  `executed_at` datetime DEFAULT NULL COMMENT '执行开始时间',
  `completed_at` datetime DEFAULT NULL COMMENT '完成时间',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_route_id` (`route_id`),
  KEY `idx_task` (`task_id`),
  KEY `idx_vehicle` (`vehicle_id`),
  KEY `idx_park_status` (`park_id`,`status`),
  KEY `idx_planned_at` (`planned_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='路线审计表（规划 vs 实际对比）';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_route_health_metric`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_route_health_metric` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '所属园区ID',
  `metric_code` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '指标编码：EMPTY_ROAD_NETWORK/DISCONNECTED/NOT_SNAPPED/OFF_ROAD/CROSSES_BUILDING/STRAIGHT_LINE_FALLBACK/RESERVATION_CONFLICT',
  `metric_value` decimal(10,2) NOT NULL DEFAULT '0.00' COMMENT '指标值（次数或百分比）',
  `metric_detail` json DEFAULT NULL COMMENT '指标详情（结构化 JSON）',
  `recorded_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '记录时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_park_metric_time` (`park_id`,`metric_code`,`recorded_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='路线健康指标表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_station`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_station` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '所属园区ID',
  `station_code` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '站点编码',
  `station_name` varchar(128) COLLATE utf8mb4_general_ci NOT NULL COMMENT '站点名称',
  `station_type` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT '站点类型: PICKUP/DROPOFF/GENERAL',
  `coord_x` decimal(12,4) NOT NULL COMMENT '园区坐标X',
  `coord_y` decimal(12,4) NOT NULL COMMENT '园区坐标Y',
  `coord_lng` decimal(10,6) DEFAULT NULL COMMENT 'GCJ-02 经度',
  `coord_lat` decimal(10,6) DEFAULT NULL COMMENT 'GCJ-02 纬度',
  `area` varchar(32) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '区域标识',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'ACTIVE' COMMENT '状态: ACTIVE/INACTIVE',
  `sort_order` int NOT NULL DEFAULT '0' COMMENT '排序',
  `capacity_limit` int DEFAULT NULL COMMENT '枢纽/缓冲容量上限，NULL=不限',
  `service_hours` varchar(32) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '服务时间窗，如 06:00-22:00 / 24h',
  `avg_service_seconds` int DEFAULT NULL COMMENT '平均服务时长（秒），用于 ETA 估算',
  `anchor_node_code` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '站点接入的道路节点编码（吸附到 road_node.node_code）；NULL=未配置，需现场核验',
  `service_direction` varchar(20) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'BIDIRECTIONAL' COMMENT '车辆到站服务方向：FORWARD/REVERSE/BIDIRECTIONAL',
  `allowed_vehicle_types` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '允许服务的车辆类型（逗号分隔，NULL=全部）',
  `unreachable_reason` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '不可达原因：ROAD_CLOSED/NO_SERVICE_POSITION/VEHICLE_TYPE_NOT_ALLOWED/CAPACITY_FULL/MAINTENANCE/OFFLINE/GATE_CLOSED/OUT_OF_RANGE',
  `unreachable_until` datetime DEFAULT NULL COMMENT '不可达失效时间（NULL=永久或正常）',
  `station_confidence` varchar(2) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'C' COMMENT '站点可信度：A=公开POI核验/B=候选待核验/C=合成点',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_park_station_code` (`park_id`,`station_code`),
  KEY `idx_park_id_type` (`park_id`,`station_type`,`status`)
) ENGINE=InnoDB AUTO_INCREMENT=517 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='园区站点表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_station_service_position`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_station_service_position` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `station_id` bigint NOT NULL COMMENT '所属站点ID',
  `position_code` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '服务位编码（站内唯一）',
  `position_name` varchar(128) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '服务位名称',
  `coord_lng` decimal(12,7) DEFAULT NULL COMMENT '服务位经度（GCJ-02）',
  `coord_lat` decimal(12,7) DEFAULT NULL COMMENT '服务位纬度（GCJ-02）',
  `coord_x` decimal(12,4) DEFAULT NULL COMMENT '示意图坐标X（向后兼容）',
  `coord_y` decimal(12,4) DEFAULT NULL COMMENT '示意图坐标Y（向后兼容）',
  `access_node_code` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '接入道路节点编码',
  `service_direction` varchar(20) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'BIDIRECTIONAL' COMMENT '服务方向：FORWARD/REVERSE/BIDIRECTIONAL',
  `stop_heading` decimal(6,2) DEFAULT NULL COMMENT '到站车头朝向（度，0=北，顺时针；NULL=不限制）',
  `enter_direction` varchar(16) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '进入方向：FORWARD/REVERSE/LEFT/RIGHT',
  `leave_direction` varchar(16) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '离开方向：FORWARD/REVERSE/LEFT/RIGHT',
  `allowed_vehicle_types` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '允许车辆类型（逗号分隔，NULL=全部）',
  `capacity_limit` int NOT NULL DEFAULT '1' COMMENT '服务位容量（同时停靠车辆数）',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE/OCCUPIED/RESERVED/MAINTENANCE/OUT_OF_SERVICE',
  `reserved_vehicle_id` bigint DEFAULT NULL COMMENT '当前预约车辆ID',
  `reserved_until` datetime DEFAULT NULL COMMENT '预约保留至（超时自动释放）',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_station_position` (`station_id`,`position_code`),
  KEY `idx_access_node` (`access_node_code`),
  KEY `idx_status` (`status`),
  KEY `idx_reserved_vehicle` (`reserved_vehicle_id`)
) ENGINE=InnoDB AUTO_INCREMENT=32 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='站点服务位子表（一个站点可配置多个服务位）';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_station_service_position_reservation`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_station_service_position_reservation` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `position_id` bigint NOT NULL COMMENT '服务位ID',
  `station_id` bigint NOT NULL COMMENT '所属站点ID（冗余，便于查询）',
  `vehicle_id` bigint NOT NULL COMMENT '预约车辆ID',
  `task_id` bigint DEFAULT NULL COMMENT '关联任务ID',
  `reservation_type` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'LOCK' COMMENT '类型：LOCK（瞬时锁）/RESERVATION（预约）',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE/RELEASED/EXPIRED/CANCELLED',
  `reserved_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '预约时间',
  `expires_at` datetime DEFAULT NULL COMMENT '预约失效时间（NULL=永久锁定）',
  `released_at` datetime DEFAULT NULL COMMENT '实际释放时间',
  `release_reason` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '释放原因：COMPLETED/TIMEOUT/CANCELLED/REASSIGN',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_position_active` (`position_id`,`status`),
  KEY `idx_vehicle_active` (`vehicle_id`,`status`),
  KEY `idx_station_active` (`station_id`,`status`),
  KEY `idx_expires_at` (`expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='服务位预约/锁定记录';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_traffic_pause_zone`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_traffic_pause_zone` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint NOT NULL COMMENT '园区ID（NULL 归一化为 0）',
  `min_x` double NOT NULL COMMENT '矩形左下角 X',
  `min_y` double NOT NULL COMMENT '矩形左下角 Y',
  `max_x` double NOT NULL COMMENT '矩形右上角 X',
  `max_y` double NOT NULL COMMENT '矩形右上角 Y',
  `label` varchar(128) COLLATE utf8mb4_general_ci NOT NULL DEFAULT '管制区' COMMENT '管制区标签',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_park_id` (`park_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='交通管制暂停区（真相表，Redis 为 TTL 缓存）';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_user_alert_setting`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_user_alert_setting` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `rules_json` text COLLATE utf8mb4_general_ci NOT NULL COMMENT '告警规则JSON',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_id` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='用户告警规则';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_vehicle`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_vehicle` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `park_id` bigint DEFAULT NULL COMMENT '所属园区ID',
  `vehicle_code` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '车辆编码',
  `vehicle_name` varchar(128) COLLATE utf8mb4_general_ci NOT NULL COMMENT '车辆名称',
  `vehicle_type` varchar(32) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '车辆类型',
  `link_mode` varchar(16) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'SIM' COMMENT '接入模式 SIM/REAL',
  `vda_manufacturer` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT 'VDA5050 manufacturer',
  `vda_serial_number` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT 'VDA5050 serialNumber',
  `vda_interface_name` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'uagv/v2' COMMENT 'VDA5050 interfaceName',
  `online_status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT '在线状态',
  `dispatch_status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT '调度状态',
  `current_task_id` bigint DEFAULT NULL COMMENT '当前任务ID',
  `current_order_id` bigint DEFAULT NULL COMMENT '当前订单ID',
  `current_latitude` decimal(10,6) DEFAULT NULL COMMENT '当前纬度',
  `current_longitude` decimal(10,6) DEFAULT NULL COMMENT '当前经度',
  `battery_level` int DEFAULT NULL COMMENT '电量百分比',
  `last_report_time` datetime DEFAULT NULL COMMENT '最后上报时间',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  `max_load_capacity` int DEFAULT NULL COMMENT '最大载重(kg)',
  `width_cm` int DEFAULT NULL COMMENT '车辆宽度（厘米），用于道路宽度可用性检查',
  `length_cm` int DEFAULT NULL COMMENT '车辆长度（厘米）',
  `height_cm` int DEFAULT NULL COMMENT '车辆高度（厘米），用于限高检查',
  `turning_radius_m` decimal(5,2) DEFAULT NULL COMMENT '最小转弯半径（米），用于窄路/急弯过滤',
  `allowed_road_classes` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '允许道路等级（逗号分隔，NULL=全部；如 ARTERIAL,SECONDARY）',
  `max_speed_kmh` int DEFAULT NULL COMMENT '最大速度（km/h），用于 ETA 估算',
  `current_speed_kmh` decimal(5,2) DEFAULT NULL COMMENT '当前速度（km/h），运行态上报',
  `current_heading` decimal(6,2) DEFAULT NULL COMMENT '当前车头朝向（度，0=北，顺时针）',
  `manual_override` tinyint NOT NULL DEFAULT '0' COMMENT '人工接管状态（1=人工接管，0=自动）',
  `emergency_mode` tinyint NOT NULL DEFAULT '0' COMMENT '紧急模式（1=紧急停车，0=正常）',
  `safety_buffer_meters` decimal(4,2) NOT NULL DEFAULT '0.50' COMMENT '安全缓冲（米），车辆包络膨胀，用于碰撞检查',
  `current_map_version_id` bigint DEFAULT NULL COMMENT '当前地图数据版本ID（关联 t_map_data_version.id）',
  `current_load` int DEFAULT '0' COMMENT '当前载重(kg)',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_vehicle_code` (`vehicle_code`),
  KEY `idx_online_dispatch_status` (`online_status`,`dispatch_status`),
  KEY `idx_current_task_id` (`current_task_id`),
  KEY `idx_dispatch_status_online_status` (`dispatch_status`,`online_status`),
  KEY `idx_vda_identity` (`vda_manufacturer`,`vda_serial_number`),
  KEY `idx_vehicle_park_id` (`park_id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='车辆表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_vehicle_command`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_vehicle_command` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `vehicle_id` bigint NOT NULL COMMENT '车辆ID',
  `task_id` bigint NOT NULL COMMENT '调度任务ID',
  `order_id` bigint NOT NULL COMMENT '订单ID',
  `command_type` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT '指令类型',
  `command_status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT '指令状态',
  `payload_json` text COLLATE utf8mb4_general_ci NOT NULL COMMENT '指令载荷JSON',
  `fail_reason` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '失败原因',
  `issued_at` datetime NOT NULL COMMENT '下发时间',
  `delivered_at` datetime DEFAULT NULL COMMENT '车端拉取时间',
  `acked_at` datetime DEFAULT NULL COMMENT '确认时间',
  `failed_at` datetime DEFAULT NULL COMMENT '失败时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_vehicle_status_issued` (`vehicle_id`,`command_status`,`issued_at`),
  KEY `idx_task_id` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='车端指令表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_vehicle_credential`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_vehicle_credential` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `vehicle_id` bigint NOT NULL COMMENT '车辆ID',
  `api_key` varchar(128) COLLATE utf8mb4_general_ci NOT NULL COMMENT '车端 API Key',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'ACTIVE' COMMENT '状态',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_vehicle_id` (`vehicle_id`),
  UNIQUE KEY `uk_api_key` (`api_key`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='车端鉴权凭证';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_vehicle_maintenance`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_vehicle_maintenance` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `vehicle_id` bigint NOT NULL COMMENT '车辆ID',
  `maintenance_type` varchar(32) COLLATE utf8mb4_general_ci NOT NULL COMMENT '维护类型: ROUTINE/REPAIR/INSPECTION',
  `description` varchar(512) COLLATE utf8mb4_general_ci NOT NULL COMMENT '维护描述',
  `maintenance_at` datetime NOT NULL COMMENT '维护时间',
  `operator_name` varchar(64) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '操作人',
  `status` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'COMPLETED' COMMENT '状态: PLANNED/COMPLETED',
  `remark` varchar(255) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备注',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  KEY `idx_vehicle_maintenance_at` (`vehicle_id`,`maintenance_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='车辆维护记录表';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_webhook_delivery_log`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_webhook_delivery_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `subscription_id` bigint NOT NULL COMMENT '订阅ID',
  `event_type` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '事件类型',
  `business_key` varchar(128) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '业务键',
  `http_status` int DEFAULT NULL COMMENT 'HTTP状态码',
  `success` tinyint NOT NULL DEFAULT '0' COMMENT '是否成功',
  `attempt_no` int NOT NULL DEFAULT '1' COMMENT '尝试次数',
  `payload_summary` varchar(512) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT 'payload摘要',
  `error_message` varchar(512) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '错误信息',
  `delivered_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '投递时间',
  PRIMARY KEY (`id`),
  KEY `idx_sub_delivered` (`subscription_id`,`delivered_at`),
  KEY `idx_webhook_delivered_at` (`delivered_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Webhook投递日志';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_webhook_subscription`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_webhook_subscription` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `name` varchar(128) COLLATE utf8mb4_general_ci NOT NULL COMMENT '订阅名称',
  `callback_url` varchar(512) COLLATE utf8mb4_general_ci NOT NULL COMMENT '回调地址',
  `channel_type` varchar(32) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'GENERIC' COMMENT '渠道类型: GENERIC/WECHAT_BOT/DINGTALK_BOT/FEISHU_BOT',
  `secret_token` varchar(128) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '签名密钥',
  `event_types` varchar(512) COLLATE utf8mb4_general_ci NOT NULL COMMENT '事件类型，逗号分隔',
  `enabled` tinyint NOT NULL DEFAULT '1' COMMENT '是否启用',
  `failure_count` int NOT NULL DEFAULT '0' COMMENT '连续失败次数',
  `last_failure_at` datetime DEFAULT NULL COMMENT '最近一次投递失败时间，熔断冷却窗口的起点',
  `last_delivery_at` datetime DEFAULT NULL COMMENT '最后投递时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Webhook 订阅';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;


