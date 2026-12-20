package com.sslx.aqas.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 审核端增量表结构自动补齐：
 * 已有老库无需手工执行 ALTER SQL，服务启动时幂等补充字段与索引。
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class ReviewSchemaInitializer implements ApplicationRunner {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        String[] statements = {
                "ALTER TABLE knowledge_base ADD COLUMN IF NOT EXISTS enabled BOOLEAN NOT NULL DEFAULT TRUE",
                "CREATE INDEX IF NOT EXISTS idx_kb_enabled ON knowledge_base(enabled)",

                "ALTER TABLE warning_report ADD COLUMN IF NOT EXISTS review_status VARCHAR(20) NOT NULL DEFAULT 'pending'",
                "ALTER TABLE warning_report ADD COLUMN IF NOT EXISTS review_note TEXT",
                "ALTER TABLE warning_report ADD COLUMN IF NOT EXISTS reviewed_by BIGINT REFERENCES users(id) ON DELETE SET NULL",
                "ALTER TABLE warning_report ADD COLUMN IF NOT EXISTS reviewed_at TIMESTAMP",
                "CREATE INDEX IF NOT EXISTS idx_report_review_status ON warning_report(review_status, created_at DESC)",

                "ALTER TABLE analysis_record ADD COLUMN IF NOT EXISTS review_status VARCHAR(20) NOT NULL DEFAULT 'pending'",
                "ALTER TABLE analysis_record ADD COLUMN IF NOT EXISTS review_note TEXT",
                "ALTER TABLE analysis_record ADD COLUMN IF NOT EXISTS reviewed_by BIGINT REFERENCES users(id) ON DELETE SET NULL",
                "ALTER TABLE analysis_record ADD COLUMN IF NOT EXISTS reviewed_at TIMESTAMP",
                "CREATE INDEX IF NOT EXISTS idx_analysis_review_status ON analysis_record(review_status, health_risk_level, created_at DESC)",

                "ALTER TABLE chat_message ADD COLUMN IF NOT EXISTS citations JSONB"
        };

        for (String sql : statements) {
            try {
                jdbcTemplate.execute(sql);
            } catch (Exception e) {
                log.warn("审核端表结构初始化语句执行失败（忽略）: {} -> {}", sql, e.getMessage());
            }
        }
        log.info("审核端增量表结构校验完成");
    }
}
