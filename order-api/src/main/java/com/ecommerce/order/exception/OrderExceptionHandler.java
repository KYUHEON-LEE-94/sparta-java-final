package com.ecommerce.order.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice
public class OrderExceptionHandler {

    private static final Map<String, String> MESSAGES = Map.of(
            "SOLD_OUT", "준비한 수량이 모두 판매됐습니다.",
            "ALREADY_RESERVED", "이미 주문한 상품입니다.",
            "LIMIT_EXCEEDED", "한 번에 살 수 있는 수량을 넘었습니다.",
            "NOT_FOUND", "상품을 찾을 수 없습니다.");

    @ExceptionHandler
    public ResponseEntity<Map<String, String>> rejected(OrderRejectedException e) {
        HttpStatus status = "NOT_FOUND".equals(e.getCode()) ? HttpStatus.NOT_FOUND : HttpStatus.CONFLICT;
        return body(status, e.getCode(), MESSAGES.getOrDefault(e.getCode(), "주문할 수 없습니다."));
    }

    @ExceptionHandler
    public ResponseEntity<Map<String, String>> failed(ServiceException e) {
        HttpStatus status = ServiceExceptionCode.NOT_FOUND_ORDER.getCode().equals(e.getCode())
                ? HttpStatus.NOT_FOUND : HttpStatus.SERVICE_UNAVAILABLE;
        return body(status, e.getCode(), e.getMessage());
    }

    private ResponseEntity<Map<String, String>> body(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(Map.of("code", code, "message", message));
    }
}
