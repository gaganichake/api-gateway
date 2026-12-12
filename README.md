# API Gateway

The single entry point for the currency microservices. It is built with **Spring Cloud Gateway**. It finds backend services through the **Eureka** naming server, spreads requests across their instances, and logs every request that passes through. It also sends distributed tracing data to **Zipkin** over **RabbitMQ**.

```
                         ┌──────────────────────┐
                         │  Eureka Naming Server│  :8761
                         └──────────▲───────────┘
                                    │ service lookup
 client ──► API Gateway :8765 ──────┼──────────► currency-exchange   (lb://)
                 │                  └──────────► currency-conversion (lb://)
                 │ trace spans
                 ▼
            RabbitMQ :5672 ──► Zipkin :9411
```

## Features

| Feature | Where it lives | What it does |
|---|---|---|
| **Custom routing** | `ApiGatewayConfiguration` | Routes are set in Java with `RouteLocatorBuilder` (see [Routes](#routes)). |
| **Service discovery and load balancing** | `lb://` URIs + Eureka client | Looks up service instances in Eureka by name and spreads requests across them. |
| **Request enrichment** | `/get` route | Shows how to add a request header and a query parameter at the gateway. |
| **URL rewriting** | `/currency-conversion-new/**` route | Rewrites the path before the request is forwarded. |
| **Global request logging** | `LoggingFilter` | A `GlobalFilter` that logs the path of every incoming request. |
| **Distributed tracing** | Sleuth + Zipkin + `spring-rabbit` | Gives each request a trace ID and sends its spans to Zipkin through RabbitMQ. Sampling is 100% (`spring.sleuth.sampler.probability=1.0`). |
| **Health and metrics** | Spring Boot Actuator | Serves `/actuator/health` and other operational endpoints. |

## Tech stack

- Java 8+ (compiled for 1.8; the Docker image runs on JRE 17)
- Spring Boot 2.6.6
- Spring Cloud 2021.0.1 (Gateway, Netflix Eureka Client, Sleuth, Zipkin)
- Spring AMQP (RabbitMQ)
- Maven (wrapper included)

## Routes

| Incoming path | Forwarded to | Notes |
|---|---|---|
| `/get` | `http://httpbin.org:80/get` | Demo route. Adds the header `myHeader: myUrl` and the query parameter `myParam=myValue`. |
| `/currency-exchange/**` | `lb://currency-exchange` | Load-balanced through Eureka. |
| `/currency-conversion/**` | `lb://currency-conversion` | Load-balanced through Eureka. |
| `/currency-conversion-feign/**` | `lb://currency-conversion` | Load-balanced through Eureka. |
| `/currency-conversion-new/**` | `lb://currency-conversion` | Path is rewritten to `/currency-conversion-feign/**`. |

> **Discovery locator (off):** `application.properties` has commented-out `spring.cloud.gateway.discovery.locator.*` settings. If you turn them on, the gateway makes a route for every service registered in Eureka, at `/<service-name>/**`. The custom routes above are used instead.

## Prerequisites

These services need to be running before you start the gateway:

| Service | Default address | Required? |
|---|---|---|
| Eureka naming server | `http://localhost:8761/eureka` | Yes, for the `lb://` routes |
| `currency-exchange` and `currency-conversion` services | Registered in Eureka | Yes, for their routes |
| RabbitMQ | `localhost:5672` | For tracing |
| Zipkin (reading from RabbitMQ) | `http://localhost:9411` | For tracing |

To start RabbitMQ and Zipkin quickly with Docker:

```bash
docker network create currency-network

docker run -d --name rabbitmq --network currency-network \
  -p 5672:5672 -p 15672:15672 rabbitmq:3-management

docker run -d --name zipkin --network currency-network \
  -p 9411:9411 -e RABBIT_URI=amqp://guest:guest@rabbitmq:5672 \
  openzipkin/zipkin
```

## Configuration

`src/main/resources/application.properties`:

```properties
spring.application.name=api-gateway
server.port=8765
eureka.client.serviceUrl.defaultZone=http://localhost:8761/eureka
spring.sleuth.sampler.probability=1.0
```

You can override any property with an environment variable. This is useful in containers:

| Property | Environment variable | Default |
|---|---|---|
| `server.port` | `SERVER_PORT` | `8765` |
| `eureka.client.serviceUrl.defaultZone` | `EUREKA_CLIENT_SERVICEURL_DEFAULTZONE` | `http://localhost:8761/eureka` |
| `spring.rabbitmq.host` | `SPRING_RABBITMQ_HOST` | `localhost` |
| `spring.sleuth.sampler.probability` | `SPRING_SLEUTH_SAMPLER_PROBABILITY` | `1.0` |

## Running locally

```bash
# Build and run the tests
./mvnw clean package

# Run the application
./mvnw spring-boot:run
# or
java -jar target/api-gateway-0.0.1-SNAPSHOT.jar
```

The gateway listens on **http://localhost:8765**.

## Running with Docker

There are two ways to build an image.

**1. With the Dockerfile** (a multi-stage build: Maven builds the jar, then it runs on Eclipse Temurin JRE 17):

```bash
docker build -t currency/app-api-gateway:0.0.1-SNAPSHOT .
```

**2. With Spring Boot Cloud Native Buildpacks** (the image name is set in `pom.xml`):

```bash
./mvnw spring-boot:build-image
# produces currency/app-api-gateway:0.0.1-SNAPSHOT
```

Run the image on the same network as Eureka, RabbitMQ and Zipkin:

```bash
docker run -d --name api-gateway --network currency-network -p 8765:8765 \
  -e EUREKA_CLIENT_SERVICEURL_DEFAULTZONE=http://naming-server:8761/eureka \
  -e SPRING_RABBITMQ_HOST=rabbitmq \
  currency/app-api-gateway:0.0.1-SNAPSHOT
```

(`naming-server` stands for whatever container name your Eureka server uses.)

## Usage examples

```bash
# Demo route: httpbin echoes back the header and parameter the gateway added
curl http://localhost:8765/get

# Currency exchange through the gateway
curl http://localhost:8765/currency-exchange/from/USD/to/INR

# Currency conversion (RestTemplate and Feign versions)
curl http://localhost:8765/currency-conversion/from/USD/to/INR/quantity/10
curl http://localhost:8765/currency-conversion-feign/from/USD/to/INR/quantity/10

# Rewritten URL: forwarded as /currency-conversion-feign/from/USD/to/INR/quantity/10
curl http://localhost:8765/currency-conversion-new/from/USD/to/INR/quantity/10

# Health check
curl http://localhost:8765/actuator/health
```

> The paths after the route prefix (for example `/from/USD/to/INR`) belong to the backend services. Change them to match your services' endpoints.

Each request shows up in the gateway log:

```
Path of the request received at API Gateway -> /currency-exchange/from/USD/to/INR
```

To see the whole request chain across services, open Zipkin at **http://localhost:9411** and search for `api-gateway`.

## Project structure

```
src/main/java/com/gagan/microservices/apigateway/
├── ApiGatewayApplication.java     # Spring Boot entry point
├── ApiGatewayConfiguration.java   # Route definitions
└── LoggingFilter.java             # Global filter that logs every request
src/main/resources/
└── application.properties         # Port, Eureka and Sleuth settings
Dockerfile                         # Multi-stage container build
```

## Adding a new route

Add a `.route(...)` entry in `ApiGatewayConfiguration#gatewayRouter`:

```java
.route(p -> p.path("/my-service/**")
        .uri("lb://my-service"))   // the name the service registers with in Eureka
```
