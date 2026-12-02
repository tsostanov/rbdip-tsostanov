package com.rbdip.bookstore.order;

import com.rbdip.bookstore.customer.Customer;
import com.rbdip.bookstore.customer.CustomerRepository;
import java.util.List;
import org.springframework.stereotype.Component;

/** Сохраняет заказ и позиции в транзакции, открытой OrderService. */
@Component
public class OrderWriter {

    private static final String NEW_ORDER_STATUS = "new";

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final CustomerRepository customerRepository;

    public OrderWriter(OrderRepository orderRepository, OrderItemRepository orderItemRepository,
            CustomerRepository customerRepository) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.customerRepository = customerRepository;
    }

    public Order save(CreateOrderRequest request, List<PreparedOrderItem> items) {
        Customer contact = new Customer(request.customerFullName(), request.customerAddress(), request.customerPhone());
        Customer customer = customerRepository.findByFirstNameAndLastNameAndAddressAndPhone(
                contact.getFirstName(), contact.getLastName(), contact.getAddress(), contact.getPhone())
                .orElseGet(() -> customerRepository.save(contact));
        Order order = orderRepository.save(new Order(customer, NEW_ORDER_STATUS));
        for (PreparedOrderItem item : items) {
            orderItemRepository.save(new OrderItem(
                    order.getId(), item.product(), item.quantity()));
        }
        return order;
    }
}
