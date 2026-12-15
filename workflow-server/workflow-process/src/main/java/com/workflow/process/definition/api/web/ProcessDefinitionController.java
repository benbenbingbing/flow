package com.workflow.process.definition.api.web;

import com.workflow.core.security.RequiresPermission;

import com.workflow.core.result.PageResult;
import com.workflow.core.result.ApiResponse;
import com.workflow.process.definition.api.response.ProcessDefinitionDTO;
import com.workflow.process.definition.api.request.ProcessDefinitionQueryDTO;
import com.workflow.process.definition.api.request.ProcessPublishRequest;
import com.workflow.process.definition.api.response.ProcessDefinitionDiffDTO;
import com.workflow.process.definition.api.response.ProcessPublishPreviewDTO;
import com.workflow.process.definition.api.response.ProcessVersionHistoryDTO;
import com.workflow.port.migration.model.ConfigMigrationPublishRequest;
import com.workflow.process.definition.application.ProcessDefinitionService;
import com.workflow.process.definition.application.ProcessDefinitionPreflightService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 流程定义控制器
 * 
 * @description 提供流程定义相关的RESTful API接口
 *              包括流程的增删改查、发布、禁用等操作
 * @author Workflow Team
 * @version 1.0.0
 */
@RequiresPermission("process:definition:view")
@RestController
@RequestMapping("/api/process")
@RequiredArgsConstructor
public class ProcessDefinitionController {

    /**
     * 流程定义服务
     */
    private final ProcessDefinitionService processService;
    private final ProcessDefinitionPreflightService preflightService;

    /**
     * 获取流程定义分页列表
     *
     * @param query 查询条件
     * @return 分页后的流程定义列表
     */
    @GetMapping
    public ApiResponse<PageResult<ProcessDefinitionDTO>> list(ProcessDefinitionQueryDTO query) {
        return ApiResponse.success(processService.findPage(query));
    }

    /**
     * 分页查询已发布流程定义，供子流程选择器按关键字远程搜索与翻页。
     *
     * @param keyword 关键字，可为空；匹配流程名称或流程标识
     * @param excludeProcessId 需要排除的当前流程 ID，可为空
     * @param pageNum 页码，默认 1
     * @param pageSize 每页大小，默认 20，上限 100
     * @return 已发布流程定义分页结果
     */
    @GetMapping("/published")
    public ApiResponse<PageResult<ProcessDefinitionDTO>> listPublished(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String excludeProcessId,
            @RequestParam(required = false) Integer pageNum,
            @RequestParam(required = false) Integer pageSize) {
        return ApiResponse.success(
                processService.findPublishedPage(keyword, excludeProcessId, pageNum, pageSize));
    }

    /**
     * 分页查询可用于绑定的流程定义，包括当前已绑定流程和未绑定流程。
     * 传入 currentProcessId 时当前流程会纳入结果并排在首页首条，避免绑定后换绑时看不到当前流程。
     *
     * @param currentProcessId 当前绑定的流程 ID（可选）
     * @param keyword 关键字，可为空；匹配流程名称或流程标识
     * @param pageNum 页码，默认 1
     * @param pageSize 每页大小，默认 20，上限 100
     * @return 可用于绑定的流程定义分页结果
     */
    @GetMapping("/bindable")
    public ApiResponse<PageResult<ProcessDefinitionDTO>> listBindable(
            @RequestParam(required = false) String currentProcessId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer pageNum,
            @RequestParam(required = false) Integer pageSize) {
        return ApiResponse.success(
                processService.findBindablePage(currentProcessId, keyword, pageNum, pageSize));
    }

    /**
     * 根据ID获取流程定义详情
     * 
     * @param id 流程定义ID
     * @return 流程定义详情
     */
    @GetMapping("/{id}")
    public ApiResponse<ProcessDefinitionDTO> getById(@PathVariable String id) {
        return ApiResponse.success(processService.findById(id));
    }

    /**
     * 根据流程标识获取流程定义详情
     * 
     * @param processKey 流程标识（如：leave_process）
     * @return 流程定义详情
     */
    @GetMapping("/key/{processKey}")
    public ApiResponse<ProcessDefinitionDTO> getByKey(@PathVariable String processKey) {
        return ApiResponse.success(processService.findByProcessKey(processKey));
    }

    /**
     * 创建新流程定义
     * 
     * @param dto 流程定义数据
     * @return 创建后的流程定义
     */
    @PostMapping
    @RequiresPermission("process:definition:manage")
    public ApiResponse<ProcessDefinitionDTO> create(@RequestBody ProcessDefinitionDTO dto) {
        return ApiResponse.success(processService.save(dto));
    }

    /**
     * 更新流程定义
     * 
     * @param id 流程定义ID
     * @param dto 更新的流程定义数据
     * @return 更新后的流程定义
     */
    @PostMapping("/{id}/update")
    @RequiresPermission("process:definition:manage")
    public ApiResponse<ProcessDefinitionDTO> update(@PathVariable String id, @RequestBody ProcessDefinitionDTO dto) {
        return ApiResponse.success(processService.update(id, dto));
    }

