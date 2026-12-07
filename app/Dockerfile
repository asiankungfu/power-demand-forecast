# ---- ビルド用 ----
FROM maven:3.10.0-eclipse-temurin-27 AS build
WORKDIR /src
COPY pom.xml ./
RUN mvn -q -B dependency:go-offline
COPY src/ src/
# テストは CI（GitHub Actions）で実行済み。ここでは本番用の jar だけ作る
RUN mvn -q -B -DskipTests package && cp target/power-forecast-*.jar /app.jar

# ---- 実行用（JRE だけの小さいイメージ）----
FROM eclipse-temurin:17-jre
RUN useradd --system --uid 10001 app
USER app
COPY --from=build /app.jar /app/app.jar
# Render の無料枠はメモリ 512MB。JVM がそれを超えないよう割合で上限を決め、GC も軽いものにする
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xss512k"
ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
