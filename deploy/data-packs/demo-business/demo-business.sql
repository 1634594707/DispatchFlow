-- DispatchFlow demo business data pack（P0-02，可选）
-- 固定 12 笔订单 / 10 个任务 / 3 条异常 / 4 份报表历史，时间统一落在 2026-11-01 ~ 2026-11-10。
-- 用途：演示"结果回看 / 异常处理 / 报表"页面，不参与实时派车（终态或待派单，且不绑运行态车辆）。
-- 幂等：INSERT IGNORE + 固定主键与业务键；重复导入不会新增或改写。
-- 不含密钥、账号凭据、车端绑定、遥测与车辆运行态。

-- 1) 订单（先写 dispatch_task_id=NULL，任务写完后回填）
INSERT IGNORE INTO `t_order`
(`id`,`order_no`,`external_order_no`,`source_type`,`biz_type`,`park_id`,`route_id`,`pickup_point_id`,`dropoff_point_id`,
 `pickup_lng`,`pickup_lat`,`dropoff_lng`,`dropoff_lat`,`pickup_node_code`,`dropoff_node_code`,`pickup_snap_meters`,`dropoff_snap_meters`,
 `priority`,`status`,`dispatch_task_id`,`remark`,`created_by`,`created_at`,`updated_at`,`deleted`,`weight`) VALUES
