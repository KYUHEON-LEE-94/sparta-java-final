package com.ecommerce.product.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 테스트에서는 정리 작업을 직접 불러 확인하므로 예약 실행을 끈다. */
@Configuration
@EnableScheduling
@Profile("!test")
public class SchedulingConfig {
}
