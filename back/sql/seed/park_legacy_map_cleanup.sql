-- 清理历史地图服务派生路段。现役道路由 park_road_network.sql 的 OSM 路网提供。
-- 可重复执行，用于已导入旧版种子的数据库。
DELETE FROM t_road_segment WHERE road_class='AMAP_LINK';
DELETE FROM t_road_node WHERE node_code LIKE 'AM%';
