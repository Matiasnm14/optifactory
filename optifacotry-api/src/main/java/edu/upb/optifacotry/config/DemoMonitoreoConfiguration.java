package edu.upb.optifacotry.config;

import javax.sql.DataSource;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

@Configuration(proxyBeanMethods = false)
@Profile("demo")
public class DemoMonitoreoConfiguration {
    @Bean
    ApplicationRunner datosMonitoreoDemo(DataSource dataSource) {
        return args -> new ResourceDatabasePopulator(
                new ClassPathResource("demo/monitoreo.sql"),
                new ClassPathResource("demo/panel.sql")).execute(dataSource);
    }
}
