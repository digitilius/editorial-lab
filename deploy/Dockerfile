# syntax=docker/dockerfile:1
# Build context: repository root (docker build -f deploy/Dockerfile .)
#
# Build stage: compiles the application and builds the Vaadin production frontend bundle
# (-Pvaadin.productionMode=true; the template sets productionMode = false in build.gradle).
# The Vaadin Gradle plugin downloads its own Node.js and pnpm during this stage.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src/backend
COPY backend/gradlew backend/settings.gradle backend/build.gradle backend/gradle.properties ./
COPY backend/gradle gradle
RUN --mount=type=secret,id=gpr_user,env=GITHUB_ACTOR \
    --mount=type=secret,id=gpr_key,env=GITHUB_TOKEN \
    ./gradlew --no-daemon --version
COPY backend/src src
COPY api /src/api
RUN --mount=type=secret,id=gpr_user,env=GITHUB_ACTOR \
    --mount=type=secret,id=gpr_key,env=GITHUB_TOKEN \
    ./gradlew --no-daemon bootJar -x test -Pvaadin.productionMode=true

# Runtime stage: JRE only, non-root user, no Node.js or build tools.
FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 --create-home app
# /app must be writable by the app user so Jmix can create /app/.jmix/temp.
RUN mkdir -p /app/files /app && chown -R app:app /app
WORKDIR /app
COPY --from=build --chown=app:app /src/backend/build/libs/editorial-lab-*.jar /app/
# Drop the plain (non-executable) jar that the java plugin builds next to the boot jar.
RUN rm -f /app/*-plain.jar && mv /app/editorial-lab-*.jar /app/app.jar
COPY LICENSE /app/licenses/
USER app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
EXPOSE 8090
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
