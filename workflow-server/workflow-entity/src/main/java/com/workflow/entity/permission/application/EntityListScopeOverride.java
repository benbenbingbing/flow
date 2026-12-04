package com.workflow.entity.permission.application;

import java.util.List;
import java.util.Objects;

/** 已由服务端解析并授权的入口规则。仅对指定的实体列表生效。 */
public record EntityListScopeOverride(String entityCode, String listKey, List<String> policyKeys) {
    private static final ThreadLocal<EntityListScopeOverride> CURRENT = new ThreadLocal<>();

    public EntityListScopeOverride {
        policyKeys = List.copyOf(policyKeys);
    }

    static EntityListScopeOverride current(String entityCode, String listKey) {
        EntityListScopeOverride current = CURRENT.get();
        return current != null && Objects.equals(current.entityCode(), entityCode)
                && Objects.equals(current.listKey(), listKey) ? current : null;
    }

    /** 在已授权入口的一次操作内复用范围，退出时恢复外层范围，避免污染线程池。 */
    public Scope open() {
        EntityListScopeOverride previous = CURRENT.get();
        CURRENT.set(this);
        return () -> {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        };
    }

    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }
}
