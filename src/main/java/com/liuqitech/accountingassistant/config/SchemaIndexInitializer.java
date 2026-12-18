package com.liuqitech.accountingassistant.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 启动时幂等地创建 SQLite 所需的唯一索引、查询索引，以及 Hibernate 不管理的 Remember-Me 令牌表。
 *
 * <p>Hibernate 的 SQLite 方言不会根据实体上的 {@code @UniqueConstraint} 自动创建唯一索引，
 * 所以在此手动补齐，确保账本维度的唯一性约束在数据库层面也生效。</p>
 *
 * <p>所有 SQL 均幂等（{@code IF NOT EXISTS} / {@code DROP INDEX IF EXISTS} / 条件 UPDATE），可安全重复运行。</p>
 */
@Component
@Order(100)
public class SchemaIndexInitializer implements CommandLineRunner {

    private static final Logger logger = LoggerFactory.getLogger(SchemaIndexInitializer.class);

    private final JdbcTemplate jdbc;

    public SchemaIndexInitializer(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(String... args) {
        createPersistentLoginsTable();
        createTransactionSaveReceipts();
        createBudgetTables();
        createTransactionMutationSchema();
        createMcpTables();
        createUniqueIndexes();
        logger.debug("数据库索引初始化完成");
    }

    private void createMcpTables() {
        // Authorization and durable creation provenance must exist before accepting requests.
        jdbc.execute("CREATE TABLE IF NOT EXISTS mcp_connections ("
                + "id VARCHAR(36) PRIMARY KEY, username VARCHAR(50) NOT NULL, name VARCHAR(80) NOT NULL, "
                + "token_hash VARCHAR(64) NOT NULL UNIQUE, token_prefix VARCHAR(20) NOT NULL, "
                + "writable BOOLEAN NOT NULL, default_ledger_id BIGINT, created_at BIGINT NOT NULL, "
                + "expires_at BIGINT NOT NULL, revoked_at BIGINT, last_used_at BIGINT, "
                + "last_client_name VARCHAR(128), last_client_version VARCHAR(64), "
                + "last_user_agent VARCHAR(256), last_client_ip VARCHAR(64))");
        safeExec("ALTER TABLE mcp_connections ADD COLUMN last_client_name VARCHAR(128)");
        safeExec("ALTER TABLE mcp_connections ADD COLUMN last_client_version VARCHAR(64)");
        safeExec("ALTER TABLE mcp_connections ADD COLUMN last_user_agent VARCHAR(256)");
        safeExec("ALTER TABLE mcp_connections ADD COLUMN last_client_ip VARCHAR(64)");
        jdbc.execute("CREATE INDEX IF NOT EXISTS idx_mcp_connections_user ON mcp_connections(username)");
        jdbc.execute("CREATE TABLE IF NOT EXISTS mcp_connection_ledgers ("
                + "connection_id VARCHAR(36) NOT NULL, ledger_id BIGINT NOT NULL, PRIMARY KEY(connection_id, ledger_id))");
        jdbc.execute("CREATE TABLE IF NOT EXISTS mcp_call_logs ("
                + "id VARCHAR(36) PRIMARY KEY, connection_id VARCHAR(36) NOT NULL, ledger_id BIGINT, "
                + "tool_name VARCHAR(80) NOT NULL, request_id VARCHAR(36), transaction_id BIGINT, "
                + "outcome VARCHAR(20) NOT NULL, error_code VARCHAR(80), created_at BIGINT NOT NULL, duration_ms BIGINT NOT NULL, "
                + "before_json TEXT, after_json TEXT, client_name VARCHAR(128), client_version VARCHAR(64), "
                + "protocol_version VARCHAR(64), user_agent VARCHAR(256), client_ip VARCHAR(64))");
        safeExec("ALTER TABLE mcp_call_logs ADD COLUMN before_json TEXT");
        safeExec("ALTER TABLE mcp_call_logs ADD COLUMN after_json TEXT");
        safeExec("ALTER TABLE mcp_call_logs ADD COLUMN client_name VARCHAR(128)");
        safeExec("ALTER TABLE mcp_call_logs ADD COLUMN client_version VARCHAR(64)");
        safeExec("ALTER TABLE mcp_call_logs ADD COLUMN protocol_version VARCHAR(64)");
        safeExec("ALTER TABLE mcp_call_logs ADD COLUMN user_agent VARCHAR(256)");
        safeExec("ALTER TABLE mcp_call_logs ADD COLUMN client_ip VARCHAR(64)");
        jdbc.execute("CREATE INDEX IF NOT EXISTS idx_mcp_calls_connection_time ON mcp_call_logs(connection_id, created_at DESC)");
    }

    private void createTransactionMutationSchema() {
        // Upgrade databases created before MCP mutation support. Hibernate maps
        // the same column through @Version on new databases.
        safeExec("ALTER TABLE transactions ADD COLUMN version BIGINT NOT NULL DEFAULT 1");
        safeExec("UPDATE transactions SET version = 1 WHERE version IS NULL OR version < 1");
        jdbc.execute("CREATE TABLE IF NOT EXISTS mcp_mutation_receipts ("
                + "ledger_id BIGINT NOT NULL, username VARCHAR(50) NOT NULL, client_request_id VARCHAR(36) NOT NULL, "
                + "tool_name VARCHAR(80) NOT NULL, transaction_id BIGINT NOT NULL, request_hash VARCHAR(64) NOT NULL, "
                + "response_json TEXT NOT NULL, created_at BIGINT NOT NULL, "
                + "PRIMARY KEY (ledger_id, username, client_request_id))");
    }

    /**
     * Spring Security 持久化 Remember-Me 令牌表（JdbcTokenRepositoryImpl 标准 schema）。
     * 不放 data.sql：测试环境 sql.init.mode=never 不执行 data.sql，而本 Runner 两端都跑。
     */
    private void createPersistentLoginsTable() {
        safeExec("CREATE TABLE IF NOT EXISTS persistent_logins ("
                + "username VARCHAR(64) NOT NULL, "
                + "series VARCHAR(64) PRIMARY KEY, "
                + "token VARCHAR(64) NOT NULL, "
                + "last_used TIMESTAMP NOT NULL)");
    }

    private void createTransactionSaveReceipts() {
        // A primary key is enforced by SQLite itself; Hibernate ignores @UniqueConstraint there.
        // Fail startup if this table cannot be created: accepting unsafe retries is not a fallback.
        jdbc.execute("CREATE TABLE IF NOT EXISTS transaction_save_receipts ("
                + "ledger_id BIGINT NOT NULL, username VARCHAR(50) NOT NULL, "
                // CSV 确认回执使用 "csv-confirm:" + 64 位预览令牌（76 字符），批次/撤销回执更短。
                + "client_request_id VARCHAR(128) NOT NULL, request_hash VARCHAR(64) NOT NULL, "
                + "response_json TEXT NOT NULL, created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                + "PRIMARY KEY (ledger_id, username, client_request_id))");
    }

    private void createBudgetTables() {
        // 预算表由 JdbcTemplate 直接维护（无 JPA 实体），SQLite 旧库与测试库均幂等补建。
        jdbc.execute("CREATE TABLE IF NOT EXISTS monthly_budgets ("
                + "ledger_id BIGINT NOT NULL, budget_month VARCHAR(7) NOT NULL, "
                + "amount DECIMAL(15,2), version BIGINT NOT NULL, "
                + "PRIMARY KEY (ledger_id, budget_month))");
        jdbc.execute("CREATE TABLE IF NOT EXISTS category_budgets ("
                + "ledger_id BIGINT NOT NULL, budget_month VARCHAR(7) NOT NULL, "
                + "category_id BIGINT NOT NULL, amount DECIMAL(15,2) NOT NULL, "
                + "PRIMARY KEY (ledger_id, budget_month, category_id))");
    }

    private void createUniqueIndexes() {
        safeExec("CREATE UNIQUE INDEX IF NOT EXISTS uk_member_ledger_user ON ledger_members(ledger_id, username)");
        safeExec("CREATE UNIQUE INDEX IF NOT EXISTS uk_tag_name_ledger ON tags(name, ledger_id)");
        safeExec("CREATE UNIQUE INDEX IF NOT EXISTS uk_correction_ledger_type_key "
                + "ON category_correction(ledger_id, type, match_type, match_key)");
        safeExec("CREATE UNIQUE INDEX IF NOT EXISTS uk_account_name_ledger ON accounts(name, ledger_id)");
        safeExec("CREATE INDEX IF NOT EXISTS idx_tx_account ON transactions(account_id)");
        // 主访问路径复合索引：列表默认按 transactionDate,desc 排序、统计按 ledger+日期范围过滤，
        // (ledger_id, transaction_date DESC, id DESC) 可同时覆盖过滤与排序（实测比无索引快 60-90 倍）
        safeExec("CREATE INDEX IF NOT EXISTS idx_tx_ledger_date "
                + "ON transactions(ledger_id, transaction_date DESC, id DESC)");
        // deleted_at 单列索引经 EXPLAIN 实测为负优化（deleted_at IS NULL 命中几乎全表，随机回表比顺序扫更差），
        // 主动 DROP 使已部署库同样收敛
        safeExec("DROP INDEX IF EXISTS idx_tx_deleted_at");
        // 历史兜底：LocalDateStringConverter 引入（847710e）前的旧行可能带时间后缀（读侧 substring(0,10) 即为此防御）；
        // 归一为 YYYY-MM-DD 后，查询侧才能安全地对列做裸比较（不再套 date()）并命中上面的复合索引
        safeExec("UPDATE transactions SET transaction_date = substr(transaction_date, 1, 10) "
                + "WHERE length(transaction_date) > 10");
        safeExec("CREATE UNIQUE INDEX IF NOT EXISTS uk_tx_recurring_occurrence "
                + "ON transactions(recurring_bill_id, recurring_occurrence_date)");
        safeExec("CREATE INDEX IF NOT EXISTS idx_tx_recurring_bill ON transactions(recurring_bill_id)");
        safeExec("CREATE INDEX IF NOT EXISTS idx_recurring_bills_due "
                + "ON recurring_bills(enabled, deleted_at, next_run_date)");
        safeExec("CREATE UNIQUE INDEX IF NOT EXISTS uk_recurring_bill_tag "
                + "ON recurring_bill_tags(recurring_bill_id, tag_id)");
        safeExec("CREATE INDEX IF NOT EXISTS idx_analysis_chat_ledger_user_id " +
                "ON analysis_chat_messages(ledger_id, user_id, id)");
        safeExec("CREATE UNIQUE INDEX IF NOT EXISTS uk_analysis_context_ledger_user "
                + "ON analysis_chat_contexts(ledger_id, user_id)");
        safeExec("CREATE UNIQUE INDEX IF NOT EXISTS uk_analysis_usage_daily_user_date "
                + "ON analysis_usage_daily(user_id, business_date)");
        safeExec("CREATE INDEX IF NOT EXISTS idx_analysis_usage_event_user_created "
                + "ON analysis_usage_events(user_id, created_at)");
        safeExec("CREATE INDEX IF NOT EXISTS idx_transaction_tags_tag_transaction "
                + "ON transaction_tags(tag_id, transaction_id)");
    }

    private void safeExec(String sql) {
        try {
            jdbc.execute(sql);
        } catch (Exception e) {
            logger.warn("Schema SQL 执行失败(忽略): {} - {}", sql, e.getMessage());
        }
    }
}
