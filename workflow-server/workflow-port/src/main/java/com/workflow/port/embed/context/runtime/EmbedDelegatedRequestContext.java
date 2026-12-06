package com.workflow.port.embed.context.runtime;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Embed opaque Session 向普通 Flow MVC 运行时委托时使用的请求属性契约。
 *
 * <p>这些属性只由服务端认证过滤器写入；HTTP header 或参数中的同名值无效。</p>
 */
public final class EmbedDelegatedRequestContext {

    private static final ThreadLocal<SessionCoordinates> CURRENT_SESSION =
            new ThreadLocal<>();

    private static final ThreadLocal<RootListEntry> ROOT_LIST_ENTRY = new ThreadLocal<>();

    /** 参数来自签发时的已验证会话。null 表示入口没有固定参数契约，空对象表示没有业务输入。 */
    public record RootListEntry(String viewId, String entityCode, String listKey, Map<String, Object> parameters) {}

    public static void bindRootListEntry(String viewId, String entityCode, String listKey) {
        bindRootListEntry(viewId, entityCode, listKey, null);
    }

    /** 将已签发的参数限定在同一个根列表，依赖列表单独解析自己的业务输入。 */
    public static void bindRootListEntry(String viewId, String entityCode, String listKey, Map<String, Object> parameters) {
        if (CURRENT_SESSION.get() != null && viewId != null && entityCode != null && listKey != null) {
            ROOT_LIST_ENTRY.set(new RootListEntry(viewId, entityCode, listKey,
                    parameters == null ? null : Map.copyOf(parameters)));
        }
    }

    public static Optional<RootListEntry> rootListEntry() {
        return Optional.ofNullable(ROOT_LIST_ENTRY.get());
    }

    private static final ThreadLocal<AuthorizedListTarget> CURRENT_LIST = new ThreadLocal<>();
    private static final ThreadLocal<AuthorizedTarget> COMPOSITION_ROOT = new ThreadLocal<>();

    /** 仅由认证后的 Embed 策略保存服务端固定列表；客户端 runtimeContext 无法设置此值。 */
    public record AuthorizedListTarget(String entityCode, String listKey, String releaseId, Integer releaseVersion) {}

    public static void authorizeListTarget(String entityCode, String listKey, String releaseId, Integer releaseVersion) {
        if (CURRENT_SESSION.get() == null) throw new IllegalStateException("缺少已认证 Embed 会话");
        CURRENT_LIST.set(new AuthorizedListTarget(entityCode, listKey, releaseId, releaseVersion));
    }

    public static Optional<AuthorizedListTarget> authorizedListTarget() { return Optional.ofNullable(CURRENT_LIST.get()); }

    /** 保存回溯关联路径时已复核的列表表单根，供本次请求的多次关系计算复用。 */
    public static void bindCompositionRoot(AuthorizedTarget target) {
        if (CURRENT_SESSION.get() == null) throw new IllegalStateException("缺少已认证 Embed 会话");
        COMPOSITION_ROOT.set(target);
    }

    public static Optional<AuthorizedTarget> compositionRoot() {
        return Optional.ofNullable(COMPOSITION_ROOT.get());
    }

    public static final String VERIFIED_ATTRIBUTE =
            EmbedDelegatedRequestContext.class.getName() + ".verified";
    public static final String TARGET_ATTRIBUTE =
            EmbedDelegatedRequestContext.class.getName() + ".target";
    public static final String AUTHENTICATED_SESSION_ATTRIBUTE =
            EmbedDelegatedRequestContext.class.getName() + ".session";
    public static final String JSON_BODY_ATTRIBUTE =
            EmbedDelegatedRequestContext.class.getName() + ".jsonBody";
    public static final String CAPABILITIES_ATTRIBUTE =
            EmbedDelegatedRequestContext.class.getName() + ".capabilities";

