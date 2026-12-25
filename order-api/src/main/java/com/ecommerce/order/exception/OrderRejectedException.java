package com.ecommerce.order.exception;

import lombok.Getter;

/** 품절, 중복 구매처럼 예상된 거절. 선착순에서는 대부분의 요청이 여기에 해당하므로 스택을 남기지 않는다. */
@Getter
public class OrderRejectedException extends RuntimeException {

    private final String code;

    public OrderRejectedException(String code) {
        super(code, null, false, false);
        this.code = code;
    }
}
