FROM eclipse-temurin:21-jre
WORKDIR /opt/researchdesk
COPY ["submission/使用说明/研迹.jar", "/opt/researchdesk/app.jar"]
RUN mkdir -p data && chown -R 10001:10001 /opt/researchdesk
USER 10001:10001
ENV SERVER_ADDRESS=0.0.0.0
CMD ["sh", "-c", "exec java -XX:MaxRAMPercentage=62 -jar app.jar --server.port=${PORT:-10000} --spring.datasource.url='jdbc:h2:file:./data/medevidence;MODE=MySQL;NON_KEYWORDS=YEAR;DATABASE_TO_LOWER=TRUE'"]
