package com.workflow.process.configuration.application;

import com.workflow.process.form.api.response.FormConfigDTO;
import com.workflow.process.form.api.response.FormFieldConfigDTO;
import com.workflow.process.form.infrastructure.persistence.mapper.FormConfigMapper;
import com.workflow.process.form.infrastructure.persistence.mapper.FormFieldConfigMapper;
import com.workflow.process.form.infrastructure.persistence.record.FormConfig;
import com.workflow.process.form.infrastructure.persistence.record.FormFieldConfig;

import com.workflow.process.configuration.api.model.AssigneeConfigDTO;
import com.workflow.process.configuration.api.model.NodeConfigDTO;
import com.workflow.process.configuration.infrastructure.persistence.mapper.AssigneeConfigMapper;
import com.workflow.process.configuration.infrastructure.persistence.mapper.NodeConfigMapper;
import com.workflow.process.configuration.infrastructure.persistence.record.AssigneeConfig;
import com.workflow.process.configuration.infrastructure.persistence.record.NodeConfig;
import com.workflow.process.definition.infrastructure.persistence.mapper.ProcessDefinitionConfigMapper;
import com.workflow.process.definition.infrastructure.persistence.record.ProcessDefinitionConfig;

import com.workflow.port.platform.model.audit.AuditAction;
import com.workflow.port.platform.model.audit.AuditModule;
import com.workflow.port.platform.model.audit.AuditRiskLevel;
import com.workflow.port.platform.audit.annotation.SystemAudit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 流程节点配置服务。
 *
 * <p>管理流程节点的基础配置、审批人配置与表单配置，提供节点配置的查询、
 * 新增（含级联保存审批人、表单及表单字段）与删除能力。</p>
 */
@Service
@RequiredArgsConstructor
public class NodeConfigService {
    
    /** 节点配置 Mapper */
    private final NodeConfigMapper nodeMapper;
    /** 流程定义配置 Mapper */
    private final ProcessDefinitionConfigMapper processMapper;
    /** 审批人配置 Mapper */
    private final AssigneeConfigMapper assigneeMapper;
    /** 表单配置 Mapper */
    private final FormConfigMapper formMapper;
    /** 表单字段配置 Mapper */
    private final FormFieldConfigMapper fieldMapper;
    
    /**
     * 查询指定流程下的所有节点配置（含审批人、表单及字段）。
     *
     * @param processId 流程配置ID
     * @return 节点配置列表
     */
    @Transactional(readOnly = true)
    public List<NodeConfigDTO> findByProcessId(String processId) {
        return nodeMapper.findByProcessConfigId(processId).stream()
                .map(this::convertToDTO)
                .collect(Collectors.toList());
    }
    
    /**
     * 根据节点配置ID查询详情（含审批人、表单及字段）。
     *
     * @param id 节点配置ID
     * @return 节点配置详情
     * @throws RuntimeException 节点不存在时抛出
     */
    @Transactional(readOnly = true)
    public NodeConfigDTO findById(String id) {
        NodeConfig node = nodeMapper.selectById(id);
        if (node == null) {
            throw new RuntimeException("Node not found: " + id);
        }
        return convertToDTO(node);
    }
    
    /**
     * 保存节点配置，并级联保存审批人、表单及表单字段。
     *
     * @param processId 所属流程配置ID
     * @param dto       节点配置数据
     * @return 保存后的节点配置
     * @throws RuntimeException 所属流程不存在时抛出
     */
    @Transactional
    @SystemAudit(
            module = AuditModule.PROCESS,
            action = AuditAction.CONFIGURE,
            operation = "保存流程节点配置",
            risk = AuditRiskLevel.HIGH,
            targetType = "PROCESS_NODE",
            targetIdArg = 0,
            captureArguments = true,
            captureResult = true)
    public NodeConfigDTO save(String processId, NodeConfigDTO dto) {
        ProcessDefinitionConfig process = processMapper.selectById(processId);
        if (process == null) {
            throw new RuntimeException("Process not found: " + processId);
        }
        
        NodeConfig node = convertToEntity(dto);
        node.setProcessConfigId(processId);
        nodeMapper.insert(node);
        
        // Save assignees
        if (dto.getAssignees() != null) {
            for (AssigneeConfigDTO assigneeDTO : dto.getAssignees()) {
                AssigneeConfig assignee = convertToEntity(assigneeDTO);
                assignee.setNodeConfigId(node.getId());
                assigneeMapper.insert(assignee);
            }
        }
        
        // Save forms
        if (dto.getForms() != null) {
            for (FormConfigDTO formDTO : dto.getForms()) {
                FormConfig form = convertToEntity(formDTO);
                form.setNodeConfigId(node.getId());
                formMapper.insert(form);
                
                // Save form fields
                if (formDTO.getFields() != null) {
                    for (FormFieldConfigDTO fieldDTO : formDTO.getFields()) {
                        FormFieldConfig field = convertToEntity(fieldDTO);
                        field.setFormConfigId(form.getId());
                        fieldMapper.insert(field);
                    }
                }
            }
        }
        
        return convertToDTO(node);
    }
    
