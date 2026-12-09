package com.seatflow.booking;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Starts a throwaway MySQL in Docker for tests. {@code @ServiceConnection} points
 * the datasource at it, overriding the values in application.yml.
 */
@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    MySQLContainer mysqlContainer() {
        // Same image as docker-compose.yml.
        return new MySQLContainer(DockerImageName.parse("mysql:8.4.13"));
    }
}
