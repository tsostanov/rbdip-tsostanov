package com.rbdip.bookstore.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static java.util.concurrent.TimeUnit.SECONDS;

import com.fasterxml.jackson.databind.JsonNode;
import com.rbdip.bookstore.order.CreateOrderRequest;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.callback.BaseCallback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "spring.flyway.target=5")
class CustomerNameMigrationLoadTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void configureDatasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TestRestTemplate api;

    @Test
    @Timeout(30)
    void keepsServingOrderReadsAndWritesDuringContract() throws Exception {
        long productId = jdbc.queryForObject(
                "INSERT INTO products (name, price) VALUES ('Refactoring', 100.00) RETURNING id", Long.class);
        String oldName = "Анна  Иванова";
        String newName = "Grace Hopper";
        jdbc.update("INSERT INTO customers (full_name, address) VALUES (?, 'Moscow')", oldName);
        placeOrder(oldName, productId);

        var migrationStarted = new CountDownLatch(1);
        var requestsCompleted = new CountDownLatch(1);
        var executor = Executors.newSingleThreadExecutor();
        try {
            var migration = executor.submit(() -> Flyway.configure().dataSource(dataSource)
                    .callbacks(waitForRequests(migrationStarted, requestsCompleted)).load().migrate());

            assertThat(migrationStarted.await(10, SECONDS)).isTrue();
            for (int i = 0; i < 5; i++) {
                assertOrderListed(oldName);
                placeOrder(newName, productId);
            }
            assertThat(jdbc.queryForObject("SELECT full_name FROM customers WHERE first_name = 'Grace'", String.class))
                    .isEqualTo(newName);
            requestsCompleted.countDown();
            do {
                assertOrderListed(newName);
                placeOrder(oldName, productId);
            } while (!migration.isDone());
            assertThat(migration.get(10, SECONDS).migrationsExecuted).isEqualTo(1);
        } finally {
            requestsCompleted.countDown();
            executor.shutdownNow();
        }

        placeOrder("Cher", productId);
        assertOrderListed("Cher");
        assertOrderListed(oldName);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM customers", Long.class)).isEqualTo(3L);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO customers (first_name, last_name, address) VALUES ('Cher', '', 'Moscow')
                """)).isInstanceOf(DataIntegrityViolationException.class);
    }

    private void placeOrder(String name, long productId) {
        var request = new CreateOrderRequest(
                name, "Moscow", null, null, null, List.of(new CreateOrderRequest.Item(productId, 1)));
        assertThat(api.postForEntity("/orders", request, JsonNode.class).getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    private void assertOrderListed(String name) {
        var response = api.getForEntity("/orders", JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).anySatisfy(
                order -> assertThat(order.path("customerFullName").asText()).isEqualTo(name));
    }

    private static BaseCallback waitForRequests(CountDownLatch migrationStarted, CountDownLatch requestsCompleted) {
        return new BaseCallback() {
            @Override
            public boolean supports(Event event, Context context) {
                return event == Event.BEFORE_EACH_MIGRATE;
            }

            @Override
            public void handle(Event event, Context context) {
                migrationStarted.countDown();
                try {
                    assertThat(requestsCompleted.await(10, SECONDS)).isTrue();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while waiting for order API requests", e);
                }
            }
        };
    }
}
