package com.workflow.biz.project.custom;

import com.workflow.contracts.entity.list.model.DataScopePlan;
import com.workflow.contracts.entity.list.model.EntityListQueryFields;
import com.workflow.contracts.entity.ui.context.ListInvocationContext;
import com.workflow.contracts.entity.ui.context.UiInvocationContext;
import com.workflow.contracts.entity.ui.model.UiDataSourceUsages;
import com.workflow.contracts.entity.ui.spi.UiDataSourceProvider;
import com.workflow.core.logging.LogValue;
import com.workflow.core.result.PageResult;
import com.workflow.entity.data.api.response.EntityDataDTO;
import com.workflow.entity.data.application.EntityDataDynamicService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 项目扩展验收列表的 LIST_LOAD 替代步骤，读取已存在的实体记录。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProjectCustomListLoadProvider implements UiDataSourceProvider {

    public static final String CODE = "PROJECT_CUSTOM_LIST_LOAD";

    private final EntityDataDynamicService records;

    @Override
    public String getCode() {
        return CODE;
    }

    @Override
    public String getDisplayName() {
        return "项目列表加载查询";
    }

    /**
     * 使用平台的只读分页入口，将列表传入的筛选与排序应用到当前用户可访问的记录。
     * 返回真实记录 ID 和验收列，列表运行时据此复核数据范围并计算按钮权限。
     */
    @Override
    public Object execute(UiInvocationContext context, DataScopePlan scope,
                          Map<String, Object> configuration, Map<String, Object> input) {
        if (!(context instanceof ListInvocationContext list)
                || !UiDataSourceUsages.LIST_LOAD.equals(list.usage())) {
            throw new IllegalArgumentException("项目列表加载查询只支持 LIST_LOAD");
        }
        int pageNum = list.pageNum() == null ? 1 : list.pageNum();
        int pageSize = list.pageSize() == null ? 20 : list.pageSize();
        if (scope == null || !scope.allowed()) {
            return new PageResult<>(List.of(), 0, pageNum, pageSize);
        }

        Map<String, Object> filters = new LinkedHashMap<>();
        if (input.get(EntityListQueryFields.FILTERS) instanceof Map<?, ?> supplied) {
            supplied.forEach((key, value) -> filters.put(String.valueOf(key), value));
        }
        String sortField = (String) input.get(EntityListQueryFields.SORT_FIELD);
        String sortDirection = (String) input.get(EntityListQueryFields.SORT_DIRECTION);
        // 调用实体分页服务以应用行权限，避免重入 LIST_LOAD 或用自造记录绕过复核。
        PageResult<EntityDataDTO> page = records.findPage(list.entityCode(), list.listKey(),
                filters, pageNum, pageSize, sortField, sortDirection);
        log.info("项目 LIST_LOAD 查询: entityCode={}, listKey={}, pageNum={}, pageSize={}, sortField={}, filterKeys={}",
                LogValue.safe(list.entityCode()), LogValue.safe(list.listKey()), pageNum, pageSize,
                LogValue.safe(sortField), filters.keySet());
        return new PageResult<>(page.getRecords().stream().map(this::projectRow).toList(),
                page.getTotal(), page.getPageNum(), page.getPageSize());
    }

    /** 只返回验收列表声明的业务展示列，验收标记仅用于本次响应。 */
    private Map<String, Object> projectRow(EntityDataDTO record) {
        Map<String, Object> data = new LinkedHashMap<>();
        for (String field : List.of("name", "acceptance_scene", "acceptance_score")) {
            if (record.getData() != null && record.getData().containsKey(field)) {
                data.put(field, record.getData().get(field));
            }
        }
        data.put("provider_trace", CODE + " 已执行");
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", record.getId());
        row.put("name", record.getName());
        row.put("data", data);
        return row;
    }
}