    /**
     * 删除指定节点配置。
     *
     * @param id 节点配置ID
     */
    @Transactional
    @SystemAudit(
            module = AuditModule.PROCESS,
            action = AuditAction.DELETE,
            operation = "删除流程节点配置",
            risk = AuditRiskLevel.HIGH,
            targetType = "PROCESS_NODE",
            targetIdArg = 0)
    public void delete(String id) {
        nodeMapper.deleteById(id);
    }
    
    /**
     * 将节点配置实体转换为DTO，并加载关联的审批人、表单及字段
     *
     * @param node 节点，作为 {@code dto.setId} 的输入影响后续处理
     * @return 转换后的截止DTO结果，供调用方继续处理
     */
    private NodeConfigDTO convertToDTO(NodeConfig node) {
        NodeConfigDTO dto = new NodeConfigDTO();
        dto.setId(node.getId());
        dto.setNodeId(node.getNodeId());
        dto.setNodeName(node.getNodeName());
        dto.setNodeType(node.getNodeType());
        dto.setConfigJson(node.getConfigJson());
        dto.setSkipNode(node.getSkipNode());
        
        // Load assignees
        List<AssigneeConfig> assignees = assigneeMapper.findByNodeConfigId(node.getId());
        if (assignees != null && !assignees.isEmpty()) {
            dto.setAssignees(assignees.stream()
                    .map(this::convertToDTO)
                    .collect(Collectors.toList()));
        }
        
        // Load forms
        List<FormConfig> forms = formMapper.findByNodeConfigId(node.getId());
        if (forms != null && !forms.isEmpty()) {
            dto.setForms(forms.stream()
                    .map(this::convertToDTO)
                    .collect(Collectors.toList()));
        }
        
        return dto;
    }
    
    /**
     * 转换截止DTO；输出作为后续校验或处理的输入。
     *
     * @param assignee 办理人，作为 {@code dto.setId} 的输入影响后续处理
     * @return 转换后的截止DTO结果，供调用方继续处理
     */
    private AssigneeConfigDTO convertToDTO(AssigneeConfig assignee) {
        AssigneeConfigDTO dto = new AssigneeConfigDTO();
        dto.setId(assignee.getId());
        dto.setAssigneeType(assignee.getAssigneeType());
        dto.setAssigneeValue(assignee.getAssigneeValue());
        dto.setAssigneeName(assignee.getAssigneeName());
        dto.setPriority(assignee.getPriority());
        return dto;
    }
    
    /**
     * 转换截止DTO；输出作为后续校验或处理的输入。
     *
     * @param form 表单，作为 {@code dto.setId} 的输入影响后续处理
     * @return 转换后的截止DTO结果，供调用方继续处理
     */
    private FormConfigDTO convertToDTO(FormConfig form) {
        FormConfigDTO dto = new FormConfigDTO();
        dto.setId(form.getId());
        dto.setFormName(form.getFormName());
        dto.setFormKey(form.getFormKey());
        dto.setDescription(form.getDescription());
        dto.setIsReadonly(form.getIsReadonly());
        
        // Load form fields
        List<FormFieldConfig> fields = fieldMapper.findByFormConfigId(form.getId());
        if (fields != null && !fields.isEmpty()) {
            dto.setFields(fields.stream()
                    .map(this::convertToDTO)
                    .collect(Collectors.toList()));
        }
        
        return dto;
    }
    
