package com.fsd.bootstrap.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.StringUtils;

/**
 * 空库基线版本统一从打包进 jar 的 {@code db/baseline/VERSION} 读取。
 *
 * <p>背景（审查发现 P2）：{@code build-baseline.js} 会更新 SQL 与 manifest，但三份 Compose 各自写死
 * 基线版本；下一次重建基线后，如果后端仍按旧数字建 Flyway history，会把基线里已经包含的迁移
 * 再执行一遍。这里在 Flyway 自动配置之前把 {@code spring.flyway.baseline-version} 设为打包版本；
 * K8s/部署脚本显式设置 {@code FLYWAY_BASELINE_VERSION} 时仍以环境变量为准。</p>
 */
public class FlywayBaselineEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    private static final String RESOURCE = "db/baseline/VERSION";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (StringUtils.hasText(System.getenv("FLYWAY_BASELINE_VERSION"))) {
            return;
        }
        String version = readVersion();
        if (!StringUtils.hasText(version)) {
            return;
        }
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("spring.flyway.baseline-version", version);
        values.put("spring.flyway.baseline-description", "Empty-database schema baseline V" + version);
        environment.getPropertySources().addFirst(new MapPropertySource("packagedBaselineVersion", values));
    }

    private String readVersion() {
        try (InputStream input = new ClassPathResource(RESOURCE).getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8).trim();
        } catch (IOException ex) {
            return null;
        }
    }

    @Override
    public int getOrder() {
        // 在 ConfigDataEnvironmentPostProcessor 之后，确保 application.yml 已加载，但仍在 Flyway 之前。
        return Ordered.LOWEST_PRECEDENCE;
    }
}
