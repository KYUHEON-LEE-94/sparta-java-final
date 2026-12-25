package com.ecommerce.product.reservation;

import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "stock.reservation.strategy=conditional")
class ConditionalReservationTest extends ReservationTestBase {
}