    /**
     * 转换截止DTO；输出作为后续校验或处理的输入。
     *
     * @param field 字段，作为 {@code dto.setId} 的输入影响后续处理
     * @return 转换后的截止DTO结果，供调用方继续处理
     */
    private FormFieldConfigDTO convertToDTO(FormFieldConfig field) {
        FormFieldConfigDTO dto = new FormFieldConfigDTO();
        dto.setId(field.getId());
        dto.setFieldName(field.getFieldName());
        dto.setFieldKey(field.getFieldKey());
        dto.setFieldType(field.getFieldType());
        dto.setIsRequired(field.getIsRequired());
        dto.setDefaultValue(field.getDefaultValue());
        dto.setValidateRules(field.getValidateRules());
        dto.setSortOrder(field.getSortOrder());
        return dto;
    }
    
    /**
     * 转换节点自有表单字段；该旧模型不能绑定数据字典，选择字段应改用实体表单。
     *
     * @param dto DTO，作为 {@code node.setId} 的输入影响后续处理
     * @return 转换后的截止实体结果，供调用方继续处理
     */
    private NodeConfig convertToEntity(NodeConfigDTO dto) {
        NodeConfig node = new NodeConfig();
        node.setId(dto.getId());
        node.setNodeId(dto.getNodeId());
        node.setNodeName(NodeDisplayName.resolve(dto.getNodeId(), dto.getNodeName()));
        node.setNodeType(dto.getNodeType());
        node.setConfigJson(dto.getConfigJson());
        node.setSkipNode(dto.getSkipNode());
        return node;
    }
    
    /**
     * 转换截止实体；输出作为后续校验或处理的输入。
     *
     * @param dto DTO，作为 {@code assignee.setId} 的输入影响后续处理
     * @return 转换后的截止实体结果，供调用方继续处理
     */
    private AssigneeConfig convertToEntity(AssigneeConfigDTO dto) {
        AssigneeConfig assignee = new AssigneeConfig();
        assignee.setId(dto.getId());
        assignee.setAssigneeType(dto.getAssigneeType());
        assignee.setAssigneeValue(dto.getAssigneeValue());
        assignee.setAssigneeName(dto.getAssigneeName());
        assignee.setPriority(dto.getPriority());
        return assignee;
    }
    
    /**
     * 转换截止实体；输出作为后续校验或处理的输入。
     *
     * @param dto DTO，作为 {@code form.setId} 的输入影响后续处理
     * @return 转换后的截止实体结果，供调用方继续处理
     */
    private FormConfig convertToEntity(FormConfigDTO dto) {
        FormConfig form = new FormConfig();
        form.setId(dto.getId());
        form.setFormName(dto.getFormName());
        form.setFormKey(dto.getFormKey());
        form.setDescription(dto.getDescription());
        form.setIsReadonly(dto.getIsReadonly());
        return form;
    }
    
    /**
     * 转换截止实体；输出作为后续校验或处理的输入。
     *
     * @param dto 待保存字段
     * @return 不含内嵌候选的持久化字段
     * @throws IllegalArgumentException 仍提交旧内嵌选项或无候选来源的选择字段
     */
    private FormFieldConfig convertToEntity(FormFieldConfigDTO dto) {
        FormFieldConfig field = new FormFieldConfig();
        field.setId(dto.getId());
        field.setFieldName(dto.getFieldName());
        field.setFieldKey(dto.getFieldKey());
        field.setFieldType(dto.getFieldType());
        field.setIsRequired(dto.getIsRequired());
        field.setDefaultValue(dto.getDefaultValue());
        if (org.springframework.util.StringUtils.hasText(dto.getOptionsJson())
                || java.util.Set.of("SELECT", "MULTI_SELECT", "SELECT_MULTIPLE", "RADIO", "CHECKBOX")
                    .contains(String.valueOf(dto.getFieldType()).toUpperCase(java.util.Locale.ROOT))) {
            throw new IllegalArgumentException("不再支持内嵌选项，请使用绑定数据字典的实体表单");
        }
        field.setValidateRules(dto.getValidateRules());
        field.setSortOrder(dto.getSortOrder());
        return field;
    }
}
