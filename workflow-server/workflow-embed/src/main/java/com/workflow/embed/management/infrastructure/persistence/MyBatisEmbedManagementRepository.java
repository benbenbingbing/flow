package com.workflow.embed.management.infrastructure.persistence;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workflow.port.entity.EntityFormPort.ResolvedForm;
import com.workflow.port.entity.EntityFormPort;
import com.workflow.embed.management.domain.EmbedManagementModel.ReleaseState;
import com.workflow.embed.management.domain.EmbedManagementModel.ResolvedResource;
import com.workflow.embed.management.domain.EmbedManagementModel.SurfaceType;
import com.workflow.embed.management.infrastructure.persistence.ManagementPersistenceRows.FormTargetRow;
import com.workflow.embed.management.infrastructure.persistence.ManagementPersistenceRows.ListTargetRow;
import com.workflow.embed.management.infrastructure.persistence.ManagementPersistenceRows.ReleaseRow;
import com.workflow.embed.management.application.port.EmbedManagementRepository;
import java.util.Set;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

/** MyBatis 驱动的 Embed 管理持久化适配器。 */
@Repository
public class MyBatisEmbedManagementRepository implements EmbedManagementRepository {

    private final EmbedManagementMapper mapper;
    private final PublishedUiResourceSnapshotParser snapshotParser;
    private final EntityFormPort newDataFormRuntimePort;

    /**
     * 初始化MyBatis嵌入式管理仓储，保存构造参数供后续方法使用。
     *
     * @param mapper 映射器依赖，保存到当前对象供后续业务方法调用
     * @param objectMapper 对象映射器，保存在对象中供后续校验、查询或展示
     * @param newDataFormRuntimePort 新数据表单运行时端口依赖，保存到当前对象供后续业务方法调用
     */
    public MyBatisEmbedManagementRepository(
            EmbedManagementMapper mapper,
            ObjectMapper objectMapper,
            EntityFormPort newDataFormRuntimePort) {
        this.mapper = mapper;
        this.snapshotParser = new PublishedUiResourceSnapshotParser(objectMapper);
        this.newDataFormRuntimePort = newDataFormRuntimePort;
    }

    /**
     * 处理下一步发布版本修订版本，并将结果传给后续步骤。
     *
     * @param viewId 视图ID，后续用于处理下一步发布版本修订版本时定位或关联目标
     * @return 处理后的下一步发布版本修订版本结果，供调用方继续处理
     */
    @Override
    public long nextReleaseRevision(String viewId) {
        return mapper.nextReleaseRevision(viewId);
    }

    /**
     * 插入发布版本；后续读取或执行将使用更新后的状态。
     *
     * @param release 发布版本，供本方法插入发布版本时使用
     */
    @Override
    public void insertRelease(ReleaseState release) {
        mapper.insertRelease(row(release));
    }

    /**
     * 按配置哈希查询发布版本状态；结果供后续展示或处理。
     *
     * @param viewId 视图ID，后续用于查询发布版本配置哈希时定位或关联目标
     * @param configHash 配置哈希，作为 {@code release} 的输入影响后续处理
     * @return 符合条件的发布版本状态结果，供调用方继续处理
     */
    @Override
    public ReleaseState findReleaseByConfigHash(
            String viewId, String configHash) {
        return release(mapper.findReleaseByConfigHash(viewId, configHash));
    }

