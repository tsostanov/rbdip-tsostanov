package com.rbdip.bookstore.order;

import static org.assertj.core.api.Assertions.assertThat;

import com.rbdip.bookstore.reference.AbstractIntegrationTest;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

class OrderListingTest extends AbstractIntegrationTest {

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Test
    void keepsItemsWithTheirOrdersIncludingRepeatedProductsAndEmptyOrders() {
        Long firstProduct = createProduct("Refactoring");
        Long secondProduct = createProduct("Clean Code");
        Long firstOrder = createOrder("Anna", "new");
        Long emptyOrder = createOrder("Ivan", "cancelled");
        Long lastOrder = createOrder("Grace", "paid");
        addItem(firstOrder, firstProduct, 2);
        addItem(firstOrder, secondProduct, 3);
        addItem(firstOrder, firstProduct, 1);
        addItem(lastOrder, secondProduct, 4);

        List<ListedOrder> orders = listOrders();

        assertThat(orders).extracting(ListedOrder::id)
                .containsExactlyInAnyOrder(firstOrder, emptyOrder, lastOrder);
        assertThat(orders).filteredOn(order -> order.id().equals(firstOrder)).singleElement().satisfies(order -> {
            assertThat(order.customerFullName()).isEqualTo("Anna");
            assertThat(order.status()).isEqualTo("new");
            assertThat(order.items()).containsExactlyInAnyOrder(
                    new ListedItem("Refactoring", 2), new ListedItem("Clean Code", 3), new ListedItem("Refactoring", 1));
        });
        assertThat(orders).filteredOn(order -> order.id().equals(emptyOrder)).singleElement().satisfies(order -> {
            assertThat(order.customerFullName()).isEqualTo("Ivan");
            assertThat(order.status()).isEqualTo("cancelled");
            assertThat(order.items()).isEmpty();
        });
        assertThat(orders).filteredOn(order -> order.id().equals(lastOrder)).singleElement().satisfies(order -> {
            assertThat(order.customerFullName()).isEqualTo("Grace");
            assertThat(order.status()).isEqualTo("paid");
            assertThat(order.items()).containsExactly(new ListedItem("Clean Code", 4));
        });
    }

    @Test
    void queryCountStaysConstantWithDifferentCustomersAndProducts() {
        addItem(createOrder("Customer 0", "new"), createProduct("Book 0"), 1);
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        assertThat(listOrders()).hasSize(1);
        long singleOrderQueries = statistics.getPrepareStatementCount();

        for (int i = 1; i < 12; i++) {
            addItem(createOrder("Customer " + i, "new"), createProduct("Book " + i), i);
        }
        statistics.clear();
        List<ListedOrder> orders = listOrders();
        long multipleOrderQueries = statistics.getPrepareStatementCount();

        assertThat(orders).hasSize(12).allSatisfy(order -> assertThat(order.items()).hasSize(1));
        assertThat(singleOrderQueries).isBetween(1L, 3L);
        assertThat(multipleOrderQueries).isEqualTo(singleOrderQueries);
    }

    @Test
    void listsNoOrdersWithoutLoadingItems() {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();

        assertThat(listOrders()).isEmpty();
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
    }

    private Long createProduct(String name) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO products (name, price) VALUES (?, 100.00) RETURNING id", Long.class, name);
    }

    private Long createOrder(String name, String status) {
        Long customerId = jdbcTemplate.queryForObject(
                "INSERT INTO customers (first_name, last_name) VALUES (?, '') RETURNING id", Long.class, name);
        return jdbcTemplate.queryForObject(
                "INSERT INTO orders (customer_id, status) VALUES (?, ?) RETURNING id", Long.class, customerId, status);
    }

    private void addItem(Long orderId, Long productId, int quantity) {
        jdbcTemplate.update("INSERT INTO order_items (order_id, product_id, quantity) VALUES (?, ?, ?)",
                orderId, productId, quantity);
    }

    private List<ListedOrder> listOrders() {
        var response = restTemplate.getForEntity("/orders", ListedOrder[].class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        return List.of(response.getBody());
    }

    record ListedOrder(Long id, String customerFullName, String status, List<ListedItem> items) {
    }

    record ListedItem(String productName, Integer quantity) {
    }
}
