package com.workflow.service;

import com.workflow.process.form.infrastructure.persistence.mapper.FormConfigMapper;
import com.workflow.process.form.infrastructure.persistence.mapper.FormFieldConfigMapper;

import com.workflow.process.configuration.infrastructure.persistence.mapper.AssigneeConfigMapper;
import com.workflow.process.configuration.infrastructure.persistence.mapper.NodeConfigMapper;
import com.workflow.process.definition.application.ProcessDefinitionService;
import com.workflow.process.definition.application.port.FlowActionDesignPort;
import com.workflow.port.entity.EntityCodeCatalogPort;
import com.workflow.process.definition.infrastructure.persistence.mapper.ProcessDefinitionConfigMapper;
import com.workflow.process.definition.infrastructure.persistence.mapper.ProcessVersionHistoryMapper;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.core.result.PageResult;
import com.workflow.process.definition.api.response.ProcessDefinitionDTO;
import com.workflow.process.definition.api.response.ProcessVersionHistoryDTO;
import com.workflow.process.definition.infrastructure.persistence.record.ProcessDefinitionConfig;
import com.workflow.process.definition.infrastructure.persistence.record.ProcessVersionHistory;
import com.workflow.process.definition.application.ProcessDefinitionNodeSyncService;
import com.workflow.process.definition.application.ProcessDefinitionPreflightService;
import com.workflow.core.error.RevisionConflictException;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.repository.Deployment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 流程定义服务单元测试。
 *
 * <p>被测对象：{@link ProcessDefinitionService}，覆盖流程定义的增删改查、版本历史查询、停用等核心场景。
 */
@ExtendWith(MockitoExtension.class)
public class ProcessDefinitionServiceTest {

    @Mock
    private ProcessDefinitionConfigMapper processMapper;

    @Mock
    private ProcessVersionHistoryMapper versionHistoryMapper;

    @Mock
    private FlowActionDesignPort flowActionDesignPort;

    @Mock
    private NodeConfigMapper nodeMapper;

    @Mock
    private AssigneeConfigMapper assigneeMapper;

    @Mock
    private FormConfigMapper formMapper;

    @Mock
    private FormFieldConfigMapper fieldMapper;

    @Mock
    private RepositoryService activitiRepositoryService;

    @Mock
    private ProcessDefinitionNodeSyncService nodeSyncService;

    @Mock
    private ProcessDefinitionPreflightService preflightService;

    @Mock
    private EntityCodeCatalogPort entityCodeCatalogPort;

    @Mock
    private ObjectMapper objectMapper;

    @InjectMocks
    private ProcessDefinitionService processService;

    private ProcessDefinitionConfig testProcess;

    @BeforeEach
    void setUp() {
        testProcess = new ProcessDefinitionConfig();
        testProcess.setId("1");
        testProcess.setProcessKey("leave_process");
        testProcess.setProcessName("请假流程");
        testProcess.setDescription("员工请假审批流程");
        testProcess.setVersion(1);
        testProcess.setStatus(ProcessDefinitionConfig.ProcessStatus.DRAFT);
        testProcess.setBpmnXml("<bpmn:definitions>...</bpmn:definitions>");
        testProcess.setDraftRevision(1L);
        testProcess.setPublishedRevision(0L);
    }

    /**
     * 测试已发布流程分页：关键字与分页参数下发到 Mapper，返回记录映射为 DTO 且保留分页元数据。
     */
    @Test
    void testFindPublishedPage() {
        testProcess.setStatus(ProcessDefinitionConfig.ProcessStatus.PUBLISHED);
        Page<ProcessDefinitionConfig> dbPage = new Page<>(1, 10, true);
        dbPage.setRecords(List.of(testProcess));
        dbPage.setTotal(1L);
        when(processMapper.findPublishedPage(any(Page.class), eq("9"), eq("%请假%"))).thenReturn(dbPage);

        PageResult<ProcessDefinitionDTO> result = processService.findPublishedPage(" 请假 ", " 9 ", 1, 10);

        assertNotNull(result);
        assertEquals(1L, result.getTotal());
        assertEquals(1L, result.getPageNum());
        assertEquals(10L, result.getPageSize());
        assertEquals(1, result.getRecords().size());
        assertEquals("leave_process", result.getRecords().get(0).getProcessKey());
        verify(processMapper, times(1)).findPublishedPage(any(Page.class), eq("9"), eq("%请假%"));
    }

