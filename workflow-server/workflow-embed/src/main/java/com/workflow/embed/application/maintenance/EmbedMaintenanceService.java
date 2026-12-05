package com.workflow.embed.application.maintenance;

import com.workflow.port.platform.model.audit.AuditAction;
import com.workflow.port.platform.model.audit.AuditModule;
import com.workflow.port.platform.model.audit.AuditResult;
import com.workflow.port.platform.model.audit.AuditRiskLevel;
import com.workflow.port.platform.model.audit.SystemAuditEvent;
import com.workflow.port.platform.SystemOperationLogPort;
import com.workflow.embed.application.port.EmbedMaintenancePort;
import com.workflow.embed.infrastructure.config.EmbedProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Embed 生产数据维护编排器。
 *
 * <p>每个适配器调用都是独立的小事务；任务之间故障隔离，避免单个脏批次阻断其余保留期
 * 处理。</p>
 */
@Service
@ConditionalOnProperty(prefix = "workflow.embed", name = "enabled", havingValue = "true")
public class EmbedMaintenanceService {

    private static final Logger log = LoggerFactory.getLogger(EmbedMaintenanceService.class);

    private final EmbedMaintenancePort maintenancePort;
    private final SystemOperationLogPort auditPort;
    private final EmbedProperties properties;
    private final Clock clock;

