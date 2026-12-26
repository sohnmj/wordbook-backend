# amd64와 arm64(Oracle A1)를 모두 지원하는 이미지 (17-jre-alpine은 amd64 전용)
FROM eclipse-temurin:17-jre

# 한국 시간(KST) 설정. tzdata는 베이스 이미지에 포함되어 있어 TZ만 지정하면 된다.
ENV TZ=Asia/Seoul

WORKDIR /app


ARG JAR_FILE=build/libs/*SNAPSHOT.jar

COPY ${JAR_FILE} app.jar

ENTRYPOINT ["java", "-jar", "app.jar"]