    /**
     * 测试可绑定流程分页：非空 currentProcessId 原样传给 Mapper，关键字转义 LIKE 通配符后小写匹配。
     */
    @Test
    void testFindBindablePageEscapesKeywordAndKeepsCurrentProcess() {
        Page<ProcessDefinitionConfig> dbPage = new Page<>(2, 20, true);
        dbPage.setRecords(List.of(testProcess));
        dbPage.setTotal(21L);
        when(processMapper.findBindablePage(any(Page.class), eq("p1"), eq("%a!%b!_c!!%"))).thenReturn(dbPage);

        PageResult<ProcessDefinitionDTO> result = processService.findBindablePage(" p1 ", " A%B_C! ", 2, 20);

        assertEquals(21L, result.getTotal());
        assertEquals(2L, result.getPageNum());
        assertEquals(20L, result.getPageSize());
        assertEquals(1, result.getRecords().size());
        verify(processMapper, times(1)).findBindablePage(any(Page.class), eq("p1"), eq("%a!%b!_c!!%"));
    }

    /**
     * 测试按 ID 查询流程定义：验证返回的 DTO 关键字段与预期一致。
     */
    @Test
    void testFindById() {
        when(processMapper.selectById("1")).thenReturn(testProcess);

        ProcessDefinitionDTO result = processService.findById("1");

        assertNotNull(result);
        assertEquals("1", result.getId());
        assertEquals("leave_process", result.getProcessKey());
    }

    /**
     * 测试按 ID 查询不存在流程：验证抛出 RuntimeException 且消息包含对应 ID。
     */
    @Test
    void testFindByIdNotFound() {
        when(processMapper.selectById("999")).thenReturn(null);

        Exception exception = assertThrows(RuntimeException.class, () -> {
            processService.findById("999");
        });

        assertEquals("Process not found: 999", exception.getMessage());
    }

    /**
     * 测试按流程 key 查询流程定义：验证返回结果的 processKey 与预期一致。
     */
    @Test
    void testFindByProcessKey() {
        when(processMapper.findByProcessKey("leave_process")).thenReturn(Optional.of(testProcess));

        ProcessDefinitionDTO result = processService.findByProcessKey("leave_process");

        assertNotNull(result);
        assertEquals("leave_process", result.getProcessKey());
    }

    /**
     * 测试按不存在的 key 查询流程：验证抛出 RuntimeException 且消息包含对应 key。
     */
    @Test
    void testFindByProcessKeyNotFound() {
        when(processMapper.findByProcessKey("not_exist")).thenReturn(Optional.empty());

        Exception exception = assertThrows(RuntimeException.class, () -> {
            processService.findByProcessKey("not_exist");
        });

        assertEquals("Process not found: not_exist", exception.getMessage());
    }

    /**
     * 测试新增流程定义：验证初始版本为 0 且状态为草稿（DRAFT）。
     */
    @Test
    void testSave() {
        ProcessDefinitionDTO dto = new ProcessDefinitionDTO();
        dto.setProcessKey("new_process");
        dto.setProcessName("新流程");

        when(processMapper.insert(any(ProcessDefinitionConfig.class))).thenReturn(1);

        ProcessDefinitionDTO result = processService.save(dto);

        assertNotNull(result);
        assertEquals("new_process", result.getProcessKey());
        assertEquals(20, result.getDefaultTaskPriority());
        assertEquals(0, result.getVersion());
        assertEquals(ProcessDefinitionConfig.ProcessStatus.DRAFT, result.getStatus());
        assertEquals(1L, result.getRevision());
        assertEquals(0L, result.getPublishedRevision());
        assertTrue(result.getHasUnpublishedChanges());
        assertNotNull(result.getDraftHash());
        assertEquals(64, result.getDraftHash().length());
    }

