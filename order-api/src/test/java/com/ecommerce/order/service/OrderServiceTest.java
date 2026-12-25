package com.ecommerce.order.service;

import com.ecommerce.order.dto.OrderRequest;
import com.ecommerce.order.dto.OrderStatus;
import com.ecommerce.order.exception.OrderRejectedException;
import com.ecommerce.order.model.Order;
import com.ecommerce.order.repository.OrderRepository;
import com.ecommerce.order.reservation.ReservationClaims;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class OrderServiceTest {

    private final StockClient stock = mock(StockClient.class);
    private final OrderWriter writer = mock(OrderWriter.class);
    private final ReservationClaims claims = mock(ReservationClaims.class);
    private final OrderService service = new OrderService(stock, writer, claims, mock(OrderRepository.class));
    private final OrderRequest request = new OrderRequest();

    @BeforeEach
    void setUp() {
        request.setUserId("shop");
        request.setProductId(1L);
        request.setShoppingAddress("서울");
        request.setQuantity(1);
        request.setTotalPrice(BigDecimal.ONE);
        request.setStatus(OrderStatus.COMPLETED);
    }

    @Test
    void usesServerPriceAndStatusInsteadOfTheRequest() {
        when(stock.reserve(1L, "shop", 1)).thenReturn(new StockClient.Reservation("RESERVED", 7L, new BigDecimal("590000")));
        when(writer.save(any(Order.class), eq(7L))).thenAnswer(i -> i.getArgument(0));

        service.createOrder(request);

        ArgumentCaptor<Order> saved = ArgumentCaptor.forClass(Order.class);
        verify(writer).save(saved.capture(), eq(7L));
        assertThat(saved.getValue().getTotalPrice()).isEqualByComparingTo("590000");
        assertThat(saved.getValue().getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void savesNothingWhenStockIsSoldOut() {
        when(stock.reserve(1L, "shop", 1)).thenThrow(new OrderRejectedException("SOLD_OUT"));

        assertThatThrownBy(() -> service.createOrder(request)).isInstanceOf(OrderRejectedException.class);

        verifyNoInteractions(writer, claims);
    }

    @Test
    void returnsTheStockWhenTheOrderCannotBeSaved() {
        failToSave();
        when(claims.abandonUnlessOrdered(7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.createOrder(request)).hasMessage("db down");

        verify(stock).release(7L);
    }

    @Test
    void keepsTheStockWhenTheOrderWasSavedDespiteTheError() {
        failToSave();
        when(claims.abandonUnlessOrdered(7L)).thenReturn(Optional.of(3L));

        assertThatThrownBy(() -> service.createOrder(request)).hasMessage("db down");

        verify(stock, never()).release(any());
    }

    private void failToSave() {
        when(stock.reserve(1L, "shop", 1)).thenReturn(new StockClient.Reservation("RESERVED", 7L, BigDecimal.TEN));
        when(writer.save(any(Order.class), eq(7L))).thenThrow(new IllegalStateException("db down"));
    }
}
