package com.iotabuild.zippyhand_Admin.notification.config

import net.javacrumbs.shedlock.core.LockProvider
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock
import org.apache.kafka.clients.admin.NewTopic
import org.apache.kafka.common.config.TopicConfig
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.kafka.config.TopicBuilder
import org.springframework.scheduling.annotation.EnableScheduling
import javax.sql.DataSource

@Configuration
@EnableScheduling
@EnableSchedulerLock(defaultLockAtMostFor = "PT30S")
class NotificationConfig {

    /**
     * Declares the notifications.process Kafka topic.
     * - 3 partitions for parallel processing
     * - retention.ms = 7 days (604800000 ms) so messages survive restarts
     * - min.insync.replicas = 1 (single-broker dev / staging safe)
     * Spring Boot auto-creates this topic when spring.kafka.admin.auto-create=true.
     */
    @Bean
    fun notificationsProcessTopic(): NewTopic {
        return TopicBuilder.name("notifications.process")
            .partitions(3)
            .replicas(1)
            .config(TopicConfig.RETENTION_MS_CONFIG, "604800000") // 7 days
            .config(TopicConfig.MIN_IN_SYNC_REPLICAS_CONFIG, "1")
            .build()
    }

    @Bean
    fun lockProvider(dataSource: DataSource): LockProvider {
        return JdbcTemplateLockProvider(
            JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(JdbcTemplate(dataSource))
                .usingDbTime() // Works on Postgres
                .build()
        )
    }
}
