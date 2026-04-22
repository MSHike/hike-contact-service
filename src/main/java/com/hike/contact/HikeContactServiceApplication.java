package com.hike.contact;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.actuate.autoconfigure.jdbc.DataSourceHealthContributorAutoConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

import com.hike.contact.config.AppProperties;

/**
 * {@code DataSourceHealthContributorAutoConfiguration} is excluded because it tries to
 * introspect every {@link javax.sql.DataSource} at startup — including the
 * {@code tenantRoutingDataSource}, which is an {@link org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource}
 * with no resolved targets until the first tenant request. That introspection fails
 * with "DataSources not resolved yet - call afterPropertiesSet". A custom health
 * indicator that is routing-aware can be added later if needed.
 */
@SpringBootApplication(exclude = { DataSourceHealthContributorAutoConfiguration.class })
@EnableScheduling
@EnableConfigurationProperties(AppProperties.class)
public class HikeContactServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(HikeContactServiceApplication.class, args);
    }
}
