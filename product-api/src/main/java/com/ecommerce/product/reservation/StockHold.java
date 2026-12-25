package com.ecommerce.product.reservation;

import lombok.Value;

@Value
public class StockHold {
    Long productId;
    String userId;
    int quantity;
}
