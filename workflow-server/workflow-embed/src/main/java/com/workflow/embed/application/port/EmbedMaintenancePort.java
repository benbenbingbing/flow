package com.workflow.embed.application.port;

import java.time.Instant;

/**
 * Embed 持久化数据的小批量维护端口。
 *
 * <p>所有修改操作必须可重入，并由适配器放在彼此独立的小事务中。</p>
 */
public interface EmbedMaintenancePort {

    /**
     * 删除 {@code expires_at <= now} 的一批防重放记录。
     *
     * @param now 当前时间，供本方法删除过期断言{@code replays}时使用
     * @param limit 上限参数，用于限制后续查询范围和返回数量
     * @return 删除后的过期断言{@code replays}结果，供调用方继续处理
     */
    int deleteExpiredAssertionReplays(Instant now, int limit);

    /**
     * 原子把一批已到期的 ISSUED Launch 标记为 EXPIRED。
     *
     * @param now 当前时间，供本方法处理{@code expire}已签发启动记录时使用
     * @param limit 上限参数，用于限制后续查询范围和返回数量
     * @return 处理后的{@code expire}已签发启动记录结果，供调用方继续处理
     */
    int expireIssuedLaunches(Instant now, int limit);

    /**
     * 擦除在 cutoff 前进入终态的一批 Session Context 密文及关联摘要。
     *
     * @param cutoff 截止点，供本方法处理{@code erase}终态会话{@code contexts}时使用
     * @param now 当前时间，供本方法处理{@code erase}终态会话{@code contexts}时使用
     * @param limit 上限参数，用于限制后续查询范围和返回数量
     * @return 处理后的{@code erase}终态会话{@code contexts}结果，供调用方继续处理
     */
    int eraseTerminalSessionContexts(Instant cutoff, Instant now, int limit);

    /**
     * 删除超过保留期且对应 integration 幂等记录已不存在的一批回执。
     *
     * @param cutoff 截止点，供本方法删除{@code orphan}操作{@code receipts}时使用
     * @param limit 上限参数，用于限制后续查询范围和返回数量
     * @return 删除后的{@code orphan}操作{@code receipts}结果，供调用方继续处理
     */
    int deleteOrphanOperationReceipts(Instant cutoff, int limit);

    /**
     * 按 FK 清理顺序删除一批超过保留期的终态 Session。
     *
     * @param cutoff 截止点，供本方法删除终态会话时使用
     * @param limit 上限参数，用于限制后续查询范围和返回数量
     * @return 删除后的终态会话结果，供调用方继续处理
     */
    int deleteTerminalSessions(Instant cutoff, int limit);

    /**
     * 删除一批超过保留期、处于终态且已无 Session 引用的 Launch。
     *
     * @param cutoff 截止点，供本方法删除{@code unreferenced}终态启动记录时使用
     * @param limit 上限参数，用于限制后续查询范围和返回数量
     * @return 删除后的{@code unreferenced}终态启动记录结果，供调用方继续处理
     */
    int deleteUnreferencedTerminalLaunches(Instant cutoff, int limit);
}
