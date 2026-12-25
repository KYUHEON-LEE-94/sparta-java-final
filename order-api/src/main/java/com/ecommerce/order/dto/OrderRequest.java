package com.ecommerce.order.dto;

import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Getter
@Setter
@FieldDefaults(level = AccessLevel.PRIVATE)
public class OrderRequest {
    @NotBlank
    String userId;
    @NotNull
    Long productId;
    @NotBlank
    String shoppingAddress;
    @NotNull
    @Min(1)
    Integer quantity;
    BigDecimal totalPrice;
    OrderStatus status;
}
