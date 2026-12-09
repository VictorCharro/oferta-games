FROM maven:3.9.9-eclipse-temurin-21 AS build

WORKDIR /app
COPY pom.xml .
RUN mvn -q -DskipTests dependency:go-offline

COPY src ./src
RUN mvn -q -DskipTests package

FROM eclipse-temurin:21-jre

# Roda sem root (issue #80): uma falha no Java nao entrega o container inteiro. O volume dos anexos
# (/data/anexos-contato) tem que ser do uid 10001: volume NOVO herda o dono desta pasta; o volume
# antigo, criado como root, foi entregue ao 10001 a mao na VM (chown em 01/12/2026).
RUN useradd --system --uid 10001 --no-create-home --shell /usr/sbin/nologin app \
 && mkdir -p /data/anexos-contato \
 && chown app:app /data/anexos-contato

WORKDIR /app
COPY --from=build /app/target/backend-java-0.0.1-SNAPSHOT.jar app.jar

USER 10001

ENV PORT=8080
# Commit publicado, mostrado na aba Saude do admin (deploy.sh passa --build-arg).
ARG APP_VERSAO=desconhecida
ENV APP_VERSAO=$APP_VERSAO
# HOME no /tmp: o usuario "app" nao tem pasta propria e algumas bibliotecas gravam em user.home.
ENV HOME=/tmp
# Valor so pra rodar a imagem solta; no compose o JAVA_OPTS e sobrescrito (la o heap e maior).
ENV JAVA_OPTS="-Xms128m -Xmx384m"
EXPOSE 8080

# O 'exec' faz o java SUBSTITUIR o shell e virar o PID 1. Sem ele o PID 1 e o sh, que nao repassa
# SIGTERM: o Docker pedia parada, o Java nunca era avisado e so morria no SIGKILL do fim do prazo.
# Efeito pratico - shutdown gracioso e @PreDestroy (que devolve a trava de coleta) nunca rodavam,
# e requisicao em andamento era cortada no meio. Confirmado no log, que mostrava "INFO 8 ---":
# o java estava no PID 8, nao no 1.
CMD ["sh", "-c", "exec java ${JAVA_OPTS} -Dserver.port=${PORT} -jar app.jar"]
