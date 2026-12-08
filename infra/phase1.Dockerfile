FROM maven:3.9-eclipse-temurin-21 AS service-build
WORKDIR /workspace
ARG SRI_MODULE
COPY services/ ./
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp -pl "$SRI_MODULE" -am package \
    && cp "$SRI_MODULE"/target/*.jar /workspace/app.jar

FROM eclipse-temurin:21-jre-jammy AS service
WORKDIR /app
COPY --from=service-build /workspace/app.jar ./app.jar
USER 10001
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

FROM node:22-alpine AS portal-build
WORKDIR /app
COPY frontend/package*.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/index.html ./
COPY frontend/src ./src
ARG SRI_PORTAL=phase1
RUN VITE_SRI_PORTAL="$SRI_PORTAL" npm run build

FROM service AS gateway
COPY --from=portal-build /app/dist /app/portal
