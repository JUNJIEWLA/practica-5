FROM gradle:8.7.0-jdk21 AS builder
WORKDIR /app
COPY . .
RUN gradle clean installDist --no-daemon

FROM eclipse-temurin:21-jre
WORKDIR /opt/app
COPY --from=builder /app/build/install/pract2Vlog ./
EXPOSE 7000
ENV DB_MODE=postgres
ENV DB_HOST=db
ENV DB_PORT=5432
ENV DB_NAME=blogdb
ENV DB_USER=bloguser
ENV DB_PASSWORD=blogpass
ENV HIBERNATE_DDL=update
ENV HIBERNATE_SHOW_SQL=false
CMD ["./bin/pract2Vlog"]
