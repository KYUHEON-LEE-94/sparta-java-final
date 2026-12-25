# 1단계: 빌드
FROM gradle:7.6.4-jdk11 AS builder
WORKDIR /app

# Gradle 빌드 캐시를 활용하기 위해 필요한 파일만 먼저 복사
COPY build.gradle build.gradle
COPY settings.gradle settings.gradle

# 의존성 먼저 다운로드 (빌드 캐시 활용)
RUN gradle dependencies --no-daemon || true

# 전체 프로젝트 복사
COPY . .

# JAR 파일 빌드 (clean은 필요 없음)
RUN gradle bootJar --no-daemon

# 2단계: 실행 환경 구성
FROM eclipse-temurin:11-jre
WORKDIR /app

# 빌드된 JAR 파일 복사
COPY --from=builder /app/build/libs/*.jar order-api.jar

# 로그 디렉토리 생성 (권한 문제 방지)
RUN mkdir -p /var/logs/api-logs/order-api && chmod -R 777 /var/logs/api-logs/order-api

# 환경 변수 설정
ENV SPRING_PROFILES_ACTIVE=prod
ENV SERVER_PORT=8083

# 포트 노출
EXPOSE 8083

# 실행 명령
ENTRYPOINT ["java", "-jar", "order-api.jar"]
