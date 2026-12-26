package com.fsd.order.read;

import com.fsd.common.jdbc.GroupedCounts;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Map;

public final class OrderStatusReport {

    private OrderStatusReport() {
    }

    public static Map<String, Long> countByStatus(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT status, COUNT(*) FROM t_order WHERE deleted = 0 GROUP BY status")) {
            return GroupedCounts.read(statement);
        }
    }
}