(9001,'DEMO-ORD-20261101-01',NULL,'PARK','DELIVERY',1,NULL,(SELECT id FROM t_station WHERE station_code='PARK-PICK-01' AND deleted=0 LIMIT 1),(SELECT id FROM t_station WHERE station_code='PARK-DROP-01' AND deleted=0 LIMIT 1),121.074453,31.960396,121.079762,31.963627,NULL,NULL,NULL,NULL,'NORMAL','COMPLETED',NULL,'演示历史单 · 已完成','demo-client','2026-11-01 08:10:00','2026-11-01 08:26:00',0,5.00),
(9002,'DEMO-ORD-20261102-02',NULL,'PARK','DELIVERY',1,NULL,(SELECT id FROM t_station WHERE station_code='PARK-PICK-01' AND deleted=0 LIMIT 1),(SELECT id FROM t_station WHERE station_code='PARK-DROP-01' AND deleted=0 LIMIT 1),121.074453,31.960396,121.079762,31.963627,NULL,NULL,NULL,NULL,'NORMAL','COMPLETED',NULL,'演示历史单 · 已完成','demo-client','2026-11-02 09:05:00','2026-11-02 09:24:00',0,5.00),
(9003,'DEMO-ORD-20261103-03',NULL,'PARK','DELIVERY',1,NULL,(SELECT id FROM t_station WHERE station_code='PARK-PICK-02' AND deleted=0 LIMIT 1),(SELECT id FROM t_station WHERE station_code='PARK-DROP-02' AND deleted=0 LIMIT 1),121.072610,31.960726,121.087005,31.961780,NULL,NULL,NULL,NULL,'NORMAL','COMPLETED',NULL,'演示历史单 · 已完成','demo-client','2026-11-03 09:20:00','2026-11-03 09:42:00',0,3.00),
(9004,'DEMO-ORD-20261104-04',NULL,'PARK','DELIVERY',1,NULL,(SELECT id FROM t_station WHERE station_code='PARK-PICK-02' AND deleted=0 LIMIT 1),(SELECT id FROM t_station WHERE station_code='PARK-DROP-02' AND deleted=0 LIMIT 1),121.072610,31.960726,121.087005,31.961780,NULL,NULL,NULL,NULL,'NORMAL','COMPLETED',NULL,'演示历史单 · 已完成','demo-client','2026-11-04 10:00:00','2026-11-04 10:21:00',0,3.00),
(9005,'DEMO-ORD-20261105-05',NULL,'PARK','DELIVERY',1,NULL,(SELECT id FROM t_station WHERE station_code='PARK-PICK-01' AND deleted=0 LIMIT 1),(SELECT id FROM t_station WHERE station_code='PARK-DROP-01' AND deleted=0 LIMIT 1),121.074453,31.960396,121.079762,31.963627,NULL,NULL,NULL,NULL,'HIGH','COMPLETED',NULL,'演示历史单 · 已完成（高优先级）','demo-client','2026-11-05 10:30:00','2026-11-05 10:45:00',0,8.00),
(9006,'DEMO-ORD-20261106-06',NULL,'PARK','DELIVERY',1,NULL,(SELECT id FROM t_station WHERE station_code='PARK-PICK-01' AND deleted=0 LIMIT 1),(SELECT id FROM t_station WHERE station_code='PARK-DROP-01' AND deleted=0 LIMIT 1),121.074453,31.960396,121.079762,31.963627,NULL,NULL,NULL,NULL,'HIGH','COMPLETED',NULL,'演示历史单 · 已完成（高优先级）','demo-client','2026-11-06 11:10:00','2026-11-06 11:29:00',0,8.00),
(9007,'DEMO-ORD-20261107-07',NULL,'PARK','DELIVERY',1,NULL,(SELECT id FROM t_station WHERE station_code='PARK-PICK-02' AND deleted=0 LIMIT 1),(SELECT id FROM t_station WHERE station_code='PARK-DROP-02' AND deleted=0 LIMIT 1),121.072610,31.960726,121.087005,31.961780,NULL,NULL,NULL,NULL,'NORMAL','COMPLETED',NULL,'演示历史单 · 已完成','demo-client','2026-11-07 13:00:00','2026-11-07 13:20:00',0,4.00),
(9008,'DEMO-ORD-20261108-08',NULL,'PARK','DELIVERY',1,NULL,(SELECT id FROM t_station WHERE station_code='PARK-PICK-02' AND deleted=0 LIMIT 1),(SELECT id FROM t_station WHERE station_code='PARK-DROP-02' AND deleted=0 LIMIT 1),121.072610,31.960726,121.087005,31.961780,NULL,NULL,NULL,NULL,'NORMAL','COMPLETED',NULL,'演示历史单 · 已完成','demo-client','2026-11-08 14:15:00','2026-11-08 14:36:00',0,4.00),
(9009,'DEMO-ORD-20261109-09',NULL,'PARK','DELIVERY',1,NULL,(SELECT id FROM t_station WHERE station_code='PARK-PICK-01' AND deleted=0 LIMIT 1),(SELECT id FROM t_station WHERE station_code='PARK-DROP-01' AND deleted=0 LIMIT 1),121.074453,31.960396,121.079762,31.963627,NULL,NULL,NULL,NULL,'NORMAL','CANCELLED',NULL,'演示历史单 · 已取消（超时）','demo-client','2026-11-09 10:00:00','2026-11-09 10:20:00',0,5.00),
(9010,'DEMO-ORD-20261109-10',NULL,'PARK','DELIVERY',1,NULL,(SELECT id FROM t_station WHERE station_code='PARK-PICK-02' AND deleted=0 LIMIT 1),(SELECT id FROM t_station WHERE station_code='PARK-DROP-02' AND deleted=0 LIMIT 1),121.072610,31.960726,121.087005,31.961780,NULL,NULL,NULL,NULL,'NORMAL','CANCELLED',NULL,'演示历史单 · 已取消（车辆离线）','demo-client','2026-11-09 11:25:00','2026-11-09 11:45:00',0,5.00),
(9011,'DEMO-ORD-20261110-11',NULL,'PARK','DELIVERY',1,NULL,(SELECT id FROM t_station WHERE station_code='PARK-PICK-01' AND deleted=0 LIMIT 1),(SELECT id FROM t_station WHERE station_code='PARK-DROP-01' AND deleted=0 LIMIT 1),121.074453,31.960396,121.079762,31.963627,NULL,NULL,NULL,NULL,'NORMAL','WAITING_DISPATCH',NULL,'演示待派单 · 可在工作台手动派车','demo-client','2026-11-10 09:00:00','2026-11-10 09:00:00',0,5.00),
(9012,'DEMO-ORD-20261110-12',NULL,'PARK','DELIVERY',1,NULL,(SELECT id FROM t_station WHERE station_code='PARK-PICK-02' AND deleted=0 LIMIT 1),(SELECT id FROM t_station WHERE station_code='PARK-DROP-02' AND deleted=0 LIMIT 1),121.072610,31.960726,121.087005,31.961780,NULL,NULL,NULL,NULL,'NORMAL','WAITING_DISPATCH',NULL,'演示待派单 · 可在工作台手动派车','demo-client','2026-11-10 09:30:00','2026-11-10 09:30:00',0,5.00);

