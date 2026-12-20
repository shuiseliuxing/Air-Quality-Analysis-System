-- AQAS 数据库建表脚本（匹配已有表结构）
-- PostgreSQL 18 + pgvector 0.8.7

CREATE EXTENSION IF NOT EXISTS vector;

-- 1. 用户表
CREATE TABLE IF NOT EXISTS users (
    id               BIGSERIAL PRIMARY KEY,
    username         VARCHAR(50) NOT NULL UNIQUE,
    password_hash    VARCHAR(255) NOT NULL,
    role             VARCHAR(20) NOT NULL DEFAULT 'USER' CHECK (role IN ('USER','ADMIN','REVIEWER')),
    status           SMALLINT NOT NULL DEFAULT 1 CHECK (status IN (0,1)),
    first_login      BOOLEAN NOT NULL DEFAULT TRUE,
    room_area        NUMERIC(8,2),
    ventilation      VARCHAR(20) CHECK (ventilation IN ('good','medium','poor') OR ventilation IS NULL),
    sensitive_people JSONB DEFAULT '[]'::jsonb,
    health_focus     JSONB DEFAULT '[]'::jsonb,
    city             VARCHAR(100),
    environment_type VARCHAR(50),
    created_at       TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_login_at    TIMESTAMP,
    last_active_at   TIMESTAMP,
    memory           TEXT,
    email            TEXT UNIQUE,
    report_subscription BOOLEAN NOT NULL DEFAULT FALSE
);
CREATE INDEX IF NOT EXISTS idx_users_city ON users(city);
CREATE INDEX IF NOT EXISTS idx_users_role ON users(role);
CREATE INDEX IF NOT EXISTS idx_users_status ON users(status);
CREATE INDEX IF NOT EXISTS idx_users_sensitive ON users USING gin(sensitive_people);
CREATE INDEX IF NOT EXISTS idx_users_health_focus ON users USING gin(health_focus);