    /** 新建流程也必须在首次入库前清除节点异步配置。 */
    @Test
    void testSaveForcesBpmnNodesToSynchronousExecution() {
        ProcessDefinitionDTO dto = new ProcessDefinitionDTO();
        dto.setProcessKey("new_process");
        dto.setProcessName("新流程");
        dto.setBpmnXml("""
                <bpmn:definitions
                    xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                    xmlns:camunda="http://camunda.org/schema/1.0/bpmn">
                  <bpmn:process id="new_process">
                    <bpmn:userTask id="review"
                        camunda:asyncBefore="true"
                        camunda:exclusive="false"
                        camunda:candidateUsers="admin" />
                  </bpmn:process>
                </bpmn:definitions>
                """);
        when(processMapper.insert(any(ProcessDefinitionConfig.class)))
                .thenReturn(1);

        ProcessDefinitionDTO result = processService.save(dto);

        org.mockito.ArgumentCaptor<ProcessDefinitionConfig> configCaptor =
                org.mockito.ArgumentCaptor.forClass(
                        ProcessDefinitionConfig.class);
        verify(processMapper).insert(configCaptor.capture());
        String storedXml = configCaptor.getValue().getBpmnXml();
        assertFalse(storedXml.contains("camunda:asyncBefore="));
        assertFalse(storedXml.contains("camunda:exclusive="));
        assertTrue(storedXml.contains("camunda:candidateUsers=\"admin\""));
        assertEquals(storedXml, result.getBpmnXml());
    }

    /**
     * 测试更新流程定义：验证更新成功后调用了 selectById、updateById，并触发节点绑定同步。
     */
    @Test
    void testUpdate() {
        ProcessDefinitionDTO dto = new ProcessDefinitionDTO();
        dto.setProcessName("更新后的流程名");
        dto.setDescription("更新后的描述");
        dto.setBpmnXml("<bpmn:definitions>updated</bpmn:definitions>");
        dto.setExpectedRevision(1L);

        when(processMapper.selectById("1")).thenReturn(testProcess);
        when(processMapper.updateDraftCas(
                anyString(), anyLong(), any(), any(), any(), any(), anyString()))
                .thenReturn(1);

        ProcessDefinitionDTO result = processService.update("1", dto);

        assertNotNull(result);
        assertEquals(2L, result.getRevision());
        assertTrue(result.getHasUnpublishedChanges());
        verify(processMapper, times(1)).selectById("1");
        verify(processMapper, times(1)).updateDraftCas(
                eq("1"), eq(1L), eq("更新后的流程名"), eq("更新后的描述"),
                isNull(), eq("<bpmn:definitions>updated</bpmn:definitions>"), anyString());
        verify(nodeSyncService).syncBpmnNodeBindings(eq("1"), eq("<bpmn:definitions>updated</bpmn:definitions>"));
    }

    /** 流程基本信息保存默认待办优先级时写入流程扩展属性并回显。 */
    @Test
    void testUpdateWritesDefaultTaskPriorityIntoProcessXml() {
        ProcessDefinitionDTO dto = new ProcessDefinitionDTO();
        dto.setProcessName("优先级流程");
        dto.setExpectedRevision(1L);
        dto.setDefaultTaskPriority(90);
        dto.setBpmnXml("""
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                    xmlns:flowable="http://flowable.org/bpmn">
                  <bpmn:process id="leave_process">
                    <bpmn:userTask id="review" flowable:assignee="admin" />
                  </bpmn:process>
                </bpmn:definitions>
                """);
        when(processMapper.selectById("1")).thenReturn(testProcess);
        when(processMapper.updateDraftCas(
                anyString(), anyLong(), any(), any(), any(), any(), anyString()))
                .thenReturn(1);

        ProcessDefinitionDTO result = processService.update("1", dto);

        assertEquals(90, result.getDefaultTaskPriority());
        assertTrue(result.getBpmnXml().contains("name=\"defaultTaskPriority\""));
        assertTrue(result.getBpmnXml().contains("value=\"90\""));
        verify(processMapper).updateDraftCas(eq("1"), eq(1L), eq("优先级流程"), isNull(), isNull(),
                argThat((String xml) -> xml.contains("name=\"defaultTaskPriority\"") && xml.contains("value=\"90\"")),
                anyString());
    }