    /**
     * MVC 策略已经授权的原生运行时目标。该值仅能由服务端拦截器写入，
     * 下游可据此固定历史发布执行，不能从请求 JSON 重建。
     *
     * @param entityCode 实体编码，用于限定后续数据读取、校验或写入的实体范围
     * @param formId 表单 ID，后续用于定位已发布表单
     * @param formReleaseId 表单发布版本ID，后续用于处理已授权目标时定位或关联目标
     * @param formReleaseVersion 表单发布版本，保存在对象中供后续校验、查询或展示
     * @param mode 模式标识，决定后续已授权目标采用的处理分支
     * @param recordId 业务记录 ID，用于定位目标数据并关联后续变更或审计
     * @param listKey 已复核该记录的列表入口，供同一记录的只读附属请求重算数据范围
     */
    public record AuthorizedTarget(
            String entityCode,
            String formId,
            String formReleaseId,
            Integer formReleaseVersion,
            String mode,
            String recordId,
            String listKey) {
        /** 列表范围只适用于拦截器已授权查看的同一条记录。 */
        public boolean matchesViewRecord(String entityCode, String recordId) {
            return "VIEW".equals(mode) && this.recordId != null
                    && Objects.equals(this.entityCode, entityCode) && this.recordId.equals(recordId);
        }
    }

    /**
     * 已验证 opaque Session 的不可变运行坐标。
     *
     * @param sessionId 会话ID，后续用于处理会话{@code coordinates}时定位或关联目标
     * @param viewReleaseId 视图发布版本ID，后续用于处理会话{@code coordinates}时定位或关联目标
     */
    public record SessionCoordinates(
            String sessionId,
            String viewReleaseId) {
    }

    /**
     * 在当前请求线程内建立 Embed Session 坐标上下文。
     *
     * <p>返回的 Scope 必须关闭；关闭时恢复嵌套前的值，避免容器线程
     * 复用造成跨请求泄露。</p>
     *
     * @param sessionId 会话ID，后续用于处理打开会话时定位或关联目标
     * @param viewReleaseId 视图发布版本ID，后续用于处理打开会话时定位或关联目标
     * @return 处理后的打开会话结果，供调用方继续处理
     */
    public static Scope openSession(
            String sessionId,
            String viewReleaseId) {
        SessionCoordinates previous = CURRENT_SESSION.get();
        AuthorizedListTarget previousList = CURRENT_LIST.get();
        AuthorizedTarget previousComposition = COMPOSITION_ROOT.get();
        RootListEntry previousRoot = ROOT_LIST_ENTRY.get();
        ROOT_LIST_ENTRY.remove();
        CURRENT_LIST.remove();
        COMPOSITION_ROOT.remove();
        CURRENT_SESSION.set(new SessionCoordinates(
                sessionId, viewReleaseId));
        return () -> {
            if (previousRoot == null) ROOT_LIST_ENTRY.remove(); else ROOT_LIST_ENTRY.set(previousRoot);
            if (previousList == null) CURRENT_LIST.remove(); else CURRENT_LIST.set(previousList);
            if (previousComposition == null) COMPOSITION_ROOT.remove(); else COMPOSITION_ROOT.set(previousComposition);
            if (previous == null) {
                CURRENT_SESSION.remove();
            } else {
                CURRENT_SESSION.set(previous);
            }
        };
    }

    /**
     * 返回当前已认证 Embed Session 坐标。
     *
     * @return 匹配的当前会话；未找到时为空
     */
    public static Optional<SessionCoordinates> currentSession() {
        return Optional.ofNullable(CURRENT_SESSION.get());
    }

    /** 请求级 Session 坐标作用域。 */
    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        /**
         * 处理关闭，并将结果传给后续步骤。
         */
        @Override
        void close();
    }

    /**
     * 初始化嵌入式委托请求上下文，保存构造参数供后续方法使用。
     */
    private EmbedDelegatedRequestContext() {
    }
}
