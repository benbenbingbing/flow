package com.workflow.biz.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BizConfigEnvironmentPostProcessorTest {

    @Test
    void businessYamlOverridesImportedPlatformDefaults() {
        try (var context = start(Map.of())) {
            var environment = context.getEnvironment();
            assertEquals("biz", environment.getProperty("biz.configtest.value"));
            assertEquals("platform", environment.getProperty("biz.configtest.other"));
        }
    }

    @Test
    void activeProductionProfileLoadsBusinessProfileYaml() {
        try (var context = start(Map.of(), "--spring.profiles.active=production")) {
            assertEquals("biz-production", context.getEnvironment().getProperty("biz.configtest.value"));
        }
    }

    @Test
    void preservesExistingDeploymentLocationsAndHigherPriorityOverrides() {
        try (var context = start(Map.of(
                "SPRING_CONFIG_ADDITIONAL_LOCATION",
                "classpath:/biz-config-test/imported.yml,classpath:/biz-config-test/deployment.yml",
                "BIZ_CONFIGTEST_ENV", "environment",
                "BIZ_CONFIGTEST_CLI", "environment"),
                "--biz.configtest.cli=command-line")) {
            var environment = context.getEnvironment();
            assertEquals("deployment", environment.getProperty("biz.configtest.value"));
            assertEquals("environment", environment.getProperty("biz.configtest.env"));
            assertEquals("command-line", environment.getProperty("biz.configtest.cli"));
        }
    }

    /** 用真实 Spring Boot 启动流程验证 SPI 注册及 Config Data 顺序，隔离开发机的环境变量。 */
    private ConfigurableApplicationContext start(Map<String, Object> variables, String... overrides) {
        var environment = new StandardEnvironment();
        var sources = environment.getPropertySources();
        sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        sources.replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new SystemEnvironmentPropertySource(
                        StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, variables));

        var application = new SpringApplication(TestApplication.class);
        application.setEnvironment(environment);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setBannerMode(Banner.Mode.OFF);
        application.setRegisterShutdownHook(false);
        var args = new ArrayList<String>();
        args.add("--spring.config.location=classpath:/biz-config-test/platform.yml");
        args.addAll(List.of(overrides));
        return application.run(args.toArray(String[]::new));
    }

    @Configuration(proxyBeanMethods = false)
    static class TestApplication {
    }
}
