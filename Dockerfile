FROM eclipse-temurin:25-jdk-noble AS build
RUN apt-get update && apt-get install -y --no-install-recommends maven && rm -rf /var/lib/apt/lists/*
WORKDIR /project
COPY pom.xml ./
COPY digital-mess/ digital-mess/
COPY billing-payment/ billing-payment/
RUN mvn -B -f digital-mess/pom.xml -Dmaven.test.skip=true install \
    && mvn -B -f billing-payment/pom.xml -Dmaven.test.skip=true -Dspotbugs.skip=true install
COPY src/ src/
RUN mvn -B -Dmaven.test.skip=true package

FROM eclipse-temurin:25-jre-noble
WORKDIR /app
COPY --from=build /project/target/campus-mess-0.2.0.jar app.jar
USER 10001
EXPOSE 10000
CMD ["sh", "-ec", "test -n \"$RENDER_DB_URL\"; export MESS_DB_URL=\"jdbc:postgresql://${RENDER_DB_URL##*@}\"; exec java -Xms32m -Xmx192m -XX:ActiveProcessorCount=2 -XX:TieredStopAtLevel=1 -jar app.jar --server.port=\"${PORT:-10000}\""]
