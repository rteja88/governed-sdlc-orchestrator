package com.example.orchestrator;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "RUN_REAL_MAVEN_TESTS=false"
})
class DefaultDatabaseConfigurationTest {

    @Autowired
    private DataSource dataSource;

    @Test
    void defaultProfileStartsWithFileBackedH2() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            assertThat(connection.getMetaData().getURL()).startsWith("jdbc:h2:file:");
            assertThat(connection.isValid(2)).isTrue();
        }
    }
}
