package com.fsd.vehicle.read;

import com.fsd.common.jdbc.GroupedCounts;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Map;

public final class VehicleStatusReport {

    private VehicleStatusReport() {
    }

    public static Map<String, Long> countByOnlineStatus(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT online_status, COUNT(*) FROM t_vehicle WHERE deleted = 0 GROUP BY online_status")) {
            return GroupedCounts.read(statement);
        } catch (SQLException ex) {
            // 旧回放库用 status 记录在线状态。仅在列缺失时尝试旧格式。
            if (!"42S22".equals(ex.getSQLState())) {
                throw ex;
            }
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT status, COUNT(*) FROM t_vehicle WHERE deleted = 0 GROUP BY status")) {
            return GroupedCounts.read(statement);
        }
    }
}
