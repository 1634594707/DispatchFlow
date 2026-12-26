package com.fsd.common.jdbc;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/** 将离线统计查询的两列结果读成分组名称和计数。调用方管理语句和连接。 */
public final class GroupedCounts {

    private GroupedCounts() {
    }

    public static Map<String, Long> read(PreparedStatement statement) throws SQLException {
        Map<String, Long> counts = new LinkedHashMap<>();
        try (ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                counts.put(String.valueOf(rows.getObject(1)), rows.getLong(2));
            }
        }
        return counts;
    }
}
