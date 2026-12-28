# SPDX-License-Identifier: EUPL-1.2
FROM eclipse-temurin:25-jre-noble@sha256:e1f573688f5faf6da5726c0edc3a52bfd8b160f512532ba3aa5a37a79d5c9ffb
RUN install -d -m 0700 -o 10001 -g 10001 /handoff /state
COPY --chmod=u=rwX,go=rX candidate/ /opt/pulse/
USER 10001:10001
WORKDIR /opt/pulse
ENTRYPOINT ["java","--enable-native-access=ALL-UNNAMED","-jar","quarkus-run.jar"]
