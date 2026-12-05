package db.migration;

import com.workflow.integration.database.api.DatabaseDialects;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** 移除开放集成配额和活跃会话计数，保留已有会话的终止时间及清理索引。 */
public class V154__remove_integration_traffic_limits extends BaseJavaMigration {
    private static final String APPLICATION = "integration_application";
    private static final String GRANT = "embed_application_grant";
    private static final String SESSION = "embed_session";

    @Override
    public boolean canExecuteInTransaction() {
        return false;
    }

    /**
     * 先移除依赖旧列的约束和索引，再清理列及计数表。已完成的 DDL 可以安全跳过。
     *
     * @param context Flyway 当前业务 schema 的连接
     * @throws SQLException 元数据读取或 DDL 执行失败时停止迁移
     */
    @Override
    public void migrate(Context context) throws SQLException {
        Connection connection = context.getConnection();
        String url = connection.getMetaData().getURL();
        String product = url.startsWith("jdbc:h2:") ? "H2"
                : DatabaseDialects.resolve(System.getenv("WORKFLOW_DATABASE_VENDOR"), url).name();
        boolean mysql = product.equals("MYSQL") || product.equals("OCEANBASE_MYSQL");
        boolean oracle = Set.of("ORACLE", "DM", "OCEANBASE_ORACLE").contains(product);

        dropChecks(connection, APPLICATION, mysql, oracle, Set.of(
                "chk_integration_application_rate_limit", "chk_integration_application_concurrency",
                "ck_integration_application_chk_integration_applicatio_ba38d02b",
                "ck_integration_application_chk_integration_applicatio_2f15421e",
                "ck_integration_applic_43473cc7", "ck_integration_applic_d9fd7748"));
        dropColumns(connection, APPLICATION, "rate_limit_per_minute", "max_concurrency");

        dropChecks(connection, GRANT, mysql, oracle, Set.of(
                "chk_embed_grant_limits", "ck_embed_application_grant_chk_embed_grant_limits",
                "ck_embed_application__1b759c12"));
        dropColumns(connection, GRANT, "max_active_sessions_per_user", "launch_limit_per_minute",
                "runtime_limit_per_minute", "max_concurrency");
        ensureCheck(connection, GRANT, mysql, oracle, "chk_embed_grant_session_ttl",
                "max_session_seconds BETWEEN 60 AND 86400");

        dropChecks(connection, SESSION, mysql, oracle, Set.of(
                "chk_embed_session_slot", "ck_embed_session_chk_embed_session_slot",
                "ck_embed_session_chk__948bab67"));
        dropCounterIndex(connection, mysql, oracle);
        dropColumns(connection, SESSION, "slot_released");

        // 终止时间仍决定上下文擦除和终态记录保留期，重命名也保留现有索引和历史值。
        if (columns(connection, SESSION).contains("slot_released_at")) {
            execute(connection, "ALTER TABLE embed_session RENAME COLUMN slot_released_at TO terminated_at");
        }
        String comment = "'会话终止时间，供终态上下文擦除和历史清理使用。'";
        execute(connection, mysql
                ? "ALTER TABLE embed_session MODIFY COLUMN terminated_at DATETIME(6) NULL COMMENT " + comment
                : "COMMENT ON COLUMN embed_session.terminated_at IS " + comment);
        ensureCheck(connection, SESSION, mysql, oracle, "chk_embed_session_termination", """
                (status = 'ACTIVE' AND terminated_at IS NULL)
                OR (status IN ('LOGGED_OUT', 'EXPIRED') AND terminated_at IS NOT NULL
                    AND revoked_at IS NULL AND revoke_reason IS NULL)
                OR (status = 'REVOKED' AND terminated_at IS NOT NULL
                    AND revoked_at IS NOT NULL AND revoke_reason IS NOT NULL)
                """);

        for (String table : new String[]{"embed_session_counter", "integration_api_request_lease",
                "integration_rate_limit_bucket"}) {
            if (oracle) {
                try (var tableRows = connection.getMetaData().getTables(
                        null, connection.getSchema(), table.toUpperCase(Locale.ROOT), new String[]{"TABLE"})) {
                    if (!tableRows.next()) {
                        continue;
                    }
                }
                execute(connection, "DROP TABLE " + table);
            } else {
                execute(connection, "DROP TABLE IF EXISTS " + table);
            }
        }
    }