    /**
     * 初始化嵌入式维护服务，保存构造参数供后续方法使用。
     *
     * @param maintenancePort 维护端口依赖，保存到当前对象供后续业务方法调用
     * @param auditPort 审计端口依赖，保存到当前对象供后续业务方法调用
     * @param properties 属性集合依赖，保存到当前对象供后续业务方法调用
     * @param clock 时钟依赖，保存到当前对象供后续业务方法调用
     */
    public EmbedMaintenanceService(
            EmbedMaintenancePort maintenancePort,
            SystemOperationLogPort auditPort,
            EmbedProperties properties,
            @Qualifier("embedClock") Clock clock) {
        this.maintenancePort = maintenancePort;
        this.auditPort = auditPort;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 运行一批可重入维护工作。
     *
     * <p>{@code synchronized} 只防止同一 Pod 重叠调度；跨 Pod 安全由 SQL 的状态条件、
     * FK/NOT EXISTS 条件和小事务保证，不依赖本地锁。</p>
     *
     * @return 处理后的{@code maintain}批次结果，供调用方继续处理
     */
    @Scheduled(fixedDelayString = "${workflow.embed.maintenance-scan-ms:60000}")
    public BatchResult maintainBatch() {
        Instant now = clock.instant();
        int limit = properties.getMaintenanceBatchSize();

        int replayClaims = mutate(MaintenanceTask.ASSERTION_REPLAY_CLEANUP,
                () -> maintenancePort.deleteExpiredAssertionReplays(now, limit));
        int expiredLaunches = mutate(MaintenanceTask.LAUNCH_EXPIRY,
                () -> maintenancePort.expireIssuedLaunches(now, limit));
        int erasedContexts = mutate(MaintenanceTask.SESSION_CONTEXT_ERASURE,
                () -> maintenancePort.eraseTerminalSessionContexts(
                        now.minusSeconds(properties.getTerminalContextRetentionSeconds()),
                        now, limit));

        int receipts = mutate(MaintenanceTask.OPERATION_RECEIPT_CLEANUP,
                () -> maintenancePort.deleteOrphanOperationReceipts(
                        now.minusSeconds(properties.getOperationReceiptRetentionSeconds()),
                        limit));
        // 按 FK 顺序先删长期终态 Session，再删已经无引用的终态 Launch。
        int sessions = mutate(MaintenanceTask.TERMINAL_SESSION_CLEANUP,
                () -> maintenancePort.deleteTerminalSessions(
                        now.minusSeconds(properties.getTerminalSessionRetentionSeconds()),
                        limit));
        int launches = mutate(MaintenanceTask.TERMINAL_LAUNCH_CLEANUP,
                () -> maintenancePort.deleteUnreferencedTerminalLaunches(
                        now.minusSeconds(properties.getTerminalLaunchRetentionSeconds()),
                        limit));

        return new BatchResult(replayClaims, expiredLaunches, erasedContexts,
                receipts, sessions, launches);
    }

    /**
     * 处理{@code mutate}，并将结果传给后续步骤。
     *
     * @param task 任务，作为 {@code maintenanceFailure} 的输入影响后续处理
     * @param operation 操作标识，决定后续{@code mutate}采用的处理分支
     * @return 处理后的{@code mutate}结果，供调用方继续处理
     */
    private int mutate(MaintenanceTask task, IntSupplier operation) {
        try {
            return operation.getAsInt();
        } catch (RuntimeException error) {
            maintenanceFailure(task, error);
            return 0;
        }
    }

    /**
     * 处理维护失败，并将结果传给后续步骤。
     *
     * @param task 任务，供本方法处理维护失败时使用
     * @param error 错误，供本方法处理维护失败时使用
     */
    private void maintenanceFailure(MaintenanceTask task, RuntimeException error) {
        String exceptionType = error.getClass().getSimpleName();
        log.error("Embed maintenance step failed: task={}, exceptionType={}",
                task.tag, exceptionType);
        safeAudit(SystemAuditEvent.builder()
                .eventId(UUID.randomUUID().toString())
                .module(AuditModule.SECURITY)
                .action(AuditAction.OTHER)
                .operationName("执行 Embed 数据维护")
                .riskLevel(AuditRiskLevel.HIGH)
                .result(AuditResult.FAILURE)
                .required(false)
                .targetType("EMBED_MAINTENANCE")
                .summary("Embed 数据维护步骤失败")
                .afterData(Map.of(
                        "task", task.tag,
                        "exceptionType", exceptionType))
                .errorCode("EMBED_MAINTENANCE_FAILED")
                .createdAt(utcNow())
                .build());
    }

    /**
     * 审计基础设施故障不能阻断后续清理；这里也只记录异常类型，不输出异常消息。
     *
     * @param event 事件，作为 {@code auditPort.record} 的输入影响后续处理
     */
    private void safeAudit(SystemAuditEvent event) {
        try {
            auditPort.record(event);
        } catch (RuntimeException error) {
            log.error("Embed maintenance audit failed: exceptionType={}",
                    error.getClass().getSimpleName());
        }
    }

    /**
     * 处理UTC当前时间，并将结果传给后续步骤。
     *
     * @return 处理后的UTC当前时间结果，供调用方继续处理
     */
    private LocalDateTime utcNow() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    /**
     * 定义维护任务的可选值；调用方据此选择对应的处理分支。
     */
    enum MaintenanceTask {
        ASSERTION_REPLAY_CLEANUP("assertion_replay_cleanup"),
        LAUNCH_EXPIRY("launch_expiry"),
        SESSION_CONTEXT_ERASURE("session_context_erasure"),
        OPERATION_RECEIPT_CLEANUP("operation_receipt_cleanup"),
        TERMINAL_SESSION_CLEANUP("terminal_session_cleanup"),
        TERMINAL_LAUNCH_CLEANUP("terminal_launch_cleanup");

        private final String tag;

        /**
         * 初始化维护任务，保存构造参数供后续方法使用。
         *
         * @param tag 标签依赖，保存到当前对象供后续业务方法调用
         */
        MaintenanceTask(String tag) {
            this.tag = tag;
        }
    }

    /**
     * 封装批次的不可变数据；各分量供后续校验、传递或结果展示使用。
     *
     * @param deletedAssertionReplays 已删除断言{@code replays}，保存在对象中供后续校验、查询或展示
     * @param expiredLaunches 过期启动记录，保存在对象中供后续校验、查询或展示
     * @param erasedSessionContexts {@code erased}会话{@code contexts}，保存在对象中供后续校验、查询或展示
     * @param deletedOperationReceipts 已删除操作{@code receipts}，保存在对象中供后续校验、查询或展示
     * @param deletedTerminalSessions 已删除终态会话，保存在对象中供后续校验、查询或展示
     * @param deletedTerminalLaunches 已删除终态启动记录，保存在对象中供后续校验、查询或展示
     */
    public record BatchResult(
            int deletedAssertionReplays,
            int expiredLaunches,
            int erasedSessionContexts,
            int deletedOperationReceipts,
            int deletedTerminalSessions,
            int deletedTerminalLaunches) {
    }
}