    /**
     * 解析已发布资源；输出作为后续校验或处理的输入。
     *
     * @param surfaceType 界面类型标识，决定后续已发布资源采用的处理分支
     * @param target 目标，作为 {@code text} 的输入影响后续处理
     * @param releasePolicy 发布版本策略，作为 {@code text} 的输入影响后续处理
     * @return 解析后的已发布资源结果，供调用方继续处理
     */
    @Override
    public ResolvedResource resolvePublishedResource(
            SurfaceType surfaceType, JsonNode target, JsonNode releasePolicy) {
        String strategy = text(releasePolicy, "strategy");
        if (!Set.of("PINNED", "FOLLOW_ACTIVE").contains(strategy)) {
            return null;
        }
        String entityCode = text(target, "entityCode");
        String listReleaseId = "PINNED".equals(strategy)
                ? text(releasePolicy, "listReleaseId") : null;
        String formReleaseId = "PINNED".equals(strategy)
                ? text(releasePolicy, "formReleaseId") : null;
        ListTargetRow list = null;
        String listKey = null;
        if (surfaceType == SurfaceType.LIST) {
            listKey = text(target, "listKey");
            if ("PINNED".equals(strategy) && !StringUtils.hasText(listReleaseId)) {
                return null;
            }
            list = mapper.findListTarget(entityCode, listKey, listReleaseId);
            if (list == null) {
                return null;
            }
        }
        String formId = firstText(target, "formId", "defaultFormId");
        FormTargetRow form = null;
        if (surfaceType == SurfaceType.LIST
                && !StringUtils.hasText(formId)
                && "FOLLOW_ACTIVE".equals(strategy)) {
            // 管理员只选实体和列表；每次 Launch 复用 Flow 原生
            // new-data 解析（默认表单，无默认时回退流程首个可达用户任务）。
            // 只将当次解析出的精确发布坐标写入 Runtime Snapshot，
            // 后续 ACTIVE 变化不影响已打开 Session。
            ResolvedForm resolvedForm =
                    newDataFormRuntimePort.resolveNewRecordForm(entityCode)
                            .orElse(null);
            if (resolvedForm != null) {
                formId = resolvedForm.formId();
                formReleaseId = resolvedForm.releaseId();
                form = mapper.findFormTarget(
                        entityCode, formId, formReleaseId);
                if (form == null
                        || !java.util.Objects.equals(
                                form.releaseVersion(),
                                resolvedForm.releaseVersion().longValue())) {
                    return null;
                }
            }
        }
        if (surfaceType == SurfaceType.FORM || StringUtils.hasText(formId)) {
            if (!StringUtils.hasText(formId)
                    || ("PINNED".equals(strategy) && !StringUtils.hasText(formReleaseId))) {
                return null;
            }
            if (form == null) {
                form = mapper.findFormTarget(
                        entityCode, formId, formReleaseId);
            }
            if (form == null) {
                return null;
            }
        }

        return snapshotParser.parse(surfaceType, entityCode, listKey, formId,
                list, form, mapper.findFields(entityCode));
    }

    @Override
    public String findPublishedFormEntityCode(String formId) {
        return mapper.findPublishedFormEntityCode(formId);
    }

    /**
     * 处理发布版本，并将结果传给后续步骤。
     *
     * @param row 行，作为 {@code ReleaseState} 的输入影响后续处理
     * @return 处理后的发布版本结果，供调用方继续处理
     */
    private ReleaseState release(ReleaseRow row) {
        return row == null ? null : new ReleaseState(
                row.id(), row.viewId(), row.revision(), SurfaceType.valueOf(row.surfaceType()),
                row.entityCode(), row.listKey(), row.defaultFormId(), row.listReleaseId(),
                row.listReleaseVersion(), row.formReleaseId(), row.formReleaseVersion(),
                row.entryModesJson(), row.capabilitiesJson(), row.fieldPolicyJson(),
                row.actionPolicyJson(), row.contextSchemaJson(), row.contextBindingsJson(),
                row.uiConfigJson(), row.configJson(), row.configHash(),
                row.publishedBy(), row.publishedAt());
    }

    /**
     * 处理行，并将结果传给后续步骤。
     *
     * @param value 待处理行的原始输入，结果供调用方继续使用
     * @return 处理后的行结果，供调用方继续处理
     */
    private static ReleaseRow row(ReleaseState value) {
        return new ReleaseRow(value.id(), value.viewId(), value.revision(),
                value.surfaceType().name(), value.entityCode(), value.listKey(),
                value.defaultFormId(), value.listReleaseId(), value.listReleaseVersion(),
                value.formReleaseId(), value.formReleaseVersion(), value.entryModesJson(),
                value.capabilitiesJson(), value.fieldPolicyJson(), value.actionPolicyJson(),
                value.contextSchemaJson(), value.contextBindingsJson(), value.uiConfigJson(),
                value.configJson(), value.configHash(),
                value.publishedBy(), value.publishedAt());
    }

    /**
     * 将输入转换为文本，供后续校验、映射或展示使用。
     *
     * @param node 节点，供本方法处理文本时使用
     * @param field 字段，作为 {@code node.get} 的输入影响后续处理
     * @return 处理后的文本文本，供调用方比较或展示
     */
    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value != null && value.isTextual() && StringUtils.hasText(value.textValue())
                ? value.textValue().trim() : null;
    }

    /**
     * 按候选顺序取首个非空文本，供后续匹配或展示使用。
     *
     * @param node 节点，作为 {@code text} 的输入影响后续处理
     * @param first 首个，作为 {@code text} 的输入影响后续处理
     * @param second {@code second}，作为 {@code text} 的输入影响后续处理
     * @return 处理后的首个文本文本，供调用方比较或展示
     */
    private static String firstText(JsonNode node, String first, String second) {
        String value = text(node, first);
        return value == null ? text(node, second) : value;
    }

}