    private void dropCounterIndex(Connection connection, boolean mysql, boolean oracle) throws SQLException {
        Set<String> counterIndexes = Set.of("idx_embed_session_counter_reconcile",
                "ix_embed_session_idx_embed_session_counter_reconcile", "ix_embed_session_idx__d02884b5");
        Set<String> present = new HashSet<>();
        String physicalName = connection.getMetaData().storesUpperCaseIdentifiers() || oracle
                ? SESSION.toUpperCase(Locale.ROOT) : SESSION;
        try (var rows = connection.getMetaData().getIndexInfo(connection.getCatalog(),
                mysql ? null : connection.getSchema(), physicalName, false, false)) {
            while (rows.next()) {
                String index = rows.getString("INDEX_NAME");
                if (index != null && counterIndexes.contains(index.toLowerCase(Locale.ROOT))) {
                    present.add(index);
                }
            }
        }
        for (String index : present) {
            execute(connection, mysql ? "ALTER TABLE embed_session DROP INDEX " + index : "DROP INDEX " + index);
        }
    }

    private void dropChecks(Connection connection, String table, boolean mysql, boolean oracle,
                            Set<String> retiredNames) throws SQLException {
        for (String name : checks(connection, table, mysql, oracle)) {
            if (retiredNames.contains(name.toLowerCase(Locale.ROOT))) {
                execute(connection, "ALTER TABLE " + table + (mysql ? " DROP CHECK " : " DROP CONSTRAINT ") + name);
            }
        }
    }

    private void ensureCheck(Connection connection, String table, boolean mysql, boolean oracle,
                             String name, String condition) throws SQLException {
        if (checks(connection, table, mysql, oracle).stream().noneMatch(name::equalsIgnoreCase)) {
            execute(connection, "ALTER TABLE " + table + " ADD CONSTRAINT " + name + " CHECK (" + condition + ")");
        }
    }

    private Set<String> checks(Connection connection, String table, boolean mysql, boolean oracle)
            throws SQLException {
        String sql = oracle
                ? "SELECT constraint_name FROM user_constraints WHERE LOWER(table_name) = ? AND constraint_type = 'C'"
                : """
                  SELECT constraint_name FROM information_schema.table_constraints
                  WHERE table_schema = ? AND LOWER(table_name) = ? AND constraint_type = 'CHECK'
                  """;
        Set<String> names = new HashSet<>();
        try (var statement = connection.prepareStatement(sql)) {
            if (oracle) {
                statement.setString(1, table);
            } else {
                statement.setString(1, mysql ? connection.getCatalog() : connection.getSchema());
                statement.setString(2, table);
            }
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    names.add(rows.getString(1));
                }
            }
        }
        return names;
    }

    private void dropColumns(Connection connection, String table, String... names) throws SQLException {
        Set<String> present = columns(connection, table);
        for (String column : names) {
            if (present.contains(column)) {
                execute(connection, "ALTER TABLE " + table + " DROP COLUMN " + column);
            }
        }
    }

    private Set<String> columns(Connection connection, String table) throws SQLException {
        Set<String> names = new HashSet<>();
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT * FROM " + table + " WHERE 1 = 0")) {
            var metadata = rows.getMetaData();
            for (int index = 1; index <= metadata.getColumnCount(); index++) {
                names.add(metadata.getColumnName(index).toLowerCase(Locale.ROOT));
            }
        }
        return names;
    }

    private void execute(Connection connection, String ddl) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.execute(ddl);
        }
    }
}
