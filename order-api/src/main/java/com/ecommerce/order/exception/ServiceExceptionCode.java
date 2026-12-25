package com.ecommerce.order.exception;

import lombok.Getter;
import lombok.ToString;

@Getter
@ToString
public enum ServiceExceptionCode {
    NOT_FOUND_ORDER("NOT_FOUND_ORDER", "주문을 찾을 수 없습니다."),
    FAIL_CREATE_ORDER("FAIL_CREATE_ORDER", "주문 생성 실패"),
    STOCK_UNAVAILABLE("STOCK_UNAVAILABLE", "지금은 주문을 받을 수 없습니다. 잠시 뒤 다시 시도해 주세요."),
    ;
    private final String code;
    private final String message;

    ServiceExceptionCode(String code, String message) {
        this.code = code;
        this.message = message;
    }
}
