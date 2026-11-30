package kz.kaznu.diplom.processplatform.autostep;

import org.flowable.spring.SpringProcessEngineConfiguration;
import org.flowable.spring.boot.EngineConfigurationConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.HashMap;
import java.util.Map;

/**
 * By default every Spring bean is reachable from a BPMN expression. Published diagrams come from users, so the
 * expression language only sees the automatic step bean.
 */
@Configuration
public class FlowableSandboxConfiguration {

    @Bean
    EngineConfigurationConfigurer<SpringProcessEngineConfiguration> restrictExpressionBeans(
            AutoStepDelegate autoStep) {
        return configuration -> configuration.setBeans(new HashMap<>(Map.of(AutoStep.BEAN, autoStep)));
    }
}
