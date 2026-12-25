package com.ecommerce.product.reservation;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;

/** 품절과 중복은 정상적인 결과다. 선착순에서는 대부분의 요청이 여기에 해당하므로 예외로 다루지 않는다. */
@Getter
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ReservationResult {

    public enum Code { RESERVED, SOLD_OUT, ALREADY_RESERVED, LIMIT_EXCEEDED, NOT_FOUND }

    private final Code code;
    private final Long reservationId;
    private final BigDecimal unitPrice;

    public static ReservationResult reserved(Long reservationId, BigDecimal unitPrice) {
        return new ReservationResult(Code.RESERVED, reservationId, unitPrice);
    }

    public static ReservationResult rejected(Code code) {
        return new ReservationResult(code, null, null);
    }
}
