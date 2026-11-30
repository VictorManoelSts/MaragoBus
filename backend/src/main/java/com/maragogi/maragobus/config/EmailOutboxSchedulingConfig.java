package com.maragogi.maragobus.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "maragobus.email-outbox.habilitado", havingValue = "true")
class EmailOutboxSchedulingConfig {
    @Bean(defaultCandidate = false)
    ThreadPoolTaskScheduler emailOutboxTaskScheduler() {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("email-outbox-");
        return scheduler;
    }
}
