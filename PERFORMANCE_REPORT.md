# Informe de Rendimiento y Optimizacion - Reactive

## 1. Arquitectura

### Modelo de Concurrencia

```
(Reactive):
  Request -> Netty Event Loop (4 threads) -> Mono/Flux pipeline -> Mono.delayElement()
           -> R2DBC (non-blocking) -> R2DBC Pool -> PostgreSQL
```

Reutiliza unos pocos threads del event loop para miles de requests concurrentes.

### Flujo Reactivo Completo

```
HTTP Request (Netty)
    -> @RateLimiter: permite hasta 500 req/s, 429 si excede
    -> @CircuitBreaker: monitorea fallos, fallback si abierto
    -> ConcurrentHashMap.putIfAbsent() (duplicate check)
    -> Validate business rules
    -> Mono.delayElement() (non-blocking delay, no Thread.sleep)
    -> R2DBC save (non-blocking DB write)
    -> LongAdder metrics update
    -> Response (201 Created)
```

### Decisiones de Diseno

#### Spring WebFlux + Netty
- Netty usa ~4 event loop threads (1 por core) en vez de ~200 threads de Tomcat.
- No hay context switching entre threads para I/O: todo es non-blocking.
- Backpressure nativo: si el consumidor es lento, el productor se adapta.

#### R2DBC vs JDBC
- JDBC bloquea el thread mientras espera la respuesta de la DB.
- R2DBC registra un callback y libera el thread inmediatamente.
- El R2DBC Pool mantiene conexiones reutilizables (similar a HikariCP).

#### Mono.delayElement() vs Thread.sleep()
- `Thread.sleep()` bloquea el thread (desperdicio en modelo reactivo).
- `Mono.delayElement()` programa un timer sin bloquear ningun thread.
- El thread queda libre para procesar otras requests mientras tanto.

#### Resilience4j Circuit Breaker
- Patron de fault tolerance para proteger la DB bajo fallos.
- Si >50% de las ultimas 10 llamadas fallan, el circuito se abre.
- En estado OPEN: retorna fallback inmediato sin intentar la DB.
- Despues de 10s: entra en HALF_OPEN y prueba con 3 requests.
- Previene cascading failures: si la DB esta caida, no la saturamos.

#### Resilience4j Rate Limiter
- Limita a 500 requests/segundo para prevenir sobrecarga.
- Si un burst excede el limite, las requests esperan hasta 500ms.
- Si aun no hay permiso, retorna 429 Too Many Requests.
- Protege tanto a la app como a la DB de picos extremos.

## 2. Dockerizacion

```
+-------------------------------------+
|         docker-compose.yml          |
+--------------+----------------------+
|  orders-api  |  orders-postgres     |
|  (Netty)  |  (PostgreSQL 16)     |
|  Port: 8081  |  Port: 5432          |
|  Swagger UI  |  Volume: pgdata      |
+--------------+----------------------+
       |  orders-network  |
       +------------------+
```

## 3. Estrategia de Testing

| Tipo | Archivo | Herramientas | Docker? |
|------|---------|-------------|---------|
| Unitario | `*Test.java` | Mockito + StepVerifier | No |
| Integracion | `*IT.java` | WebTestClient + H2 R2DBC | No |

### Resultados

#### Tests Unitarios (OrderServiceTest)
| Test | Resultado | Descripcion |
|------|-----------|-------------|
| testProcessValidOrder | PASS | Flujo reactivo completo |
| testRejectDuplicateOrder | PASS | ConcurrentHashMap.putIfAbsent() atomico |
| testRejectInconsistentAmount | PASS | Validacion (no llega a DB) |
| testTotalCalculation | PASS | Calculo correcto |
| testConcurrentProcessing | PASS | 100 orders concurrentes |
| testMetrics | PASS | Contadores LongAdder |
| testDbErrorHandling | PASS | Error de DB incrementa totalFailed |

#### Tests de Integracion (OrderControllerIT)
| Test | Resultado | Descripcion |
|------|-----------|-------------|
| testProcessValidOrder | PASS | HTTP 201 con WebTestClient |
| testProcessInvalidOrder | PASS | HTTP 400 validacion |
| testProcessOrderWithoutItems | PASS | HTTP 400 items vacios |
| testGetExistingOrder | PASS | GET order desde DB |
| testGetNonExistentOrder | PASS | HTTP 404 |
| testGetOrdersByCustomer | PASS | Filtro por cliente |
| testMetricsEndpoint | PASS | Metricas con stats de Resilience4j |
| testConcurrentLoad | PASS | 200 requests concurrentes |

## 4. Metricas de Rendimiento Esperadas

| Metrica | (blocking) | (reactive) |
|---------|------------|------------|
| Threads bajo carga | 100+ | ~4 (event loop) |
| Memoria por request | ~1MB (stack) | ~1KB (callback) |
| Throughput | ~150-300 req/s | ~500-1000 req/s |
| Latencia promedio | 250-400ms | 200-350ms |
| Max concurrent connections | ~200 (Tomcat pool) | ~10000+ (Netty) |
| Rate limiting | No | 500 req/s (configurable) |
| Fault tolerance | No | Circuit Breaker con fallback |

## 5. Prevencion de Problemas

### Condiciones de Carrera
- ConcurrentHashMap.putIfAbsent() para duplicados.
- Unique constraint en PK como segunda defensa.

### Backpressure
- Nativo: Reactor maneja backpressure automaticamente.

### Cascading Failures
-  Circuit Breaker corta el trafico a la DB y retorna fallback.

### Sobrecarga
- Rate Limiter rechaza exceso con 429 antes de consumir recursos.

## 6. Areas de Mejora Futura

1. **Redis**: cache distribuido para escalar horizontalmente.
2. **Kafka**: event sourcing para desacoplar procesamiento de persistencia.
3. **Kubernetes**: autoscaling basado en metricas de Resilience4j.
4. **Prometheus + Grafana**: dashboards de metricas en tiempo real.
5. **Retry pattern**: Resilience4j Retry para reintentos automaticos con backoff.