    /** 草稿保存边界应移除异步属性，同时保留办理人与其他节点配置。 */
    @Test
    void testUpdateForcesBpmnNodesToSynchronousExecution() {
        ProcessDefinitionDTO dto = new ProcessDefinitionDTO();
        dto.setProcessName("同步审批流程");
        dto.setExpectedRevision(1L);
        dto.setBpmnXml("""
                <bpmn:definitions
                    xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                    xmlns:flowable="http://flowable.org/bpmn">
                  <bpmn:process id="leave_process">
                    <bpmn:userTask id="review"
                        flowable:async="true"
                        flowable:asyncLeave="true"
                        flowable:exclusive="false"
                        flowable:assignee="admin" />
                  </bpmn:process>
                </bpmn:definitions>
                """);
        when(processMapper.selectById("1")).thenReturn(testProcess);
        when(processMapper.updateDraftCas(
                anyString(), anyLong(), any(), any(), any(), any(), anyString()))
                .thenReturn(1);

        ProcessDefinitionDTO result = processService.update("1", dto);

        org.mockito.ArgumentCaptor<String> xmlCaptor =
                org.mockito.ArgumentCaptor.forClass(String.class);
        verify(processMapper).updateDraftCas(
                eq("1"),
                eq(1L),
                eq("同步审批流程"),
                isNull(),
                isNull(),
                xmlCaptor.capture(),
                anyString());
        String storedXml = xmlCaptor.getValue();
        assertFalse(storedXml.contains("flowable:async="));
        assertFalse(storedXml.contains("flowable:asyncLeave="));
        assertFalse(storedXml.contains("flowable:exclusive="));
        assertTrue(storedXml.contains("flowable:assignee=\"admin\""));
        assertEquals(storedXml, result.getBpmnXml());
        verify(nodeSyncService).syncBpmnNodeBindings("1", storedXml);
    }

    /** 测试流程更新强制携带 expectedRevision，避免旧客户端绕过并发保护。 */
    @Test
    void testUpdateRequiresExpectedRevision() {
        when(processMapper.selectById("1")).thenReturn(testProcess);

        ProcessDefinitionDTO dto = new ProcessDefinitionDTO();
        dto.setProcessName("更新后的流程名");

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> processService.update("1", dto));

