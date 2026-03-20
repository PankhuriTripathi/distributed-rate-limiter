# Distributed Rate Limiter & Request Router

A production-grade distributed rate limiting system built with Java 21, Spring Boot 3, Redis, Kafka, and MongoDB. Designed to demonstrate real-world backend engineering patterns relevant to high-QPS, low-latency distributed systems.

---

## Architecture

```
Client Request
      │
      ▼
┌─────────────────────────────────────────┐
│           gateway-core (:8080)          │
│  RateLimiterFilter                      │
│    → ClientKeyResolver                  │
│    → RuleConfigService (ConcurrentMap)  │
│    → RateLimiterService                 │
│        → Redis Lua script (atomic)      │
│    → Kafka producer (audit event)       │
└─────────┬───────────────────┬───────────┘
          │ allow             │ deny
          ▼                   ▼
    Upstream service     HTTP 429
                        Retry-After header

┌──────────────────────┐    ┌─────────────────────────┐
│  config-service      │    │  audit-consumer (:8082)  │
│  (:8081)             │    │                         │
│  Admin REST API      │───▶│  Kafka listener         │
│  MongoDB persistence │    │  MongoDB writer         │
│  Kafka producer      │    │  TTL index (30 days)    │
└──────────────────────┘    └─────────────────────────┘
```

### Four Maven modules

| Module | Port | Responsibility |
|---|---|---|
| `common` | — | Shared DTOs, enums (library only) |
| `gateway-core` | 8080 | Filter chain, Redis Lua scripts, Kafka producer |
| `config-service` | 8081 | Admin REST API, MongoDB persistence, Kafka config events |
| `audit-consumer` | 8082 | Kafka consumer, audit log writer, analytics queries |

---

## Key Design Decisions

### 1. Atomic Redis operations via Lua
Multiple gateway instances share one Redis. A naive `GET → compare → SET` creates a race condition where two instances both read `count=99`, both allow the request, and both write `count=100` — but the true count should be 101.

Lua scripts execute atomically on Redis (single-threaded), eliminating this race. The script also uses `EVALSHA` (cached SHA) rather than `EVAL` on every request.

### 2. Two algorithms, config-selectable per client

- **Sliding window** — precise, uses a Redis sorted set with timestamps as scores. Best for general API rate limiting.
- **Token bucket** — memory-constant (two fields per client), handles burst naturally. Best for payment or auth routes.

### 3. Fail-open / fail-closed policy
If Redis becomes unavailable, each rule declares its fallback: `failOpen: true` (allow) or `failOpen: false` (deny). Critical routes are fail-closed. This is an explicit documented choice, not silent degradation.

### 4. Config hot-reload without restart
The admin REST API writes to MongoDB and publishes a `ConfigChangeEvent` to Kafka. Every gateway instance has a `@KafkaListener` that applies the change to its `ConcurrentHashMap` in-memory rule store within milliseconds. No deployment, no downtime.

### 5. Bounded storage growth
Redis keys use `PEXPIRE` with TTL = window + 1s. MongoDB audit documents use a TTL index (30 days). Both ensure storage stays bounded under sustained load.

---

## Quick Start

### Prerequisites
- Docker Desktop
- Java 21
- Maven 3.9+

### 1. Start infrastructure
```bash
docker-compose up -d redis kafka zookeeper mongodb
```

### 2. Build all modules
```bash
mvn clean install -DskipTests
```

### 3. Start services (separate terminals)
```bash
# Terminal 1
cd config-service && mvn spring-boot:run

# Terminal 2
cd audit-consumer && mvn spring-boot:run

# Terminal 3
cd gateway-core && mvn spring-boot:run
```

---

## Demo

### Rate limiting in action
```bash
# First request — allowed, 99 remaining
curl -v -H "X-Api-Key: test-key" http://localhost:8080/actuator/health

# Response headers:
# X-RateLimit-Limit: 100
# X-RateLimit-Remaining: 99
# X-RateLimit-Reset: 1774017980
# {"status":"UP"}
```

### Hot-reload a stricter rule (no restart needed)
```bash
curl -X POST http://localhost:8081/admin/rules \
  -H "Content-Type: application/json" \
  -d '{"ruleId":"apikey:test-key","algorithm":"SLIDING_WINDOW","limitCount":5,"windowSeconds":60,"failOpen":true}'

# Fire 7 requests — first 5 allowed, 6th and 7th return 429
```