    /**
     * 删除流程定义
     * 
     * @param id 流程定义ID
     * @return 操作结果
     */
    @PostMapping("/{id}/delete")
    @RequiresPermission("process:definition:manage")
    public ApiResponse<Void> delete(@PathVariable String id) {
        processService.delete(id);
        return ApiResponse.success();
    }

    /**
     * 发布流程定义
     * 发布后会部署到流程引擎，可以启动流程实例
     * 
     * @param id 流程定义ID
     * @param request 发布请求，可包含versionDescription版本说明
     * @return 发布后的流程定义
     */
    @PostMapping("/{id}/publish")
    @RequiresPermission("process:definition:publish")
    public ApiResponse<ProcessDefinitionDTO> publish(
            @PathVariable String id,
            @RequestBody(required = false) ProcessPublishRequest request) {
        return ApiResponse.success(processService.publish(id, request));
    }

    /**
     * 校验当前流程草稿并返回可定位的问题清单。
     *
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return 校验后的流程定义结果，供调用方继续处理
     */
    @PostMapping("/{id}/validate")
    @RequiresPermission("process:definition:manage")
    public ApiResponse<ProcessPublishPreviewDTO> validate(@PathVariable String id) {
        return ApiResponse.success(preflightService.preview(id));
    }

    /**
     * 生成正式发布所需的影响预览和内容绑定令牌。
     *
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return 发布后的预览结果，供调用方继续处理
     */
    @PostMapping("/{id}/publish-preview")
    @RequiresPermission("process:definition:publish")
    public ApiResponse<ProcessPublishPreviewDTO> publishPreview(@PathVariable String id) {
        return ApiResponse.success(preflightService.preview(id));
    }

    /**
     * 查询当前流程草稿与最近发布版本的结构化差异。
     *
     * @param id 目标记录 ID，后续用于定位具体数据或配置
     * @return 处理后的差异结果，供调用方继续处理
     */
    @GetMapping("/{id}/diff")
    public ApiResponse<ProcessDefinitionDiffDTO> diff(@PathVariable String id) {
        return ApiResponse.success(preflightService.diff(id));
    }

    /**
     * 禁用流程定义
     * 禁用后不能启动新的流程实例
     * 
     * @param id 流程定义ID
     * @return 禁用后的流程定义
     */
    @PostMapping("/{id}/disable")
    @RequiresPermission("process:definition:publish")
    public ApiResponse<ProcessDefinitionDTO> disable(@PathVariable String id) {
        return ApiResponse.success(processService.disable(id));
    }
    
    // ==================== 版本管理接口 ====================
    
    /**
     * 获取流程的所有版本历史
     * 
     * @param processId 流程定义ID
     * @return 版本历史列表
     */
    @GetMapping("/{processId}/versions")
    public ApiResponse<List<ProcessVersionHistoryDTO>> getVersions(@PathVariable String processId) {
        return ApiResponse.success(processService.findVersionsByProcessId(processId));
    }
    
    /**
     * 获取指定版本的历史记录详情
     * 
     * @param versionId 版本历史记录ID
     * @return 版本历史详情
     */
    @GetMapping("/versions/{versionId}")
    public ApiResponse<ProcessVersionHistoryDTO> getVersionById(@PathVariable String versionId) {
        return ApiResponse.success(processService.findVersionById(versionId));
    }
    
    /**
     * 回滚到指定版本
     * 将流程恢复到指定版本的状态（创建新版本）
     * 
     * @param processId 流程定义ID
     * @param versionId 目标版本历史记录ID
     * @param request 回滚请求，包含reason回滚原因
     * @return 更新后的流程定义
     */
    @PostMapping("/{processId}/rollback/{versionId}")
    @RequiresPermission("process:definition:publish")
    public ApiResponse<ProcessDefinitionDTO> rollbackToVersion(
            @PathVariable String processId,
            @PathVariable String versionId,
            @RequestBody(required = false) Map<String, String> request) {
        String reason = request != null ? request.get("reason") : "手动回滚";
        return ApiResponse.success(processService.rollbackToVersion(processId, versionId, reason));
    }
    
    /**
     * 删除版本
     * 
     * @param versionId 版本ID
     * @return 操作结果
     */
    @PostMapping("/versions/{versionId}")
    @RequiresPermission("process:definition:manage")
    public ApiResponse<Void> deleteVersion(@PathVariable String versionId) {
        processService.deleteVersion(versionId);
        return ApiResponse.success();
    }
    
    /**
     * 测试节点解析（开发测试用）
     *
     * @param processId 流程ID，后续用于处理测试{@code parse}节点集合时定位或关联目标
     * @return 处理后的测试{@code parse}节点集合结果，供调用方继续处理
     */
    @PostMapping("/{processId}/test-parse")
    @RequiresPermission("process:definition:manage")
    public ApiResponse<String> testParseNodes(@PathVariable String processId) {
        try {
            processService.testParseNodes(processId);
            return ApiResponse.success("解析完成，请查看日志");
        } catch (Exception e) {
            return ApiResponse.error("解析失败: " + e.getMessage());
        }
    }
}
