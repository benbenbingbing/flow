package com.workflow.config.flowable;

import com.workflow.entity.ui.infrastructure.config.UiExtensionExecutionConfiguration;
import com.workflow.outbox.infrastructure.config.OutboxExecutionConfiguration;
import com.workflow.process.action.infrastructure.config.FlowActionExecutionConfiguration;
import com.workflow.process.task.infrastructure.flowable.HistoryReturnUserTaskInterceptor;
import org.flowable.common.spring.async.SpringAsyncTaskExecutor;
import org.flowable.spring.SpringProcessEngineConfiguration;
import org.flowable.spring.boot.ProcessEngineAutoConfiguration;
import org.flowable.spring.boot.ProcessEngineConfigurationConfigurer;
import org.flowable.spring.boot.ProcessEngineServicesAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** 专用线程池并存时，验证 Boot 默认执行器与 Flowable 的实际自动装配契约。 */
class FlowableTaskExecutorWiringTest {

    @Test
    void flowableInstallsHistoryReturnInterceptor() {
        var source = new DriverManagerDataSource("jdbc:h2:mem:history_return_wiring_" + UUID.randomUUID()
                + ";DB_CLOSE_DELAY=-1", "sa", "");
        // Flowable 在构建实际流程引擎时调用 configurer，仅创建配置 Bean 不会执行它。
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ProcessEngineAutoConfiguration.class,
                        ProcessEngineServicesAutoConfiguration.class))
                .withBean(DataSource.class, () -> source)
                .withBean(PlatformTransactionManager.class, () -> new DataSourceTransactionManager(source))
                .withBean(ProcessEngineConfigurationConfigurer.class, FlowableEventListenerConfig::historyReturnUserTaskConfigurer)
                .withPropertyValues("flowable.check-process-definitions=false", "flowable.database-schema-update=true",
                        "flowable.async-executor-activate=false")
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(SpringProcessEngineConfiguration.class);
                    assertThat(context.getBean(SpringProcessEngineConfiguration.class).getCreateUserTaskInterceptor())
                            .isInstanceOf(HistoryReturnUserTaskInterceptor.class);
                });
    }

    @Test
    void dedicatedExecutorsKeepApplicationExecutorAvailableToFlowable() {
        // 不手动提供 applicationTaskExecutor，否则会掩盖专用线程池导致 Boot 自动配置退让的问题。
        // 仅装配引擎配置，不创建流程引擎或连接数据库。
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        TaskExecutionAutoConfiguration.class, ProcessEngineAutoConfiguration.class))
                .withUserConfiguration(UiExtensionExecutionConfiguration.class,
                        FlowActionExecutionConfiguration.class, OutboxExecutionConfiguration.class)
                .withBean(DataSource.class, () -> mock(DataSource.class))
                .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class))
                .withPropertyValues("flowable.check-process-definitions=false")
                .run(context -> {
                    assertThat(context).hasNotFailed().hasBean("applicationTaskExecutor")
                            .hasSingleBean(SpringProcessEngineConfiguration.class);
                    AsyncTaskExecutor applicationExecutor = context.getBean(
                            "applicationTaskExecutor", AsyncTaskExecutor.class);
                    assertThat(context.getBean("uiExtensionTaskExecutor"))
                            .isNotSameAs(applicationExecutor);
                    assertThat(context.getBean("flowActionTaskExecutor"))
                            .isNotSameAs(applicationExecutor);
                    assertThat(context.getBean("outboxTaskExecutor"))
                            .isNotSameAs(applicationExecutor);
                    var flowableExecutor = context.getBean(SpringProcessEngineConfiguration.class)
                            .getAsyncTaskExecutor();
                    assertThat(flowableExecutor).isInstanceOf(SpringAsyncTaskExecutor.class);
                    assertThat(((SpringAsyncTaskExecutor) flowableExecutor).getAsyncTaskExecutor())
                            .isSameAs(applicationExecutor);
                });
    }
}
