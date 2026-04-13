# Order Processing API - Reactive Stack

API REST reactiva para procesamiento de pedidos de alta concurrencia.

## Stack Tecnologico

| Componente |  (blocking) | (reactive) |
|------------|---------------|---------------|
| HTTP Server | Tomcat (thread-per-request) | Netty (event loop) |
| Web Framework | Spring MVC | Spring WebFlux |
| Database | JPA + JDBC (blocking) | R2DBC (non-blocking) |
| Connection Pool | HikariCP | R2DBC Pool |
| Async model | CompletableFuture + ThreadPool | Mono/Flux (Project Reactor) |
| Fault tolerance | - | Resilience4j Circuit Breaker |
| Rate limiting | - | Resilience4j Rate Limiter |
| Swagger | springdoc-openapi-webmvc | springdoc-openapi-webflux |

## Requisitos Previos

- **Java 17** o superior
- **Maven 3.8+**
- **Docker** y **Docker Compose**

## Estructura del Proyecto

```
order-processing-api/
├── pom.xml
├── Makefile
├── Dockerfile
├── docker-compose.yml
├── .dockerignore
├── README.md
├── PERFORMANCE_REPORT.md
└── src/
    ├── main/
    │   ├── java/com/orders/
    │   │   ├── com.orders.OrderProcessingApplication.java
    │   │   ├── config/
    │   │   │   ├── DatabaseInitializer.java    # Schema creation (R2DBC)
    │   │   │   └── OpenApiConfig.java          # Swagger / OpenAPI 3
    │   │   ├── controller/
    │   │   │   └── OrderController.java        # Reactive endpoints
    │   │   ├── entity/
    │   │   │   └── OrderEntity.java            # R2DBC entity
    │   │   ├── exception/
    │   │   │   ├── DuplicateOrderException.java
    │   │   │   ├── GlobalExceptionHandler.java # Handles CB + RL errors
    │   │   │   ├── OrderValidationException.java
    │   │   │   └── RateLimitExceededException.java
    │   │   ├── model/
    │   │   │   ├── OrderItem.java
    │   │   │   ├── OrderRequest.java
    │   │   │   └── OrderResponse.java
    │   │   ├── repository/
    │   │   │   └── OrderRepository.java        # ReactiveCrudRepository
    │   │   └── service/
    │   │       └── OrderService.java           # @CircuitBreaker + @RateLimiter
    │   └── resources/
    │       └── application.properties
    └── test/
        ├── java/com/orders/
        │   ├── OrderServiceTest.java           # Unit tests (Mockito + StepVerifier)
        │   └── OrderControllerIT.java          # Integration (WebTestClient + H2)
        └── resources/
            └── application.properties
```

## Despliegue

### Docker Compose (recomendado)

```bash
docker-compose up --build
```

- API: http://localhost:8081
- Swagger UI: http://localhost:8081/swagger-ui.html
- Health + Circuit Breaker: http://localhost:8081/actuator/health

### Ejecucion local

```bash
docker-compose up -d postgres          # Solo PostgreSQL
mvn clean package -DskipTests
java -jar target/order-processing-api-2.0.0.jar
```

## Tests

```bash
make test-unit          # Unit tests (Mockito + StepVerifier, sin Docker)
make test-integration   # Integration tests (WebTestClient + H2, sin Docker)
```

## Swagger / OpenAPI 3

Disponible en http://localhost:8081/swagger-ui.html una vez levantada la app.

Endpoints agrupados por tags:
- **Processing**: POST /processOrder (con Rate Limiter + Circuit Breaker)
- **Database Queries**: GET /orders, /orders/{id}, /orders/customer/{id}
- **Metrics**: GET /metrics/orders (incluye stats de Resilience4j)

## Resilience4j

### Circuit Breaker

Monitorea las llamadas a la base de datos. Si la tasa de fallos supera el umbral,
el circuito se abre y las solicitudes reciben una respuesta degradada sin tocar la DB.

| Estado | Comportamiento |
|--------|----------------|
| CLOSED | Normal: requests pasan a la DB |
| OPEN | Todas las requests van al fallback (503) |
| HALF_OPEN | Permite 3 requests de prueba para verificar recovery |

Configuracion:
- Ventana: ultimas 10 llamadas
- Umbral de fallo: 50%
- Tiempo en OPEN: 10 segundos
- Calls en HALF_OPEN: 3

### Rate Limiter

Limita la cantidad de requests por segundo para prevenir sobrecarga.

| Parametro | Valor |
|-----------|-------|
| Requests por segundo | 500 |
| Timeout de espera | 500ms |

Si se excede, retorna 429 Too Many Requests.

## Endpoints

| Metodo | Endpoint | Descripcion | Proteccion |
|--------|----------|-------------|------------|
| POST | `/processOrder` | Procesar pedido | Rate Limiter + Circuit Breaker |
| GET | `/orders` | Listar todos | - |
| GET | `/orders/{orderId}` | Consultar por ID | - |
| GET | `/orders/customer/{customerId}` | Consultar por cliente | - |
| GET | `/metrics/orders` | Metricas del sistema | - |
| GET | `/actuator/health` | Health + estado del CB | - |

## Makefile

```bash
make help               # Ver todos los comandos
make build              # Compilar
make test-unit          # Tests unitarios
make test-integration   # Tests de integracion
make docker-up          # Levantar todo
make docker-down        # Detener
make docker-rebuild     # Rebuild completo
make docker-logs        # Ver logs
make curl-test          # Enviar pedido de prueba
make curl-metrics       # Ver metricas
make curl-load          # Prueba de carga (100 requests)
make curl-health        # Ver estado del circuit breaker
```
