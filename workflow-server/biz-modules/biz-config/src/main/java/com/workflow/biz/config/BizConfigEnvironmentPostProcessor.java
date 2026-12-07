package com.workflow.biz.config;

import java.util.ArrayList;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/** 在 Spring Boot 读取 Config Data 前注册业务 YAML，共用平台的 profile 和属性覆盖规则。 */
public final class BizConfigEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    private static final String ADDITIONAL_LOCATIONS = "spring.config.additional-location";
    private static final String BIZ_LOCATION = "classpath:/biz-config/overrides.yml";
    private static final String PROPERTY_SOURCE = "workflowBizConfigLocations";

    @Override
    public int getOrder() {
        return ConfigDataEnvironmentPostProcessor.ORDER - 1;
    }

    /**
     * 将业务 YAML 加入当前应用的附加配置位置。部署已经指定的位置排在业务 YAML 后面，
     * 这样部署配置和直接传入的环境变量、命令行属性仍可覆盖业务默认值。
     */
    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        var sources = environment.getPropertySources();
        if (sources.contains(PROPERTY_SOURCE)) {
            return;
        }

        var locations = new ArrayList<String>();
        locations.add(BIZ_LOCATION);
        Binder.get(environment)
                .bind(ADDITIONAL_LOCATIONS, Bindable.listOf(String.class))
                .ifBound(locations::addAll);
        sources.addFirst(new MapPropertySource(
                PROPERTY_SOURCE, Map.of(ADDITIONAL_LOCATIONS, String.join(",", locations))));
    }
}
