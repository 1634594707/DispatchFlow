-- Park content is maintained by seeds. Legacy provider values are normalized by the API.
ALTER TABLE `t_park`
    MODIFY COLUMN `map_provider` VARCHAR(32) DEFAULT NULL COMMENT '地图引擎 LEAFLET / PARK_DIAGRAM';
