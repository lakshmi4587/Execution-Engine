package com.company.durable;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

public class JdbcStepStore implements StepStore {
    private final DataSource dataSource;

    public JdbcStepStore(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void initialize() {
        String ddl = """
                CREATE TABLE IF NOT EXISTS durable_steps (
                    workflow_id TEXT NOT NULL,
                    step_key TEXT NOT NULL,
                    status TEXT NOT NULL,
                    output_json TEXT,
                    error_message TEXT,
                    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                    PRIMARY KEY (workflow_id, step_key)
                )
                """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(ddl)) {
            stmt.execute();
        } catch (SQLException e) {
            throw new DurableExecutionException("Failed to initialize durable_steps table", e);
        }
    }

    @Override
    public StepAcquireResult acquireStep(String workflowId, String stepKey, Duration zombieTimeout) {
        String select = """
                SELECT status, output_json, error_message, updated_at
                FROM durable_steps
                WHERE workflow_id = ? AND step_key = ?
                FOR UPDATE
                """;

        String insert = """
                INSERT INTO durable_steps (workflow_id, step_key, status, output_json, error_message, created_at, updated_at)
                VALUES (?, ?, ?, NULL, NULL, NOW(), NOW())
                """;

        String reclaim = """
                UPDATE durable_steps
                SET status = ?, output_json = NULL, error_message = NULL, updated_at = NOW()
                WHERE workflow_id = ? AND step_key = ?
                """;

        Instant staleBefore = Instant.now().minus(zombieTimeout);

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement selectStmt = conn.prepareStatement(select)) {
                selectStmt.setString(1, workflowId);
                selectStmt.setString(2, stepKey);

                try (ResultSet rs = selectStmt.executeQuery()) {
                    if (!rs.next()) {
                        try (PreparedStatement insertStmt = conn.prepareStatement(insert)) {
                            insertStmt.setString(1, workflowId);
                            insertStmt.setString(2, stepKey);
                            insertStmt.setString(3, StepStatus.IN_PROGRESS.name());
                            insertStmt.executeUpdate();
                        }
                        conn.commit();
                        return StepAcquireResult.acquired();
                    }

                    StepStatus status = StepStatus.valueOf(rs.getString("status"));
                    String outputJson = rs.getString("output_json");
                    Timestamp updatedAt = rs.getTimestamp("updated_at");
                    Instant updated = updatedAt.toInstant();

                    if (status == StepStatus.COMPLETED) {
                        conn.commit();
                        return StepAcquireResult.cached(outputJson);
                    }

                    if (status == StepStatus.IN_PROGRESS && updated.isAfter(staleBefore)) {
                        conn.commit();
                        return StepAcquireResult.blocked();
                    }

                    try (PreparedStatement reclaimStmt = conn.prepareStatement(reclaim)) {
                        reclaimStmt.setString(1, StepStatus.IN_PROGRESS.name());
                        reclaimStmt.setString(2, workflowId);
                        reclaimStmt.setString(3, stepKey);
                        reclaimStmt.executeUpdate();
                    }

                    conn.commit();
                    return StepAcquireResult.acquired();
                }
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DurableExecutionException("Failed to acquire step " + stepKey, e);
        }
    }

    @Override
    public void markCompleted(String workflowId, String stepKey, String outputJson) {
        String sql = """
                UPDATE durable_steps
                SET status = ?, output_json = ?, error_message = NULL, updated_at = NOW()
                WHERE workflow_id = ? AND step_key = ? AND status = ?
                """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, StepStatus.COMPLETED.name());
            stmt.setString(2, outputJson);
            stmt.setString(3, workflowId);
            stmt.setString(4, stepKey);
            stmt.setString(5, StepStatus.IN_PROGRESS.name());
            int updated = stmt.executeUpdate();
            if (updated == 0) {
                throw new DurableExecutionException("Failed to mark step completed: " + stepKey);
            }
        } catch (SQLException e) {
            throw new DurableExecutionException("Failed to mark step completed: " + stepKey, e);
        }
    }

    @Override
    public void markFailed(String workflowId, String stepKey, String errorMessage) {
        String sql = """
                UPDATE durable_steps
                SET status = ?, error_message = ?, updated_at = NOW()
                WHERE workflow_id = ? AND step_key = ?
                """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, StepStatus.FAILED.name());
            stmt.setString(2, errorMessage);
            stmt.setString(3, workflowId);
            stmt.setString(4, stepKey);
            stmt.executeUpdate();
        } catch (SQLException e) {
            throw new DurableExecutionException("Failed to mark step failed: " + stepKey, e);
        }
    }
}
