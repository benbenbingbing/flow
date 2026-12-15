package com.workflow.process.task.application;

import com.workflow.process.task.application.model.TaskInboxQuery;

import com.workflow.core.result.PageResult;
import com.workflow.entity.definition.application.EntityStatusService;
import com.workflow.process.task.api.response.TaskVO;
import com.workflow.process.task.infrastructure.persistence.mapper.TaskInboxMapper;
import com.workflow.process.task.infrastructure.persistence.record.ProcessTask;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 工作台的分页读模型；未回填时返回 empty 让调用方保留原有完整读取语义。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TaskInboxQueryService {
    private static final int SYNC_BACKFILL_LIMIT = 100;
    /** 同一记录同步回填连续失败多少次后进入退避，避免脏数据让每次列表请求都重复重试。 */
    private static final int BACKOFF_FAILURE_THRESHOLD = 3;
    /** 退避窗口：失败达到阈值后，该窗口内不再随请求同步重试，交由定时回填恢复。 */
    private static final long BACKOFF_MILLIS = 10 * 60 * 1000L;

    private final TaskInboxMapper mapper;
    private final EntityStatusService statusService;
    private final TaskInboxProjectionService projectionService;
    /** 回填失败退避状态：进程内缓存即可，定时回填成功或窗口过期后自动恢复。 */
    private final java.util.Map<Long, BackoffState> backoffs = new java.util.concurrent.ConcurrentHashMap<>();

    @Value("${workflow.task-inbox.read-model-enabled:true}")
    private boolean enabled = true;

    /**
     * 只有用户可见范围的摘要全部就绪才切换。返回 empty 表示回退，不代表列表没有记录。
     * 故障不会伪装为空列表；日期/关键词/总数均由同一数据库条件计算。
     */
    @Transactional(readOnly = true)
    public Optional<PageResult<TaskVO>> findPage(TaskInboxQuery query) {
        if (!enabled || mapper.countUnready(query) > 0) return Optional.empty();
        long total = mapper.count(query);
        Map<String, Map<String, String>> statusNames = new HashMap<>();
        var records = query.getOffset() >= total ? java.util.List.<TaskVO>of()
                : mapper.selectPage(query).stream().map(task -> toVO(task, statusNames)).toList();
        return Optional.of(new PageResult<>(records, total, query.getPageNum(), query.getPageSize()));
    }

    /**
     * 请求内同步回填当前用户列表范围内的少量未就绪任务，每条独立事务提交。
     * 返回 true 表示有记录被回填，调用方应重新查询读模型而不是回退全量加载；
     * 回填失败保留未就绪状态，仍由定时回填重试并允许调用方走旧路径。
     * 同一记录连续失败达到阈值后退避，避免脏数据让该用户的每次列表请求都重复重试。
     */
    public boolean backfillPending(TaskInboxQuery query) {
        if (!enabled) return false;
        List<Long> ids = mapper.unreadyIds(query, SYNC_BACKFILL_LIMIT);
        if (ids.isEmpty()) return false;
        long now = System.currentTimeMillis();
        boolean backfilled = false;
        for (Long id : ids) {
            if (inBackoff(id, now)) continue;
            try {
                projectionService.backfill(id);
                backoffs.remove(id);
                backfilled = true;
            } catch (RuntimeException failure) {
                recordFailure(id, now);
                log.debug("待办摘要同步回填失败，保留未就绪: taskRowId={}, failureType={}, backoffFailures={}",
                        id, failure.getClass().getSimpleName(), backoffs.get(id).failures);
            }
        }
        return backfilled;
    }

    /** 失败未达阈值或退避窗口已过都不算退避；窗口清理懒进行，避免额外定时任务。 */
    private boolean inBackoff(Long id, long now) {
        BackoffState state = backoffs.get(id);
        return state != null
                && state.failures >= BACKOFF_FAILURE_THRESHOLD
                && now - state.lastAttemptAt < BACKOFF_MILLIS;
    }

    private void recordFailure(Long id, long now) {
        backoffs.merge(id, new BackoffState(1, now), (oldState, ignored) ->
                new BackoffState(oldState.failures + 1, now));
    }

    /** 单条记录的回填失败计数与最近尝试时间。 */
    private record BackoffState(int failures, long lastAttemptAt) {
    }

    /** 纯摘要映射；状态字典按实体缓存，绝不在逐条映射时读取历史流程或业务详情。 */
    private TaskVO toVO(ProcessTask task, Map<String, Map<String, String>> statusNames) {
        TaskVO vo = TaskListViewMapper.fromMirror(task);
        vo.setName(task.getBusinessName());
        vo.setCode(task.getBusinessCode());
        vo.setDataName(task.getBusinessDataName());
        vo.setCurrentTaskName(task.getBusinessCurrentTaskName());
        vo.setEntityStatus(task.getBusinessStatus());
        if (task.getEntityCode() != null && task.getBusinessStatus() != null) {
            vo.setEntityStatusText(statusNames.computeIfAbsent(task.getEntityCode(), statusService::getStatusNameMap)
                    .get(task.getBusinessStatus()));
        }
        return vo;
    }

}
