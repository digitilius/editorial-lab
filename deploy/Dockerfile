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
# Frontend npm dependencies, including the vendored BPMN editor tarball (7.1).
COPY backend/package.json backend/package-lock.json ./
COPY backend/vendor vendor/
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
# Pandoc for docx/markdown import and export (step 1.6): pinned release, checksum verified.
ARG PANDOC_VERSION=3.14
ARG TARGETARCH
ADD https://github.com/jgm/pandoc/releases/download/${PANDOC_VERSION}/pandoc-${PANDOC_VERSION}-1-${TARGETARCH}.deb /tmp/pandoc.deb
RUN set -eu; \
    case "${TARGETARCH}" in \
      amd64) sha=dedb81f20345b76d7168ba551d90abceb707977fece789a79874094fe3833915 ;; \
      arm64) sha=3e8e676a641ff752284d474951fe7a7f4a08c04cb3915fe0b20049c1be27f6c4 ;; \
      *) echo "Unsupported architecture: ${TARGETARCH}" >&2; exit 1 ;; \
    esac; \
    echo "${sha}  /tmp/pandoc.deb" | sha256sum -c -; \
    dpkg -i /tmp/pandoc.deb; \
    rm /tmp/pandoc.deb; \
    pandoc --version | head -n 1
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
