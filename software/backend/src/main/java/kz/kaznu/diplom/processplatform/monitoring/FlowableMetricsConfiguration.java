package kz.kaznu.diplom.processplatform.monitoring;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.RepositoryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Агрегированные метрики Flowable для Prometheus/Grafana.
 * Только счётчики без tenant-меток и без персональных данных.
 * Значения вычисляются при каждом scrape (gauge), ошибка запроса даёт NaN и не ломает /actuator/prometheus.
 */
@Configuration
public class FlowableMetricsConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(FlowableMetricsConfiguration.class);

    @Bean
    FlowableMetricsBinder flowableMetricsBinder(RepositoryService repositoryService,
                                                RuntimeService runtimeService,
                                                TaskService taskService,
                                                HistoryService historyService,
                                                MeterRegistry meterRegistry) {
        FlowableMetricsBinder binder = new FlowableMetricsBinder(repositoryService, runtimeService, taskService, historyService);
        binder.bindTo(meterRegistry);
        return binder;
    }

    static final class FlowableMetricsBinder {

        private final RepositoryService repositoryService;
        private final RuntimeService runtimeService;
        private final TaskService taskService;
        private final HistoryService historyService;

        FlowableMetricsBinder(RepositoryService repositoryService, RuntimeService runtimeService,
                              TaskService taskService, HistoryService historyService) {
            this.repositoryService = repositoryService;
            this.runtimeService = runtimeService;
            this.taskService = taskService;
            this.historyService = historyService;
        }

        void bindTo(MeterRegistry registry) {
            Gauge.builder("flowable.process.definitions", repositoryService,
                            s -> safeCount(() -> s.createProcessDefinitionQuery().latestVersion().count()))
                    .description("Количество актуальных версий процессов (process definitions)")
                    .register(registry);
            Gauge.builder("flowable.process.instances.active", runtimeService,
                            s -> safeCount(() -> s.createProcessInstanceQuery().count()))
                    .description("Количество активных экземпляров процессов")
                    .register(registry);
            Gauge.builder("flowable.tasks.open", taskService,
                            s -> safeCount(() -> s.createTaskQuery().count()))
                    .description("Количество открытых пользовательских задач")
                    .register(registry);
            Gauge.builder("flowable.process.instances.finished", historyService,
                            s -> safeCount(() -> s.createHistoricProcessInstanceQuery().finished().count()))
                    .description("Количество завершённых экземпляров процессов (history)")
                    .register(registry);
        }

        private static double safeCount(CountSupplier supplier) {
            try {
                return supplier.count();
            } catch (RuntimeException ex) {
                LOG.debug("Flowable metric query failed", ex);
                return Double.NaN;
            }
        }

        @FunctionalInterface
        private interface CountSupplier {
            long count();
        }
    }
}
