# Builds the web pages and the server, then keeps only what is needed to run them.
FROM node:24-alpine AS web
WORKDIR /web
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

FROM maven:3-eclipse-temurin-21-alpine AS server
WORKDIR /server
COPY backend/pom.xml ./
RUN mvn -B -q dependency:go-offline
COPY backend/src ./src
# The tests need PostgreSQL, so GitHub runs them on every push instead.
RUN mvn -B -q package -DskipTests

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN adduser -D -H aroha
COPY --from=server /server/target/aroha-ledger.jar ./
COPY --from=web /web/dist ./frontend/dist
USER aroha
ENV SPRING_PROFILES_ACTIVE=online
EXPOSE 8080
ENTRYPOINT ["java","-XX:+UseSerialGC","-XX:MaxRAMPercentage=50","-XX:TieredStopAtLevel=1","-jar","aroha-ledger.jar"]
