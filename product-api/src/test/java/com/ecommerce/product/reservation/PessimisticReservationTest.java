package com.ecommerce.product.reservation;

import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "stock.reservation.strategy=pessimistic")
class PessimisticReservationTest extends ReservationTestBase {
}
