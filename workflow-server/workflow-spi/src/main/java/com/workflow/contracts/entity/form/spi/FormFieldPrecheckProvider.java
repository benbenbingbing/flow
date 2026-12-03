package com.workflow.contracts.entity.form.spi;

import java.util.Map;

/** 可在表单输入阶段调用的只读校验实现。业务模块通过 Spring 注册实现。 */
public interface FormFieldPrecheckProvider {

    String getCode();

    String getDisplayName();

    default int getVersion() { return 1; }

    /** 可在设计器展示的参数说明。实现可在发布校验中进一步约束参数。 */
    default Map<String, Object> configurationSchema() { return Map.of(); }

    default void validateConfiguration(Map<String, Object> configuration) { }

    /**
     * 检查当前输入。关联值来自未保存的表单，包含显式清空值。
     * 表单、实体和操作者由宿主解析，业务实现查询其他数据时须使用对应业务权限。
     * 此调用仅用于填写反馈，不能写入记录或触发业务副作用。
     */
    Result validate(Input input);

    record Input(String formId, String entityCode, String fieldCode, String recordId, String taskId,
                 String actorId, Object value, Map<String, Object> formData, Map<String, Object> configuration) { }

    record Result(boolean valid, String message) { }
}
