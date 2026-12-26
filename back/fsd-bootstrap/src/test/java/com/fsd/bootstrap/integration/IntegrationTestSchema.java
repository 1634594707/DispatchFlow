package com.fsd.bootstrap.integration;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * H2 schema for bootstrap integration tests (aligned with current entity columns).
 */
final class IntegrationTestSchema {

    private IntegrationTestSchema() {
    }

    static void recreateSchema(JdbcTemplate jdbcTemplate) {
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_admin_session");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_admin_user");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_charging_session");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_energy_forecast");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_charging_pile");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_park_geofence");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_parking_slot");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_external_api_key");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_webhook_subscription");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_dispatch_decision_snapshot");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_dispatch_strategy_change_log");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_dispatch_strategy_profile");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_road_segment");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_road_node");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_dispatch_exception_record");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_dispatch_task_operate_log");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_dispatch_pause_state");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_dispatch_event_outbox");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_dispatch_task");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_order");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_vehicle_maintenance");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_vehicle_credential");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_vehicle_command");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_vehicle");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_station");
        jdbcTemplate.execute("DROP TABLE IF EXISTS t_park");

        jdbcTemplate.execute("""
                CREATE TABLE t_park (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    park_code VARCHAR(64) NOT NULL,
                    park_name VARCHAR(128) NOT NULL,
                    map_width INT,
                    map_height INT,
                    min_zoom INT,
                    max_zoom INT,
                    vehicle_speed_px_per_second DECIMAL(10,2),
                    center_lng DECIMAL(10,6),
                    center_lat DECIMAL(10,6),
                    anchor_lng DECIMAL(10,6),
                    anchor_lat DECIMAL(10,6),
                    park_width_meters INT,
                    park_height_meters INT,
                    scenario_code VARCHAR(64),
                    map_provider VARCHAR(32),
                    status VARCHAR(32) NOT NULL,
                    default_flag TINYINT NOT NULL DEFAULT 0,
                    remark VARCHAR(255),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    deleted TINYINT DEFAULT 0
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_station (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    park_id BIGINT NOT NULL,
                    station_code VARCHAR(64) NOT NULL,
                    station_name VARCHAR(128) NOT NULL,
                    station_type VARCHAR(32) NOT NULL,
                    coord_x DECIMAL(12,4) NOT NULL,
                    coord_y DECIMAL(12,4) NOT NULL,
                    coord_lng DECIMAL(10,6),
                    coord_lat DECIMAL(10,6),
                    area VARCHAR(32),
                    status VARCHAR(32) NOT NULL,
                    sort_order INT DEFAULT 0,
                    capacity_limit INT,
                    service_hours VARCHAR(32),
                    avg_service_seconds INT,
                    anchor_node_code VARCHAR(64),
                    service_direction VARCHAR(32),
                    allowed_vehicle_types VARCHAR(255),
                    unreachable_reason VARCHAR(64),
                    unreachable_until TIMESTAMP,
                    station_confidence VARCHAR(8),
                    remark VARCHAR(255),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    deleted TINYINT DEFAULT 0
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_park_geofence (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    park_id BIGINT NOT NULL,
                    fence_code VARCHAR(64) NOT NULL,
                    fence_name VARCHAR(128) NOT NULL,
                    fence_type VARCHAR(32) NOT NULL DEFAULT 'BOUNDARY',
                    response_level VARCHAR(32) DEFAULT 'WARN',
                    buffer_meters DECIMAL(10,2),
                    polygon_json CLOB NOT NULL,
                    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
                    remark VARCHAR(255),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    deleted TINYINT DEFAULT 0
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_order (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    order_no VARCHAR(64) NOT NULL,
                    external_order_no VARCHAR(64),
                    source_type VARCHAR(32) NOT NULL,
                    biz_type VARCHAR(32) NOT NULL,
                    park_id BIGINT,
                    route_id BIGINT,
                    pickup_point_id BIGINT,
                    dropoff_point_id BIGINT,
                    pickup_lng DECIMAL(10,6),
                    pickup_lat DECIMAL(10,6),
                    dropoff_lng DECIMAL(10,6),
                    dropoff_lat DECIMAL(10,6),
                    pickup_node_code VARCHAR(64),
                    dropoff_node_code VARCHAR(64),
                    pickup_snap_meters DECIMAL(8,2),
                    dropoff_snap_meters DECIMAL(8,2),
                    priority VARCHAR(32) NOT NULL,
                    status VARCHAR(32) NOT NULL,
                    dispatch_task_id BIGINT,
                    remark VARCHAR(255),
                    created_by VARCHAR(64),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    weight DECIMAL(10,2),
                    deleted TINYINT DEFAULT 0
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_dispatch_task (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    task_no VARCHAR(64) NOT NULL,
                    order_id BIGINT NOT NULL,
                    vehicle_id BIGINT,
                    dispatch_type VARCHAR(32) NOT NULL,
                    status VARCHAR(32) NOT NULL,
                    fail_reason_code VARCHAR(64),
                    fail_reason_msg VARCHAR(255),
                    assign_time TIMESTAMP,
                    start_time TIMESTAMP,
                    finish_time TIMESTAMP,
                    manual_flag TINYINT DEFAULT 0,
                    retry_count INT DEFAULT 0,
                    peak_mode_at_finish VARCHAR(32),
                    remark VARCHAR(255),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    deleted TINYINT DEFAULT 0
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_vehicle (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    park_id BIGINT,
                    vehicle_code VARCHAR(64) NOT NULL,
                    vehicle_name VARCHAR(128) NOT NULL,
                    vehicle_type VARCHAR(32),
                    link_mode VARCHAR(16) NOT NULL DEFAULT 'SIM',
                    vda_manufacturer VARCHAR(64),
                    vda_serial_number VARCHAR(64),
                    vda_interface_name VARCHAR(64),
                    online_status VARCHAR(32) NOT NULL,
                    dispatch_status VARCHAR(32) NOT NULL,
                    current_task_id BIGINT,
                    current_order_id BIGINT,
                    current_latitude DECIMAL(10,6),
                    current_longitude DECIMAL(10,6),
                    battery_level INT,
                    last_report_time TIMESTAMP,
                    remark VARCHAR(255),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    max_load_capacity INT,
                    current_load INT DEFAULT 0,
                    width_cm INT,
                    length_cm INT,
                    height_cm INT,
                    turning_radius_m DECIMAL(10,2),
                    allowed_road_classes VARCHAR(255),
                    max_speed_kmh INT,
                    current_speed_kmh DECIMAL(10,2),
                    current_heading DECIMAL(10,2),
                    manual_override TINYINT DEFAULT 0,
                    emergency_mode TINYINT DEFAULT 0,
                    safety_buffer_meters DECIMAL(10,2),
                    current_map_version_id BIGINT,
                    deleted TINYINT DEFAULT 0
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_vehicle_command (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    vehicle_id BIGINT NOT NULL,
                    task_id BIGINT NOT NULL,
                    order_id BIGINT NOT NULL,
                    command_type VARCHAR(32) NOT NULL,
                    command_status VARCHAR(32) NOT NULL,
                    payload_json CLOB NOT NULL,
                    fail_reason VARCHAR(255),
                    issued_at TIMESTAMP NOT NULL,
                    delivered_at TIMESTAMP,
                    acked_at TIMESTAMP,
                    failed_at TIMESTAMP,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_vehicle_maintenance (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    vehicle_id BIGINT NOT NULL,
                    maintenance_type VARCHAR(32) NOT NULL,
                    description VARCHAR(512),
                    maintenance_at TIMESTAMP NOT NULL,
                    operator_name VARCHAR(64),
                    status VARCHAR(32),
                    remark VARCHAR(255),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    deleted TINYINT DEFAULT 0
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_vehicle_credential (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    vehicle_id BIGINT NOT NULL,
                    api_key VARCHAR(128) NOT NULL,
                    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_dispatch_task_operate_log (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    task_id BIGINT NOT NULL,
                    operate_type VARCHAR(32) NOT NULL,
                    before_status VARCHAR(32),
                    after_status VARCHAR(32),
                    operator_type VARCHAR(32) NOT NULL,
                    operator_id VARCHAR(64),
                    operator_name VARCHAR(64),
                    operate_remark VARCHAR(255),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);

        // V43 建表 / V58 把 park_id=0 定为全局档。审计列 pause_reason + paused_by 此前从未被写过，
        // 这张表进夹具就是为了钉住"它们真的会被落库"。
        jdbcTemplate.execute("""
                CREATE TABLE t_dispatch_pause_state (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    park_id BIGINT NOT NULL,
                    is_paused TINYINT NOT NULL DEFAULT 0,
                    pause_reason VARCHAR(128),
                    paused_by VARCHAR(64),
                    paused_at TIMESTAMP,
                    resumed_at TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT uk_park UNIQUE (park_id)
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_dispatch_exception_record (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    task_id BIGINT,
                    order_id BIGINT,
                    vehicle_id BIGINT,
                    exception_type VARCHAR(32) NOT NULL,
                    exception_status VARCHAR(32) NOT NULL,
                    exception_msg VARCHAR(255),
                    severity VARCHAR(16) NOT NULL DEFAULT 'WARN',
                    agg_count INT NOT NULL DEFAULT 1,
                    occur_time TIMESTAMP NOT NULL,
                    resolved_time TIMESTAMP,
                    escalated_at TIMESTAMP,
                    resolver_id VARCHAR(64),
                    resolve_remark VARCHAR(255),
                    resolve_action VARCHAR(32),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_dispatch_event_outbox (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    event_id VARCHAR(64) NOT NULL,
                    event_type VARCHAR(64) NOT NULL,
                    business_key VARCHAR(64) NOT NULL,
                    payload CLOB NOT NULL,
                    status VARCHAR(32) NOT NULL,
                    retry_count INT DEFAULT 0,
                    last_error VARCHAR(255),
                    next_retry_time TIMESTAMP,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_parking_slot (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    park_id BIGINT NOT NULL,
                    slot_code VARCHAR(64) NOT NULL,
                    slot_name VARCHAR(128) NOT NULL,
                    slot_type VARCHAR(32) NOT NULL,
                    facing_direction VARCHAR(16),
                    entry_node_code VARCHAR(64),
                    exit_node_code VARCHAR(64),
                    blocking_main_road TINYINT DEFAULT 0,
                    coord_x DECIMAL(12,4) NOT NULL,
                    coord_y DECIMAL(12,4) NOT NULL,
                    coord_lng DECIMAL(10,6),
                    coord_lat DECIMAL(10,6),
                    status VARCHAR(32) NOT NULL,
                    occupied_vehicle_id BIGINT,
                    sort_order INT DEFAULT 0,
                    remark VARCHAR(255),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    deleted TINYINT DEFAULT 0
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_charging_pile (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    park_id BIGINT NOT NULL,
                    pile_code VARCHAR(64) NOT NULL,
                    pile_name VARCHAR(128) NOT NULL,
                    parking_slot_id BIGINT NOT NULL,
                    status VARCHAR(32) NOT NULL,
                    occupied_vehicle_id BIGINT,
                    max_power_kw DECIMAL(8,2),
                    entry_node_code VARCHAR(64),
                    exit_node_code VARCHAR(64),
                    plug_type VARCHAR(32),
                    reservation_state VARCHAR(32),
                    estimated_release_at TIMESTAMP,
                    sort_order INT DEFAULT 0,
                    remark VARCHAR(255),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    deleted TINYINT DEFAULT 0
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_charging_session (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    park_id BIGINT NOT NULL,
                    vehicle_id BIGINT NOT NULL,
                    parking_slot_id BIGINT NOT NULL,
                    charging_pile_id BIGINT,
                    session_status VARCHAR(32) NOT NULL,
                    start_soc INT,
                    end_soc INT,
                    start_time TIMESTAMP,
                    end_time TIMESTAMP,
                    remark VARCHAR(255),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    deleted TINYINT DEFAULT 0
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_energy_forecast (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    park_id BIGINT NOT NULL,
                    station_id BIGINT NOT NULL,
                    station_code VARCHAR(64),
                    forecast_date DATE NOT NULL,
                    hour_of_day INT NOT NULL,
                    demand_p50 DECIMAL(10,4) NOT NULL DEFAULT 0,
                    demand_p90 DECIMAL(10,4) NOT NULL DEFAULT 0,
                    pressure_p95 DECIMAL(10,4) NOT NULL DEFAULT 0,
                    sample_count INT NOT NULL DEFAULT 0,
                    model_version VARCHAR(64) NOT NULL,
                    generated_at TIMESTAMP NOT NULL,
                    remark VARCHAR(255),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    deleted TINYINT DEFAULT 0
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_dispatch_decision_snapshot (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    park_id BIGINT NOT NULL,
                    task_id BIGINT,
                    order_id BIGINT,
                    order_no VARCHAR(64),
                    policy_id VARCHAR(64) NOT NULL,
                    policy_version VARCHAR(64) NOT NULL,
                    shadow_policy_id VARCHAR(64),
                    shadow_policy_version VARCHAR(64),
                    shadow_winner_code VARCHAR(64),
                    shadow_agreed TINYINT,
                    shadow_regret DECIMAL(14,4),
                    profile_id BIGINT,
                    profile_type VARCHAR(16),
                    gray_bucket INT,
                    experiment_side TINYINT,
                    candidate_total INT NOT NULL DEFAULT 0,
                    fresh_telemetry_count INT,
                    soc_eligible_count INT,
                    soc_chain_eligible_count INT,
                    reachable_count INT,
                    candidate_evaluated INT NOT NULL DEFAULT 0,
                    candidates_json CLOB,
                    winner_vehicle_id BIGINT,
                    winner_vehicle_code VARCHAR(64),
                    winner_score DECIMAL(14,4),
                    runner_up_score DECIMAL(14,4),
                    score_gap DECIMAL(14,4),
                    tie_count INT,
                    match_algorithm VARCHAR(32),
                    road_graph_version VARCHAR(64),
                    fail_reason VARCHAR(32),
                    duration_micros BIGINT,
                    confidence DECIMAL(6,4),
                    generated_at TIMESTAMP NOT NULL,
                    remark VARCHAR(512),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    deleted TINYINT DEFAULT 0
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_road_node (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    park_id BIGINT NOT NULL,
                    node_code VARCHAR(64) NOT NULL,
                    coord_x DECIMAL(12,4) NOT NULL,
                    coord_y DECIMAL(12,4) NOT NULL,
                    coord_lng DECIMAL(10,6),
                    coord_lat DECIMAL(10,6),
                    status VARCHAR(32) NOT NULL,
                    remark VARCHAR(255),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    deleted TINYINT DEFAULT 0
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_road_segment (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    park_id BIGINT NOT NULL,
                    from_node_code VARCHAR(64) NOT NULL,
                    to_node_code VARCHAR(64) NOT NULL,
                    direction VARCHAR(16) DEFAULT 'BIDIRECTIONAL',
                    connecting_park_id BIGINT,
                    status VARCHAR(32) NOT NULL,
                    speed_limit_kmh INT DEFAULT 15,
                    congestion_level INT NOT NULL DEFAULT 0,
                    width_meters DECIMAL(10,2),
                    road_class VARCHAR(32),
                    access_state VARCHAR(32),
                    polyline_geojson CLOB,
                    allowed_vehicle_types VARCHAR(255),
                    turn_restriction VARCHAR(32),
                    gate_code VARCHAR(64),
                    block_reason VARCHAR(255),
                    blocked_from TIMESTAMP,
                    blocked_until TIMESTAMP,
                    remark VARCHAR(255),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    deleted TINYINT DEFAULT 0
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_dispatch_strategy_profile (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    profile_name VARCHAR(64) NOT NULL,
                    profile_type VARCHAR(32) NOT NULL DEFAULT 'PRODUCTION',
                    active_flag TINYINT NOT NULL DEFAULT 0,
                    gray_percent INT NOT NULL DEFAULT 0,
                    park_id BIGINT,
                    weight_distance DECIMAL(10,4) NOT NULL DEFAULT 1.0,
                    weight_soc_margin DECIMAL(10,4) NOT NULL DEFAULT 0.15,
                    weight_plugged_standby_bonus DECIMAL(10,4) NOT NULL DEFAULT 80.0,
                    min_assignable_soc INT NOT NULL DEFAULT 30,
                    full_soc INT NOT NULL DEFAULT 100,
                    energy_recovery_mode VARCHAR(32) DEFAULT 'CHARGE',
                    remark VARCHAR(255),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    deleted TINYINT DEFAULT 0
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_dispatch_strategy_change_log (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    profile_id BIGINT NOT NULL,
                    profile_name VARCHAR(64) NOT NULL,
                    change_type VARCHAR(32) NOT NULL,
                    operator_name VARCHAR(64),
                    change_summary VARCHAR(512),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_webhook_subscription (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    name VARCHAR(128) NOT NULL,
                    callback_url VARCHAR(512) NOT NULL,
                    secret_token VARCHAR(128),
                    event_types VARCHAR(512) NOT NULL,
                    enabled TINYINT NOT NULL DEFAULT 1,
                    failure_count INT NOT NULL DEFAULT 0,
                    last_delivery_at TIMESTAMP,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    deleted TINYINT DEFAULT 0
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_external_api_key (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    key_name VARCHAR(128) NOT NULL,
                    api_key VARCHAR(64) NOT NULL,
                    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
                    rate_limit_per_minute INT NOT NULL DEFAULT 120,
                    total_calls BIGINT NOT NULL DEFAULT 0,
                    rate_limit_hits BIGINT NOT NULL DEFAULT 0,
                    last_used_at TIMESTAMP,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    deleted TINYINT DEFAULT 0
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_admin_user (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    username VARCHAR(64) NOT NULL,
                    password_hash VARCHAR(128) NOT NULL,
                    display_name VARCHAR(64) NOT NULL,
                    role VARCHAR(32) NOT NULL,
                    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
                    last_login_at TIMESTAMP,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    deleted TINYINT DEFAULT 0
                )
                """);

        jdbcTemplate.execute("""
                CREATE TABLE t_admin_session (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    token VARCHAR(64) NOT NULL,
                    user_id BIGINT NOT NULL,
                    expires_at TIMESTAMP NOT NULL,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);
    }

    static void seedParkData(JdbcTemplate jdbcTemplate) {
        jdbcTemplate.update("""
                INSERT INTO t_park (
                    id, park_code, park_name, map_width, map_height, min_zoom, max_zoom,
                    vehicle_speed_px_per_second, status, default_flag, deleted
                ) VALUES (1, 'DEFAULT', 'Default Park', 1200, 800, -1, 3, 8, 'ACTIVE', 1, 0)
                """);
        jdbcTemplate.update("""
                INSERT INTO t_station (
                    id, park_id, station_code, station_name, station_type, coord_x, coord_y, coord_lng, coord_lat, area, status, sort_order, deleted
                ) VALUES
                (101, 1, 'A1', 'A1 Pickup', 'PICKUP', 220, 170, 121.074400, 31.960400, 'A', 'ACTIVE', 1, 0),
                (201, 1, 'B1', 'B1 Dropoff', 'DROPOFF', 220, 620, 121.079700, 31.963600, 'B', 'ACTIVE', 11, 0)
                """);
    }
}