-- 2) 任务（9001–9008 成功；9009–9010 取消；不绑 vehicle_id，避免依赖运行态车队）
INSERT IGNORE INTO `t_dispatch_task`
(`id`,`task_no`,`order_id`,`vehicle_id`,`dispatch_type`,`status`,`fail_reason_code`,`fail_reason_msg`,
 `assign_time`,`start_time`,`finish_time`,`peak_mode_at_finish`,`manual_flag`,`retry_count`,`remark`,`created_at`,`updated_at`,`deleted`) VALUES
(9001,'DEMO-TSK-20261101-01',9001,NULL,'AUTO','SUCCESS',NULL,NULL,'2026-11-01 08:11:00','2026-11-01 08:13:00','2026-11-01 08:26:00','NORMAL',0,0,'演示任务','2026-11-01 08:10:30','2026-11-01 08:26:00',0),
(9002,'DEMO-TSK-20261102-02',9002,NULL,'AUTO','SUCCESS',NULL,NULL,'2026-11-02 09:06:00','2026-11-02 09:08:00','2026-11-02 09:24:00','NORMAL',0,0,'演示任务','2026-11-02 09:05:30','2026-11-02 09:24:00',0),
(9003,'DEMO-TSK-20261103-03',9003,NULL,'AUTO','SUCCESS',NULL,NULL,'2026-11-03 09:21:00','2026-11-03 09:23:00','2026-11-03 09:42:00','NORMAL',0,0,'演示任务','2026-11-03 09:20:30','2026-11-03 09:42:00',0),
(9004,'DEMO-TSK-20261104-04',9004,NULL,'AUTO','SUCCESS',NULL,NULL,'2026-11-04 10:01:00','2026-11-04 10:03:00','2026-11-04 10:21:00','NORMAL',0,0,'演示任务','2026-11-04 10:00:30','2026-11-04 10:21:00',0),
(9005,'DEMO-TSK-20261105-05',9005,NULL,'AUTO','SUCCESS',NULL,NULL,'2026-11-05 10:31:00','2026-11-05 10:32:00','2026-11-05 10:45:00','NORMAL',0,0,'演示任务','2026-11-05 10:30:30','2026-11-05 10:45:00',0),
(9006,'DEMO-TSK-20261106-06',9006,NULL,'AUTO','SUCCESS',NULL,NULL,'2026-11-06 11:11:00','2026-11-06 11:13:00','2026-11-06 11:29:00','NORMAL',0,0,'演示任务','2026-11-06 11:10:30','2026-11-06 11:29:00',0),
(9007,'DEMO-TSK-20261107-07',9007,NULL,'AUTO','SUCCESS',NULL,NULL,'2026-11-07 13:01:00','2026-11-07 13:03:00','2026-11-07 13:20:00','NORMAL',0,0,'演示任务','2026-11-07 13:00:30','2026-11-07 13:20:00',0),
(9008,'DEMO-TSK-20261108-08',9008,NULL,'AUTO','SUCCESS',NULL,NULL,'2026-11-08 14:16:00','2026-11-08 14:18:00','2026-11-08 14:36:00','NORMAL',0,0,'演示任务','2026-11-08 14:15:30','2026-11-08 14:36:00',0),
(9009,'DEMO-TSK-20261109-09',9009,NULL,'AUTO','CANCELLED','TASK_TIMEOUT','执行超时，人工取消','2026-11-09 10:01:00',NULL,'2026-11-09 10:20:00','NORMAL',1,0,'演示取消任务','2026-11-09 10:00:30','2026-11-09 10:20:00',0),
(9010,'DEMO-TSK-20261109-10',9010,NULL,'AUTO','CANCELLED','VEHICLE_OFFLINE','车辆离线，人工取消','2026-11-09 11:26:00',NULL,'2026-11-09 11:45:00','NORMAL',1,0,'演示取消任务','2026-11-09 11:25:30','2026-11-09 11:45:00',0);

