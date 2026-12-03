-- V4-E1: PARK 充电站站点类型

UPDATE `t_station`
SET `station_type` = 'CHARGING_STATION'
WHERE `station_code` LIKE 'PARK-CHG-%'
  AND `deleted` = 0;
