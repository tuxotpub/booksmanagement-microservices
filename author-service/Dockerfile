# Build from the repository root (the service needs the parent pom, booksmanagement-common and publication-grpc-api):
#   docker build -f author-service/Dockerfile -t bm/author-service .

ARG JAVA_VERSION=25

# ---- 1. build: compile the service and the modules it depends on --------------------------------------------
# Not Alpine: publication-grpc-api runs protoc and protoc-gen-grpc-java, native binaries from Maven Central built
# for glibc. Only this stage; the runtime image stays Alpine.
FROM eclipse-temurin:${JAVA_VERSION}-jdk AS build
WORKDIR /workspace

# Maven wrapper + every pom first: these layers only change when the build definition changes.
# All module poms are needed because the root pom lists them as modules.
COPY mvnw pom.xml ./
COPY .mvn .mvn
COPY booksmanagement-common/pom.xml booksmanagement-common/
COPY publication-grpc-api/pom.xml publication-grpc-api/
COPY author-service/pom.xml author-service/
COPY publication-service/pom.xml publication-service/

COPY booksmanagement-common/src booksmanagement-common/src
COPY publication-grpc-api/src publication-grpc-api/src
COPY author-service/src author-service/src

# ~/.m2 (Maven distribution + dependencies) is a BuildKit cache mount: kept across builds, not in the image.
# sharing=locked: compose builds both services in parallel and they must not write the cache concurrently.
# Tests run in CI (./mvnw verify), not in the image build.
RUN --mount=type=cache,id=booksmanagement-m2,target=/root/.m2,sharing=locked \
    ./mvnw -B -q -pl author-service -am package -DskipTests -Djacoco.skip=true

# ---- 2. extract: split the fat jar into Spring Boot layers -----------------------------------------------------
FROM eclipse-temurin:${JAVA_VERSION}-jre-alpine AS extract
WORKDIR /extract
COPY --from=build /workspace/author-service/target/author-service.jar application.jar
RUN java -Djarmode=tools -jar application.jar extract --layers --destination extracted

# ---- 3. runtime ------------------------------------------------------------------------------------------------
FROM eclipse-temurin:${JAVA_VERSION}-jre-alpine
LABEL maintainer="tuxotpub"

RUN addgroup -S spring && adduser -S spring -G spring
WORKDIR /application

# Least to most frequently changing, so a code change only rebuilds the last small layer:
# third-party libs, Boot loader, SNAPSHOT libs, then the application layer (this service's classes plus the
# reactor modules booksmanagement-common and publication-grpc-api, which Spring Boot layers as application code).
COPY --from=extract /extract/extracted/dependencies/ ./
COPY --from=extract /extract/extracted/spring-boot-loader/ ./
COPY --from=extract /extract/extracted/snapshot-dependencies/ ./
COPY --from=extract /extract/extracted/application/ ./

# JDK 25 AOT cache (JEP 514): a training run that starts the context and exits, recording loaded/linked classes so
# the real start-up is faster. A mismatch at run time only disables the cache. There is no database at build time
# (H2 is test-only): the training run gets a PostgreSQL URL it never connects to (Hikari connects lazily, Hibernate
# skips JDBC metadata, no Flyway, no SQL init) and no Kafka, gRPC relay or OTLP export.
RUN java -XX:AOTCacheOutput=app.aot -Dspring.context.exit=onRefresh \
        -Dspring.datasource.url=jdbc:postgresql://localhost:5432/aot -Dspring.datasource.username=aot \
        -Dspring.datasource.password=aot -Dspring.flyway.enabled=false -Dspring.sql.init.mode=never \
        -Dspring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect \
        -Dspring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false \
        -Dspring.kafka.listener.auto-startup=false -Dspring.kafka.admin.auto-create=false \
        -Dbooksmanager.outbox.relay.enabled=false -Dbooksmanager.otlp.enabled=false \
        -jar application.jar

USER spring
EXPOSE 8081
ENV JAVA_OPTS="-Xmx256m"
HEALTHCHECK --interval=15s --timeout=3s --start-period=30s --retries=5 \
    CMD wget -qO- http://localhost:8081/actuator/health | grep -q '"status":"UP"' || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -XX:AOTCache=app.aot -jar application.jar"]