UPDATE `t_order` SET `dispatch_task_id`=9001 WHERE `id`=9001;
UPDATE `t_order` SET `dispatch_task_id`=9002 WHERE `id`=9002;
UPDATE `t_order` SET `dispatch_task_id`=9003 WHERE `id`=9003;
UPDATE `t_order` SET `dispatch_task_id`=9004 WHERE `id`=9004;
UPDATE `t_order` SET `dispatch_task_id`=9005 WHERE `id`=9005;
UPDATE `t_order` SET `dispatch_task_id`=9006 WHERE `id`=9006;
UPDATE `t_order` SET `dispatch_task_id`=9007 WHERE `id`=9007;
UPDATE `t_order` SET `dispatch_task_id`=9008 WHERE `id`=9008;
UPDATE `t_order` SET `dispatch_task_id`=9009 WHERE `id`=9009;
UPDATE `t_order` SET `dispatch_task_id`=9010 WHERE `id`=9010;

-- 3) 异常（2 条 OPEN + 1 条已解决，供工作台/异常页演示）
INSERT IGNORE INTO `t_dispatch_exception_record`
(`id`,`task_id`,`order_id`,`vehicle_id`,`exception_type`,`exception_status`,`exception_msg`,`severity`,
 `occur_time`,`resolved_time`,`escalated_at`,`resolver_id`,`resolve_remark`,`resolve_action`,`agg_count`,`created_at`,`updated_at`) VALUES
(9001,9009,9009,NULL,'TASK_TIMEOUT','OPEN','任务执行超过阈值，等待人工处理','WARN','2026-11-09 10:15:00',NULL,NULL,NULL,NULL,NULL,1,'2026-11-09 10:15:00','2026-11-09 10:15:00'),
(9002,9010,9010,NULL,'VEHICLE_OFFLINE','OPEN','车辆离线超过 5 分钟','ERROR','2026-11-09 11:40:00',NULL,NULL,NULL,NULL,NULL,2,'2026-11-09 11:40:00','2026-11-09 11:40:00'),
(9003,9002,9002,NULL,'TASK_TIMEOUT','RESOLVED','历史超时，已改派恢复','INFO','2026-11-02 09:18:00','2026-11-02 09:20:00',NULL,'operator','改派后正常送达','REASSIGN',1,'2026-11-02 09:18:00','2026-11-02 09:20:00');

-- 4) 报表历史（固定 4 份，供分析台回看）
INSERT IGNORE INTO `t_report_history`
(`id`,`report_type`,`report_name`,`dataset`,`period`,`date`,`park_id`,`file_size_bytes`,`generated_by`,`generated_at`) VALUES
(9001,'DAILY','2026-11-01 园区日报','ORDER_DAILY','DAY','2026-11-01',1,18432,'demo-pack','2026-11-02 08:00:00'),
(9002,'WEEKLY','2026-11 第 1 周运营周报','OPERATION_WEEKLY','WEEK','2026-11-02',1,52480,'demo-pack','2026-11-09 08:00:00'),
(9003,'ENERGY','2026-11 上旬补能报表','ENERGY_FORECAST','MONTH','2026-11-01',1,32768,'demo-pack','2026-11-10 08:00:00'),
(9004,'EXCEPTION','2026-11-09 异常汇总','EXCEPTION_SUMMARY','DAY','2026-11-09',1,16384,'demo-pack','2026-11-10 08:05:00');
