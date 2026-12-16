FROM eclipse-temurin:17-jdk
WORKDIR /opt/checker
COPY lib/ lib/
USER 10001:10001
ENTRYPOINT ["java", "-Xmx320m", "-XX:ActiveProcessorCount=2", "-Duser.timezone=Asia/Shanghai", "-cp", "lib/*", "com.yuejing.checker.MainKt", "/data"]
