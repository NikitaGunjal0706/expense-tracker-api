# Expense Tracker API

![CI](https://github.com/NikitaGunjal0706/expense-tracker-api/actions/workflows/ci.yml/badge.svg)

A Spring Boot REST API for tracking personal expenses, with an AI assistant that answers questions about your spending.

> **Status: under active upgrade.** This README only lists what is implemented today. See the roadmap at the bottom for what is still in progress.

## What it does today

- **Accounts and login:** register/login with BCrypt-hashed passwords and signed JWT access tokens (1 hour)
- **Per-user data isolation:** the user comes from the token, every query filters on it, and someone else's expense looks like a plain 404
- **Idempotent creates:** send an `Idempotency-Key` header and a retried POST returns the original expense instead of creating a duplicate (enforced by a unique key in MySQL, safe under concurrent retries)
- **Login throttling:** 5 failed attempts per email within 15 minutes locks further attempts temporarily
- CRUD for expenses with Bean Validation and a consistent JSON error format
- Money stored as `DECIMAL(12,2)` / `BigDecimal` (no floating-point drift)
- Optimistic locking (`@Version`): editing a stale copy of an expense returns `409 Conflict` instead of silently overwriting
- Pagination (page size capped at 100) and SQL-side aggregation (`SUM`, `GROUP BY`) instead of loading every row into memory
- Database schema managed by Flyway migrations
- `/ask` endpoint: the AI sees only a small SQL-computed summary (totals + 20 most recent rows), never the whole table; user text is separated from instructions and sanitised
- Gemini API key sent in a request header with hard timeouts; raw errors are never returned to clients

## Tech stack

Java 17 · Spring Boot 4 · Spring Data JPA (Hibernate) · MySQL 8.4 · Flyway · JUnit 5 · Mockito · Docker

## Run it locally

You need: JDK 17+, Docker Desktop.

```bash
# 1. Create your local config (the .env file is git-ignored)
cp .env.example .env          # Windows: copy .env.example .env
#    ...then open .env and choose your own passwords

#    ...and set JWT_SECRET (instructions are inside .env.example)

# 2. Start MySQL (published on port 3307)
docker compose up -d

# 3. Run the tests
./mvnw test                   # Windows: mvnw.cmd test

# 4. Start the API on http://localhost:8080
./mvnw spring-boot:run        # Windows: mvnw.cmd spring-boot:run
```

## Testing

```bash
./mvnw test      # fast unit tests, no Docker needed
./mvnw verify    # unit tests + integration tests (needs Docker running)
```

The integration tests (`ExpenseApiIT`) start the real application and a real MySQL 8.4 in Docker (Testcontainers) and call it over HTTP. They check: no token gives 401, one user can never read/update/delete another user's expense, retried and simultaneous POSTs with the same `Idempotency-Key` create exactly one expense, simultaneous edits of the same version let exactly one win, SQL totals, and that list queries use the composite indexes (`EXPLAIN`).

## API

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/auth/register` | Create an account, returns a token (`409` if the email exists) |
| `POST` | `/api/auth/login` | Returns a token (`401` bad credentials, `429` too many attempts) |
| `POST` | `/api/expenses` | Create an expense (`201`; optional `Idempotency-Key` header, replays return `200`) |
| `GET` | `/api/expenses?category=&page=0&size=20` | Paged list, newest first; optional category filter |
| `GET` | `/api/expenses/{id}` | One expense (`404` if missing) |
| `PUT` | `/api/expenses/{id}` | Update; body must include the `version` you read (`409` if stale) |
| `DELETE` | `/api/expenses/{id}` | Delete (`204`, or `404` if missing) |
| `GET` | `/api/expenses/total` | Total of all expenses |
| `GET` | `/api/expenses/summary/categories` | Total and count per category |
| `POST` | `/api/expenses/ask` | Ask the AI about your spending: `{"question": "..."}` |

Everything under `/api/expenses` needs the header `Authorization: Bearer <token>`.

Example:

```json
POST /api/expenses
{ "title": "Lunch", "amount": 120.50, "category": "Food", "date": "2026-12-20" }
```

Errors always look like:

```json
{ "timestamp": "...", "status": 400, "error": "Bad Request", "message": "Validation failed",
  "fieldErrors": { "amount": "amount cannot be negative" } }
```

## Roadmap (not done yet)

- [x] User accounts, JWT login and strict per-user data isolation
- [x] Idempotency keys for safe retried POSTs
- [ ] Composite indexes: created; `EXPLAIN` before/after proof still to be recorded
- [ ] Integration tests against a real MySQL (isolation, concurrent retries)
- [ ] Structured JSON output from the AI, natural-language expense entry
- [ ] Web frontend and deployment
- [ ] Redis caching and load-test numbers