        assertTrue(exception.getMessage().contains("expectedRevision"));
        verify(processMapper, never()).updateDraftCas(
                anyString(), anyLong(), any(), any(), any(), any(), anyString());
    }

    /** 测试过期修订号返回服务端最新草稿，且不会执行数据库更新。 */
    @Test
    void testUpdateRejectsStaleRevisionWithCurrentDraft() {
        testProcess.setDraftRevision(3L);
        when(processMapper.selectById("1")).thenReturn(testProcess);

        ProcessDefinitionDTO dto = new ProcessDefinitionDTO();
        dto.setExpectedRevision(2L);

        RevisionConflictException exception = assertThrows(
                RevisionConflictException.class,
                () -> processService.update("1", dto));

        ProcessDefinitionDTO current = (ProcessDefinitionDTO) exception.getCurrentData();
        assertEquals(3L, current.getRevision());
        verify(processMapper, never()).updateDraftCas(
                anyString(), anyLong(), any(), any(), any(), any(), anyString());
    }

    /** 测试 CAS 更新期间发生竞态时重新读取并返回真正的服务端最新 revision。 */
    @Test
    void testUpdateTranslatesCasRaceToRevisionConflict() {
        ProcessDefinitionConfig raced = new ProcessDefinitionConfig();
        raced.setId("1");
        raced.setProcessKey("leave_process");
        raced.setProcessName("其他管理员的修改");
        raced.setBpmnXml("<bpmn:definitions>server</bpmn:definitions>");
        raced.setDraftRevision(2L);
        raced.setPublishedRevision(0L);
        when(processMapper.selectById("1")).thenReturn(testProcess, raced);
        when(processMapper.updateDraftCas(
                anyString(), anyLong(), any(), any(), any(), any(), anyString()))
                .thenReturn(0);

        ProcessDefinitionDTO dto = new ProcessDefinitionDTO();
        dto.setProcessName("本地修改");
        dto.setBpmnXml("<bpmn:definitions>local</bpmn:definitions>");
        dto.setExpectedRevision(1L);

        RevisionConflictException exception = assertThrows(
                RevisionConflictException.class,
                () -> processService.update("1", dto));

        ProcessDefinitionDTO current = (ProcessDefinitionDTO) exception.getCurrentData();
        assertEquals(2L, current.getRevision());
        assertEquals("其他管理员的修改", current.getProcessName());
    }

    /** 测试相同内容的网络重试保持幂等，不递增草稿 revision。 */
    @Test
    void testUpdateSameContentIsIdempotent() {
        when(processMapper.selectById("1")).thenReturn(testProcess);

        ProcessDefinitionDTO dto = new ProcessDefinitionDTO();
        dto.setProcessName(testProcess.getProcessName());
        dto.setDescription(testProcess.getDescription());
        dto.setCategory(testProcess.getCategory());
        dto.setBpmnXml(testProcess.getBpmnXml());
        dto.setExpectedRevision(1L);

        ProcessDefinitionDTO result = processService.update("1", dto);

        assertEquals(1L, result.getRevision());
        verify(processMapper, never()).updateDraftCas(
                anyString(), anyLong(), any(), any(), any(), any(), anyString());
    }

    /**
     * 测试更新不存在的流程定义：验证抛出 RuntimeException 且消息包含对应 ID。
     */
    @Test
    void testUpdateNotFound() {
        when(processMapper.selectById("999")).thenReturn(null);

        ProcessDefinitionDTO dto = new ProcessDefinitionDTO();
        dto.setProcessName("更新");

        Exception exception = assertThrows(RuntimeException.class, () -> {
            processService.update("999", dto);
        });

        assertEquals("Process not found: 999", exception.getMessage());
    }

    /**
     * 测试删除流程定义：验证触发了 updateById 调用（逻辑删除方式）。
     */
    @Test
    void testDelete() {
        when(processMapper.selectByIdForUpdate("1"))
                .thenReturn(testProcess);
        when(processMapper.updateById(any(ProcessDefinitionConfig.class))).thenReturn(1);

        processService.delete("1");

        verify(processMapper, times(1)).updateById(any(ProcessDefinitionConfig.class));
    }

    /** 删除流程与实体绑定共用行锁，已绑定流程不得留下悬空实体关联。 */
    @Test
    void boundProcessCannotBeDeleted() {
        when(processMapper.selectByIdForUpdate("1"))
                .thenReturn(testProcess);
        when(entityCodeCatalogPort.findEntityCodeByProcessDefinitionId("1"))
                .thenReturn("leave_request");

        var exception = assertThrows(
                com.workflow.core.error.BusinessConflictException.class,
                () -> processService.delete("1"));

        assertEquals("PROCESS_ENTITY_BINDING_IN_USE", exception.getErrorCode());
        verify(processMapper, never()).updateById(
                any(ProcessDefinitionConfig.class));
    }

    /**
     * 版本历史一次批量读取动作数量，当前版本、历史版本和无动作版本分别展示各自数量。
     */
    @Test
    void testFindVersionsByProcessId() throws Exception {
        ProcessVersionHistory version = new ProcessVersionHistory();
        version.setId("v1");
        version.setProcessConfigId("1");
        version.setProcessKey("leave_process");
        version.setVersion(1);

        ProcessVersionHistory previous = new ProcessVersionHistory();
        previous.setId("v2");
        previous.setVersion(2);
        ProcessVersionHistory current = new ProcessVersionHistory();
        current.setId("v3");
        current.setVersion(3);
        when(versionHistoryMapper.findByProcessConfigId("1")).thenReturn(List.of(current, previous, version));
        when(flowActionDesignPort.countPublishedActionsByVersionIds(List.of("v3", "v2", "v1")))
                .thenReturn(Map.of("v3", 4L, "v2", 2L));

        List<ProcessVersionHistoryDTO> result = processService.findVersionsByProcessId("1");

        assertNotNull(result);
        assertEquals(List.of(3, 2, 1), result.stream().map(ProcessVersionHistoryDTO::getVersion).toList());
        assertEquals(List.of(4L, 2L, 0L), result.stream().map(ProcessVersionHistoryDTO::getActionCount).toList());
        // 同时验证响应序列化包含前端读取的 actionCount，防止仅内部计算却未对外返回。
        var json = new ObjectMapper().valueToTree(result);
        assertEquals(4L, json.get(0).get("actionCount").asLong());
        assertEquals(0L, json.get(2).get("actionCount").asLong());
        verify(flowActionDesignPort).countPublishedActionsByVersionIds(List.of("v3", "v2", "v1"));
        verifyNoMoreInteractions(flowActionDesignPort);
    }

    /** 尚未发布的流程没有版本历史，无需继续读取动作统计。 */
    @Test
    void testFindVersionsWithoutPublishedHistory() {
        when(versionHistoryMapper.findByProcessConfigId("1")).thenReturn(List.of());

        assertTrue(processService.findVersionsByProcessId("1").isEmpty());

        verifyNoInteractions(flowActionDesignPort);
    }

    /**
     * 版本详情与版本历史列表采用同一动作数量，避免两个接口的展示不一致。
     */
    @Test
    void testFindVersionById() {
        ProcessVersionHistory version = new ProcessVersionHistory();
        version.setId("v1");
        version.setProcessKey("leave_process");
        version.setVersion(1);

        when(versionHistoryMapper.selectById("v1")).thenReturn(version);
        when(flowActionDesignPort.countPublishedActionsByVersionIds(List.of("v1")))
                .thenReturn(Map.of("v1", 3L));

        ProcessVersionHistoryDTO result = processService.findVersionById("v1");

        assertNotNull(result);
        assertEquals("v1", result.getId());
        assertEquals(3L, result.getActionCount());
    }

    /**
     * 测试按不存在的版本 ID 查询：验证抛出 RuntimeException 且消息包含对应 ID。
     */
    @Test
    void testFindVersionByIdNotFound() {
        when(versionHistoryMapper.selectById("999")).thenReturn(null);

        Exception exception = assertThrows(RuntimeException.class, () -> {
            processService.findVersionById("999");
        });

        assertEquals("Version not found: 999", exception.getMessage());
    }

    /**
     * 测试停用流程定义：验证停用后状态变为 DISABLED。
     */
    @Test
    void testDisable() {
        testProcess.setStatus(ProcessDefinitionConfig.ProcessStatus.PUBLISHED);
        when(processMapper.selectById("1")).thenReturn(testProcess);
        when(processMapper.updateById(any(ProcessDefinitionConfig.class))).thenReturn(1);

        ProcessDefinitionDTO result = processService.disable("1");

        assertNotNull(result);
        assertEquals(ProcessDefinitionConfig.ProcessStatus.DISABLED, result.getStatus());
    }

    /**
     * 测试停用不存在的流程定义：验证抛出 RuntimeException 且消息包含对应 ID。
     */
    @Test
    void testDisableNotFound() {
        when(processMapper.selectById("999")).thenReturn(null);

        Exception exception = assertThrows(RuntimeException.class, () -> {
            processService.disable("999");
        });

        assertEquals("Process not found: 999", exception.getMessage());
    }
}
