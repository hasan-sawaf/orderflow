# OrderFlow

![Java 27](https://img.shields.io/badge/Java-27-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot 4.2](https://img.shields.io/badge/Spring%20Boot-4.2.0-6DB33F?logo=springboot&logoColor=white)
![SQL Server](https://img.shields.io/badge/SQL%20Server-Flyway-CC2927?logo=microsoftsqlserver&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-Caching%20%26%20Rate%20Limit-DC382D?logo=redis&logoColor=white)
![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)

An inventory and order management REST API built with **Java 27**, **Spring Boot 4.2**, **Microsoft SQL Server**, **Flyway**, and **Redis**.

OrderFlow focuses on the real backend concerns that matter in production: preventing stock overselling under concurrent checkout requests, enforcing a strict order lifecycle, caching hot catalog reads without breaking on Redis outages, and protecting endpoints with distributed token-bucket rate limiting.

---

## Architecture

```mermaid
flowchart TD
    Client["Client / Postman / Swagger UI"] --> Corr["CorrelationIdFilter (X-Request-Id)"]
    Corr --> RL["RateLimitingFilter (X-RateLimit-* / 429)"]
    RL -->|"Atomic Lua Script"| Redis["Redis 7"]
    RL -.->|"Auto fallback if offline"| MemRL["In-Memory Token Bucket"]

    RL --> API["REST Controllers (/api/v1/*)"]
    API -->|"Validated Record DTOs"| Svc["Transactional Services"]
    Svc -->|"@Cacheable / @CacheEvict (Jackson 3)"| Redis
    Svc -.->|"CircuitBreakingCacheManager"| Repo["Spring Data JPA Repositories"]
    Svc --> Repo
    Repo -->|"PESSIMISTIC_WRITE + @EntityGraph"| DB["Microsoft SQL Server (OrderFlowDB)"]

    API -.->|"Errors"| GEH["GlobalExceptionHandler (ApiError JSON)"]
    Svc -.->|"Errors"| GEH
    GEH --> Client
```

---

## Key Engineering Decisions

- **Deadlock-Free Inventory Locking:** Every stock deduction or restoration (`create`, `cancel`, `addItem`, `removeItem`, `adjustStock`) acquires row-level `PESSIMISTIC_WRITE` locks (`UPDLOCK` in SQL Server). When an order touches multiple products, product IDs are sorted ascending via a `TreeMap` before locking so concurrent orders never deadlock.
- **Strict Order State Machine:** `OrderStatus` encapsulates valid transitions directly in the domain model. Line items can only be added or removed while an order is `PENDING`, and cancelling a `PENDING` or `CONFIRMED` order atomically restores reserved inventory. Unit prices are snapshotted onto `order_items` at order time so later catalog price edits never alter historical totals.
- **Type-Safe Redis Caching with Circuit Breaker:** Uses Spring Data Redis 4 with Jackson 3 (`tools.jackson.*`) and per-cache typed `JacksonJsonRedisSerializer` configurations for Java `record`s and `List<CategoryResponse>`. A `CircuitBreakingCacheManager` wraps `RedisCacheManager` so if Redis is unreachable, requests fall through to SQL Server with zero `500` errors and automatically reconnect once Redis recovers.
- **Atomic Lua Token-Bucket Rate Limiting:** Enforces tiered per-IP quotas (`READ`: 100/min, `WRITE`: 30/min, `POST /api/v1/orders`: 15/min) in a single Redis round-trip (`rate_limit_token_bucket.lua`), with automatic fallback to a bounded in-memory token bucket if Redis is offline. Every `/api/**` response exposes `X-RateLimit-Limit`, `X-RateLimit-Remaining`, `X-RateLimit-Reset`, and `X-Request-Id`.
- **Schema Governance & Query Safety:** Flyway owns all DDL (`V1__init_schema.sql`), Hibernate runs in `ddl-auto: validate` with `open-in-view: false`, list queries use `JpaSpecificationExecutor` + `@EntityGraph` to avoid N+1 queries and SQL Server untyped `NULL` issues, and pagination enforces sort-field allowlists with a max page size of `100`.

---

## Database Schema

```mermaid
erDiagram
    categories ||--o{ products : "category_id"
    products ||--o{ order_items : "product_id"
    orders ||--|{ order_items : "order_id (CASCADE)"
    customers ||--o{ orders : "customer_id"

    categories {
        BIGINT id PK
        NVARCHAR_100 name UK
        NVARCHAR_500 description
        DATETIME2 created_at
    }

    products {
        BIGINT id PK
        NVARCHAR_50 sku UK
        NVARCHAR_150 name
        NVARCHAR_1000 description
        DECIMAL_18_2 price
        INT stock_quantity
        BIGINT category_id FK
        DATETIME2 created_at
        DATETIME2 updated_at
    }

    customers {
        BIGINT id PK
        NVARCHAR_150 full_name
        NVARCHAR_255 email UK
        NVARCHAR_30 phone
        DATETIME2 created_at
    }

    orders {
        BIGINT id PK
        BIGINT customer_id FK
        NVARCHAR_30 status
        DECIMAL_18_2 total_amount
        DATETIME2 created_at
        DATETIME2 updated_at
    }

    order_items {
        BIGINT id PK
        BIGINT order_id FK
        BIGINT product_id FK
        INT quantity
        DECIMAL_18_2 unit_price
    }
```

---

## Order Lifecycle

```mermaid
stateDiagram-v2
    [*] --> PENDING : Create Order (Deducts Stock)
    PENDING --> CONFIRMED : Confirm
    PENDING --> CANCELLED : Cancel (Restores Stock)
    CONFIRMED --> SHIPPED : Ship
    CONFIRMED --> CANCELLED : Cancel (Restores Stock)
    SHIPPED --> DELIVERED : Deliver
    DELIVERED --> [*]
    CANCELLED --> [*]
```

---

## Project Layout

```text
orderflow/
├── .github/workflows/ci.yml              # GitHub Actions CI (build & test on Java 27)
├── Dockerfile                            # Multi-stage Java 27 production container
├── docker-compose.yml                    # Local Redis 7 (+ optional SQL Server profile)
├── .env.example                          # Environment variables template
├── pom.xml                               # Maven configuration (Spring Boot 4.2.0)
├── postman/
│   └── OrderFlow.postman_collection.json # Ready-to-import Postman collection (30 requests)
└── src/
    ├── main/
    │   ├── java/com/orderflow/
    │   │   ├── OrderflowApplication.java
    │   │   ├── config/                   # Redis cache, circuit breaker, OpenAPI, correlation filter
    │   │   ├── controller/               # REST controllers & PaginationSupport
    │   │   ├── dto/                      # Immutable Java record DTOs & PagedResponse
    │   │   ├── entity/                   # JPA entities & OrderStatus state machine
    │   │   ├── exception/                # Domain exceptions & GlobalExceptionHandler
    │   │   ├── ratelimit/                # Token-bucket rate limiter filter, service & config
    │   │   ├── repository/               # Spring Data JPA repositories & Specifications
    │   │   └── service/                  # Transactional business logic & cache eviction
    │   └── resources/
    │       ├── application.yml
    │       ├── db/migration/V1__init_schema.sql
    │       └── scripts/rate_limit_token_bucket.lua
    └── test/java/com/orderflow/          # Unit, @WebMvcTest, serializer & context tests
```

---

## Tech Stack

| Layer | Technology |
|---|---|
| Language & Runtime | Java 27 |
| Framework | Spring Boot `4.2.0` (WebMVC, Data JPA, Validation, Cache, Data Redis, Actuator) |
| Database & Migrations | Microsoft SQL Server, Hibernate ORM `7.4`, Flyway `12.11` |
| Caching & Rate Limiting | Redis 7 (Lettuce, Jackson 3, Atomic Lua Script + In-Memory Fallback) |
| API Documentation | Springdoc OpenAPI `3.2.1` (Swagger UI + OpenAPI 3 JSON) |
| Testing & CI | JUnit 5, Mockito, MockMvc, GitHub Actions, Docker |

---

## Getting Started

### Prerequisites
- **JDK 27**
- **Microsoft SQL Server** on `localhost:1433` with a database named `OrderFlowDB` (or use Docker Compose below)
- **Redis 7** on `localhost:6379` *(optional — if Redis is not running locally, caching falls through to SQL Server and rate limiting automatically uses in-memory token buckets)*

### 1. Start Dependencies (Optional via Docker)
```bash
# Start Redis only (recommended if you already run SQL Server locally)
docker compose up -d

# Or start both Redis and SQL Server together
docker compose --profile full up -d
```

### 2. Configure Environment (Optional)
Copy `.env.example` or export any of the variables below:

| Variable | Default | Description |
|---|---|---|
| `DB_URL` | `jdbc:sqlserver://localhost:1433;databaseName=OrderFlowDB;...` | SQL Server JDBC URL |
| `DB_USERNAME` | `orderflow_user` | Database user |
| `DB_PASSWORD` | `password123` | Database password |
| `REDIS_HOST` | `localhost` | Redis host |
| `REDIS_PORT` | `6379` | Redis port |
| `REDIS_PASSWORD` | *(empty)* | Redis password (optional) |
| `CACHE_TYPE` | `redis` | Cache provider (`redis`, `simple`, `none`) |
| `RATE_LIMIT_ENABLED` | `true` | Toggle HTTP rate limiting |
| `RATE_LIMIT_STORAGE` | `redis` | Rate-limit backend (`redis` or `memory`) |
| `SERVER_PORT` | `8080` | HTTP server port |

### 3. Run the API
```bash
# Windows
.\mvnw.cmd spring-boot:run

# macOS / Linux
./mvnw spring-boot:run
```

Flyway automatically runs `V1__init_schema.sql` on startup and Hibernate validates every entity against the database.

### 4. Interactive Docs & Postman
- **Swagger UI:** `http://localhost:8080/swagger-ui/index.html`
- **OpenAPI JSON:** `http://localhost:8080/v3/api-docs`
- **Health Check:** `http://localhost:8080/actuator/health`
- **Postman:** Import `postman/OrderFlow.postman_collection.json` (pre-configured for `http://localhost:8080`).

---

## API Overview

| Resource | Endpoints |
|---|---|
| **Categories** | `GET /api/v1/categories`, `GET /api/v1/categories/{id}`, `POST /api/v1/categories`, `PUT /api/v1/categories/{id}`, `DELETE /api/v1/categories/{id}` |
| **Products** | `GET /api/v1/products`, `GET /api/v1/products/{id}`, `GET /api/v1/products/sku/{sku}`, `GET /api/v1/products/low-stock`, `POST /api/v1/products`, `PUT /api/v1/products/{id}`, `PATCH /api/v1/products/{id}/stock`, `DELETE /api/v1/products/{id}` |
| **Customers** | `GET /api/v1/customers`, `GET /api/v1/customers/{id}`, `GET /api/v1/customers/{id}/orders`, `POST /api/v1/customers`, `PUT /api/v1/customers/{id}`, `DELETE /api/v1/customers/{id}` |
| **Orders** | `GET /api/v1/orders`, `GET /api/v1/orders/{id}`, `POST /api/v1/orders`, `PATCH /api/v1/orders/{id}/status`, `POST /api/v1/orders/{id}/items`, `DELETE /api/v1/orders/{id}/items/{itemId}`, `POST /api/v1/orders/{id}/cancel` |
| **Observability** | `GET /actuator/health`, `GET /actuator/info`, `GET /actuator/caches` |

### Quick End-to-End Example
```bash
# 1. Create a category
curl -X POST http://localhost:8080/api/v1/categories \
  -H "Content-Type: application/json" \
  -d '{"name":"Electronics","description":"Workstations and peripherals"}'

# 2. Add a product (stock = 10)
curl -X POST http://localhost:8080/api/v1/products \
  -H "Content-Type: application/json" \
  -d '{"sku":"LAPTOP-PRO-16","name":"ProBook 16","price":1499.99,"stockQuantity":10,"categoryId":1}'

# 3. Register a customer
curl -X POST http://localhost:8080/api/v1/customers \
  -H "Content-Type: application/json" \
  -d '{"fullName":"Layla Hassan","email":"layla.hassan@example.com","phone":"+1-555-0142"}'

# 4. Place an order (atomically deducts 2 units -> stock becomes 8)
curl -X POST http://localhost:8080/api/v1/orders \
  -H "Content-Type: application/json" \
  -d '{"customerId":1,"items":[{"productId":1,"quantity":2}]}'

# 5. Cancel the order (atomically restores 2 units -> stock returns to 10)
curl -X POST http://localhost:8080/api/v1/orders/1/cancel
```

---

## Testing & Packaging

```bash
# Run unit, @WebMvcTest, and Jackson 3 Redis serializer tests (40 tests, no DB/Redis required)
./mvnw test

# Run full suite including live SQL Server + Flyway + Hibernate schema validation (41 tests)
./mvnw test -Pintegration

# Build production JAR
./mvnw package -DskipTests
```

---

## License

This project is licensed under the [MIT License](LICENSE).
