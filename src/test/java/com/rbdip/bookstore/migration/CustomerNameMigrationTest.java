package com.rbdip.bookstore.migration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class CustomerNameMigrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Test
    void backfillsExistingCustomersAndSynchronizesBothVersionsOfTheName() {
        var dataSource = new PGSimpleDataSource();
        dataSource.setUrl(postgres.getJdbcUrl());
        dataSource.setUser(postgres.getUsername());
        dataSource.setPassword(postgres.getPassword());
        var jdbc = new JdbcTemplate(dataSource);

        migrateTo(dataSource, "2");
        jdbc.update("INSERT INTO customers (full_name) VALUES (?), (?), (?)",
                "Анна Иванова", "Cher", "Anna ");

        migrateTo(dataSource, "3");
        jdbc.update("INSERT INTO customers (full_name) VALUES (?)", "Marie  de France");
        assertThat(readName(jdbc, 4L)).containsExactly("Marie  de France", "Marie", " de France");

        migrateTo(dataSource, "4");
        assertThat(readName(jdbc, 1L)).containsExactly("Анна Иванова", "Анна", "Иванова");
        assertThat(readName(jdbc, 2L)).containsExactly("Cher", "Cher", "");
        assertThat(readName(jdbc, 3L)).containsExactly("Anna ", "Anna ", "");

        jdbc.update("UPDATE customers SET full_name = ? WHERE id = 1", "Анна Петрова");
        assertThat(readName(jdbc, 1L)).containsExactly("Анна Петрова", "Анна", "Петрова");

        jdbc.update("INSERT INTO customers (first_name, last_name) VALUES (?, ?)", "Grace", "Hopper");
        assertThat(readName(jdbc, 5L)).containsExactly("Grace Hopper", "Grace", "Hopper");
        jdbc.update("UPDATE customers SET last_name = '' WHERE id = 5");
        assertThat(readName(jdbc, 5L)).containsExactly("Grace", "Grace", "");
    }

    private static void migrateTo(PGSimpleDataSource dataSource, String version) {
        Flyway.configure().dataSource(dataSource).target(version).load().migrate();
    }

    private static List<String> readName(JdbcTemplate jdbc, long id) {
        return jdbc.queryForObject("SELECT full_name, first_name, last_name FROM customers WHERE id = ?",
                (rs, row) -> List.of(rs.getString(1), rs.getString(2), rs.getString(3)), id);
    }
}
