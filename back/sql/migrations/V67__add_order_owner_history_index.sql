-- P1-03：移动端「我的订单」按 created_by 分页。
-- 之前 t_order 只有 id / order_no / park_id / status+created_at / dispatch_task_id 索引，
-- 按 created_by 过滤会走全表扫再 filesort。复合索引把等值列放在前、排序列 id 放在最后，
-- 首页与深页都能按索引顺序取一页就停。
ALTER TABLE `t_order`
    ADD INDEX `idx_created_by_deleted_id` (`created_by`, `deleted`, `id`);
