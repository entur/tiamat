# The extract runs on the build platform, so a multi-arch build needs no emulation
FROM --platform=$BUILDPLATFORM gcr.io/distroless/java25-debian13:nonroot@sha256:1824306a43ade0e23658a606e8b6bd4422778a5e5d437cfc7c4035dce32396ca AS builder
WORKDIR /builder
COPY target/tiamat.jar application.jar
RUN [ "java", "-Djarmode=tools", "-jar", "application.jar", "extract", "--layers", "--destination", "extracted" ]

FROM gcr.io/distroless/java25-debian13:nonroot@sha256:1824306a43ade0e23658a606e8b6bd4422778a5e5d437cfc7c4035dce32396ca
WORKDIR /deployments
COPY --from=builder --chown=0:0 /builder/extracted/dependencies/ ./
COPY --from=builder --chown=0:0 /builder/extracted/spring-boot-loader/ ./
COPY --from=builder --chown=0:0 /builder/extracted/snapshot-dependencies/ ./
COPY --from=builder --chown=0:0 /builder/extracted/application/ ./
EXPOSE 8777
# Netty and grpc still use JNI and sun.misc.Unsafe, which Java 25 warns about.
# Orika's CloneableConverter needs java.lang open.
ENTRYPOINT [ "java", "--enable-native-access=ALL-UNNAMED", "--sun-misc-unsafe-memory-access=allow", "--add-opens=java.base/java.lang=ALL-UNNAMED", "-jar", "application.jar" ]