### Audit log in MongoDB
```bash
docker exec -it rate-limiter-mongodb-1 mongosh ratelimiter \
  --eval "db.audit_log.find({allowed: false}).limit(5).pretty()"

# Output:
# { clientKey: 'apikey:test-key', ruleId: 'apikey:test-key',
#   allowed: false, remainingTokens: 0,
#   requestPath: '/actuator/health', timestamp: ISODate('2026-03-20T14:52:55Z') }
```

### Prometheus metrics
```bash
curl http://localhost:8080/actuator/prometheus | grep ratelimit

# Output:
# ratelimit_decisions_total{algorithm="SLIDING_WINDOW",clientKey="apikey:test-key",result="allow",ruleId="default"} 101.0
# ratelimit_decisions_total{algorithm="SLIDING_WINDOW",clientKey="apikey:test-key",result="deny",ruleId="apikey:test-key"} 2.0
# ratelimit_decisions_total{algorithm="SLIDING_WINDOW",clientKey="apikey:test-key",result="allow",ruleId="apikey:test-key"} 5.0
```

---

## API Reference

### Gateway — rate-limited requests
Any HTTP request to port 8080 is intercepted. Client identity resolved in priority order:
1. `X-Api-Key` header → `apikey:{value}`
2. `X-Tenant-Id` + `X-User-Id` headers → `tenant:{tenantId}:{userId}`
3. `X-Forwarded-For` header → `ip:{first-ip}`
4. Remote address fallback → `ip:{remoteAddr}`

### Config service — manage rules live

| Method | Endpoint | Description |
|---|---|---|
| GET | `/admin/rules` | List all rules |
| GET | `/admin/rules/{ruleId}` | Get a specific rule |
| POST | `/admin/rules` | Create or update a rule |
| PUT | `/admin/rules/{ruleId}` | Update a rule |
| DELETE | `/admin/rules/{ruleId}` | Delete a rule |

### Rule schema
```json
{
  "ruleId": "apikey:partner-x",
  "algorithm": "TOKEN_BUCKET",
  "limitCount": 100,
  "windowSeconds": 60,
  "refillRatePerSecond": 10,
  "burstCapacity": 20,
  "failOpen": false
}
```

---

## Load Testing

```bash
# Install k6: https://k6.io/docs/getting-started/installation/
k6 run load-test/ramp.js
```

Ramps from 50 to 500 RPS over 3 minutes. Asserts p99 latency < 50ms and verifies 429s appear at the correct threshold.

---

## Tech Stack

| Layer | Technology |
|---|---|
| Language | Java 21 |
| Framework | Spring Boot 3.2 |
| Rate limit store | Redis 7 (Lua scripts via EVALSHA) |
| Async messaging | Apache Kafka |
| Audit persistence | MongoDB 7 |
| Metrics | Micrometer + Prometheus |
| Build | Maven 3.9 (multi-module) |
| Containerisation | Docker + Docker Compose |
| Load testing | k6 |

---

## Project Structure

```
rate-limiter/
├── common/                         # Shared DTOs and enums
│   └── src/main/java/
│       └── com/ratelimiter/common/
│           ├── dto/
│           │   ├── RateLimitRule.java
│           │   ├── RateLimitResult.java
│           │   ├── AuditEvent.java
│           │   └── ConfigChangeEvent.java
│           └── enums/
│               └── RateLimitAlgorithm.java
├── gateway-core/                   # Main rate limiting service
│   └── src/main/
│       ├── java/com/ratelimiter/gateway/
│       │   ├── filter/RateLimiterFilter.java
│       │   ├── service/
│       │   │   ├── ClientKeyResolver.java
│       │   │   ├── RateLimiterService.java
│       │   │   └── RuleConfigService.java
│       │   ├── kafka/
│       │   │   ├── ConfigChangeListener.java
│       │   │   └── KafkaConsumerConfig.java
│       │   └── redis/RedisScriptConfig.java
│       └── resources/scripts/
│           ├── sliding_window.lua
│           └── token_bucket.lua
├── config-service/                 # Admin API
│   └── src/main/java/com/ratelimiter/config/
│       ├── controller/RuleAdminController.java
│       ├── service/RuleConfigAdminService.java
│       ├── model/RuleDocument.java
│       └── repository/RuleRepository.java
├── audit-consumer/                 # Kafka → MongoDB writer
│   └── src/main/java/com/ratelimiter/audit/
│       ├── consumer/AuditEventConsumer.java
│       ├── model/AuditDocument.java
│       └── repository/AuditRepository.java
├── load-test/ramp.js
└── docker-compose.yml
```