-- 2. 对话会话表
CREATE TABLE IF NOT EXISTS chat_session (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title      VARCHAR(255),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_session_user ON chat_session(user_id);
CREATE INDEX IF NOT EXISTS idx_chat_session_user_updated ON chat_session(user_id, updated_at DESC);

-- 3. 对话消息表
CREATE TABLE IF NOT EXISTS chat_message (
    id          BIGSERIAL PRIMARY KEY,
    session_id  BIGINT NOT NULL REFERENCES chat_session(id) ON DELETE CASCADE,
    role        VARCHAR(20) NOT NULL CHECK (role IN ('user','assistant','system')),
    content     TEXT NOT NULL,
    analysis_id BIGINT,
    citations   JSONB,
    created_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_msg_session ON chat_message(session_id);
CREATE INDEX IF NOT EXISTS idx_msg_created ON chat_message(created_at);
CREATE INDEX IF NOT EXISTS idx_chat_message_session ON chat_message(session_id, created_at);

-- 4. 文件上传记录表
CREATE TABLE IF NOT EXISTS file_upload (
    id             BIGSERIAL PRIMARY KEY,
    user_id        BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    original_name  VARCHAR(255) NOT NULL,
    stored_path    VARCHAR(500) NOT NULL,
    file_size      BIGINT NOT NULL,
    file_type      VARCHAR(10) NOT NULL CHECK (file_type IN ('xlsx','xls','csv')),
    parse_status   VARCHAR(20) NOT NULL DEFAULT 'pending' CHECK (parse_status IN ('pending','parsing','success','failed')),
    field_mapping  JSONB,
    row_count      INTEGER,
    error_message  TEXT,
    created_at     TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_file_user ON file_upload(user_id);
CREATE INDEX IF NOT EXISTS idx_file_status ON file_upload(parse_status);

-- 5. 空气质量数据表
CREATE TABLE IF NOT EXISTS air_quality_data (
    id            BIGSERIAL PRIMARY KEY,
    user_id       BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    file_id       BIGINT REFERENCES file_upload(id) ON DELETE SET NULL,
    data_source   VARCHAR(20) NOT NULL CHECK (data_source IN ('upload','api','weather_api')),
    data_type     VARCHAR(20) NOT NULL DEFAULT 'raw' CHECK (data_type IN ('raw','summary')),
    location_type VARCHAR(50) NOT NULL CHECK (location_type IN ('indoor','outdoor')),
    location_name VARCHAR(100),
    city          VARCHAR(100),
    pm25          NUMERIC(8,2),
    pm10          NUMERIC(8,2),
    so2           NUMERIC(8,2),
    no2           NUMERIC(8,2),
    o3            NUMERIC(8,2),
    co            NUMERIC(8,2),
    formaldehyde  NUMERIC(8,2),
    tvoc          NUMERIC(8,2),
    temperature   NUMERIC(5,2),
    humidity      NUMERIC(5,2),
    wind_speed    NUMERIC(5,2),
    summary_stats JSONB,
    sample_time   TIMESTAMP,
    created_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_aqd_user ON air_quality_data(user_id);
CREATE INDEX IF NOT EXISTS idx_aqd_file ON air_quality_data(file_id);
CREATE INDEX IF NOT EXISTS idx_aqd_sample ON air_quality_data(sample_time);
CREATE INDEX IF NOT EXISTS idx_aqd_city ON air_quality_data(city);
CREATE INDEX IF NOT EXISTS idx_aqd_location ON air_quality_data(location_type);
CREATE INDEX IF NOT EXISTS idx_aqd_city_sample ON air_quality_data(city, sample_time DESC);
CREATE INDEX IF NOT EXISTS idx_aqd_user_created ON air_quality_data(user_id, created_at DESC);

-- 6. 分析记录表
CREATE TABLE IF NOT EXISTS analysis_record (
    id                BIGSERIAL PRIMARY KEY,
    user_id           BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    data_ids          BIGINT[] NOT NULL DEFAULT '{}',
    file_ids          BIGINT[] NOT NULL DEFAULT '{}',
    source_type       VARCHAR(20) NOT NULL CHECK (source_type IN ('chat','file','api')),
    overall_aqi       INTEGER,
    indoor_aqi        INTEGER,
    outdoor_aqi       INTEGER,
    health_risk_level VARCHAR(20) CHECK (health_risk_level IN ('low','medium','high','very_high') OR health_risk_level IS NULL),
    ai_analysis       TEXT,
    ai_suggestions    JSONB,
    data_feedback     TEXT,
    model_used        VARCHAR(50),
    tokens_consumed   INTEGER,
    response_time_ms  INTEGER,
    stats_data        JSONB,
    weather_data      JSONB,
    review_status     VARCHAR(20) NOT NULL DEFAULT 'pending' CHECK (review_status IN ('pending','approved','flagged')),
    review_note       TEXT,
    reviewed_by       BIGINT REFERENCES users(id) ON DELETE SET NULL,
    reviewed_at       TIMESTAMP,
    created_at        TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_analysis_user ON analysis_record(user_id);
CREATE INDEX IF NOT EXISTS idx_analysis_user_time ON analysis_record(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_analysis_source ON analysis_record(source_type);
CREATE INDEX IF NOT EXISTS idx_analysis_created ON analysis_record(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_analysis_review_status ON analysis_record(review_status, health_risk_level, created_at DESC);

-- 7. 知识库文档表
CREATE TABLE IF NOT EXISTS knowledge_base (
    id           BIGSERIAL PRIMARY KEY,
    title        VARCHAR(255) NOT NULL,
    category     VARCHAR(50),
    file_path    VARCHAR(500),
    file_type    VARCHAR(10) CHECK (file_type IN ('pdf','docx','doc','txt','md') OR file_type IS NULL),
    chunk_count  INTEGER DEFAULT 0,
    status       SMALLINT NOT NULL DEFAULT 0 CHECK (status IN (0,1,2)),
    enabled      BOOLEAN NOT NULL DEFAULT TRUE,
    error_message VARCHAR(500),
    created_by   BIGINT REFERENCES users(id) ON DELETE SET NULL,
    created_at   TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_kb_category ON knowledge_base(category);
CREATE INDEX IF NOT EXISTS idx_kb_status ON knowledge_base(status);
CREATE INDEX IF NOT EXISTS idx_kb_enabled ON knowledge_base(enabled);

-- 8. 知识向量表 vector_store 由 Spring AI（PgVectorStore）在启动时按固定结构自动创建，
--    需要 spring.ai.vectorstore.pgvector.initialize-schema=true，此处不建表。

-- 9. 系统配置表
CREATE TABLE IF NOT EXISTS system_config (
    id           BIGSERIAL PRIMARY KEY,
    config_group VARCHAR(50) NOT NULL CHECK (config_group IN ('ai','weather','knowledge','system')),
    config_key   VARCHAR(100) NOT NULL UNIQUE,
    config_value TEXT,
    description  VARCHAR(255),
    updated_at   TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_config_group ON system_config(config_group);

-- 10. 操作日志表
CREATE TABLE IF NOT EXISTS operation_log (
    id            BIGSERIAL PRIMARY KEY,
    user_id       BIGINT REFERENCES users(id) ON DELETE SET NULL,
    module        VARCHAR(50) NOT NULL CHECK (module IN ('auth','chat','file','analysis','knowledge','admin','system')),
    action        VARCHAR(50) NOT NULL,
    target_type   VARCHAR(50),
    target_id     BIGINT,
    ip_address    VARCHAR(50),
    user_agent    VARCHAR(500),
    request_body  JSONB,
    response_code INTEGER,
    created_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_log_user ON operation_log(user_id);
CREATE INDEX IF NOT EXISTS idx_log_module ON operation_log(module);
CREATE INDEX IF NOT EXISTS idx_log_module_time ON operation_log(module, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_log_created ON operation_log(created_at DESC);

-- 11. 知识库检索日志表（每次检索一行，knowledge_ids 为本次命中的不重复文档 id）
CREATE TABLE IF NOT EXISTS retrieval_log (
    id            BIGSERIAL PRIMARY KEY,
    knowledge_ids BIGINT[],
    created_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_retrieval_created ON retrieval_log(created_at DESC);

-- 12. AI 调用 token 日志表（chat()/chatStream() 每次调用一行）
CREATE TABLE IF NOT EXISTS ai_call_log (
    id                BIGSERIAL PRIMARY KEY,
    user_id           BIGINT REFERENCES users(id) ON DELETE SET NULL,
    model             VARCHAR(50),
    call_type         VARCHAR(20) NOT NULL DEFAULT 'chat' CHECK (call_type IN ('chat','stream')),
    prompt_tokens     INTEGER,
    completion_tokens INTEGER,
    total_tokens      INTEGER,
    created_at        TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_ai_call_created ON ai_call_log(created_at DESC);

-- 13. 融合预警报告表（AI 综合当日上传数据+室外天气+用户记忆生成，手动/登录/在线定时三种触发）
CREATE TABLE IF NOT EXISTS warning_report (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    trigger_source  VARCHAR(10) NOT NULL CHECK (trigger_source IN ('manual','login','auto','subscribe')),
    status          VARCHAR(12) NOT NULL DEFAULT 'generating' CHECK (status IN ('generating','done','failed')),
    title           VARCHAR(120) NOT NULL,
    content         TEXT,
    error_message   VARCHAR(500),
    tokens_consumed INTEGER,
    is_read         BOOLEAN NOT NULL DEFAULT FALSE,
    review_status   VARCHAR(20) NOT NULL DEFAULT 'pending' CHECK (review_status IN ('pending','approved','flagged')),
    review_note     TEXT,
    reviewed_by     BIGINT REFERENCES users(id) ON DELETE SET NULL,
    reviewed_at     TIMESTAMP,
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_report_user_time ON warning_report(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_report_review_status ON warning_report(review_status, created_at DESC);

-- 初始数据
INSERT INTO system_config (config_group, config_key, config_value, description) VALUES
('ai', 'analysis.raw.max-rows', '100', '原始数据直传AI的最大行数阈值'),
('ai', 'analysis.raw.max-chars', '8000', '原始数据序列化后的最大字符数阈值'),
('ai', 'analysis.sample.rows', '20', '大数据预处理时抽样行数(前5+后5+等间隔)'),
('ai', 'analysis.max-total-rows', '50000', '单次分析合并数据总行数上限'),
('ai', 'ai.daily.limit', '50', '每用户每日AI调用次数上限(对话/分析/报告各计1次，0=不限)'),
('ai', 'report.daily.limit', '10', '每用户每日融合预警报告上限(份，0=不限)'),
('system', 'report.auto-interval-minutes', '60', '在线自动报告间隔(分钟)'),
('system', 'upload.maxSize', '5242880', '数据文件上传最大大小（字节）5MB')
ON CONFLICT (config_key) DO NOTHING;

-- 内置审核员账号（id=2 紧邻 admin；密码 audit123，BCrypt 强度 10；不可删除，可禁用/重置）
INSERT INTO users (id, username, password_hash, role, status, first_login)
VALUES (2, 'audit', '$2a$10$A/R.3zClto.jPl8kCFjpW.YfmkM3ADJR1JG0aTlhnxqDlEhl0TfN.', 'REVIEWER', 1, FALSE)
ON CONFLICT (username) DO NOTHING;
SELECT setval('users_id_seq', GREATEST((SELECT COALESCE(MAX(id),1) FROM users), 2));
