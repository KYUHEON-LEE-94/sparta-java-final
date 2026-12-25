#!/bin/sh
# Mac/PC에 Java가 없어도 Docker만으로 테스트를 돌린다. 예: loadtest/test.sh product-api
set -e
cd "$(dirname "$0")/.."
svc=${1:?서비스 이름이 필요합니다 (order-api, product-api)}
# 컨테이너 안의 테스트가 호스트 Docker에 MySQL·Redis를 띄운다 (Testcontainers)
exec docker run --rm -v "$PWD/$svc":/src:ro -v sparta-gradle-cache:/home/gradle/.gradle \
  -v /var/run/docker.sock:/var/run/docker.sock -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  gradle:7.6.4-jdk11 sh -c 'cp -r /src /tmp/app && cd /tmp/app && gradle test --no-daemon --console=plain'
