-- 末端补路种子：第三方地图几何已按平台协议要求摘除。
--
-- 原文件由 scripts/geo/amap_terminal_link.py 生成，含 AMWL01-05 / AMCJ01-11 等节点的
-- driving 折线（road_class='AMAP_LINK'）。在线路线服务返回的几何不得入库、缓存或
-- 随仓库再分发；审计与影响量化见 scripts/geo/amap_link_audit.py --impact。
--
-- 已灌过旧版种子的库执行下面两条清掉存量；新库本来就没有这些行。
-- 剩余接入段请用园区自采道路数据重建（road_class=PARK_ROAD），不要引入第三方地图几何。
DELETE FROM t_road_segment WHERE road_class='AMAP_LINK';
DELETE FROM t_road_node WHERE node_code LIKE 'AM%';
