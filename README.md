# Webhook Delivery Service

A Spring Boot service that accepts webhook requests, returns a job ID immediately, delivers JSON payloads asynchronously, and stores delivery status and attempt history in MongoDB.

## Architecture

- `WebhookController` validates requests, persists a queued delivery, and submits it to the worker.
- `WebhookWorker` sends HTTP POST requests using a bounded worker pool. Retries and rate-limit waits use a scheduler, so worker threads are not occupied during delays.
- `DeliveryStore` persists delivery documents in MongoDB. Each document includes an ordered `DeliveryAttempt` history with start/completion timestamps, response code/body, error, and status.
- `PerDestinationRateLimiter` maintains an independent token bucket per destination URL and removes idle buckets.
- Destination checks reject non-HTTP(S), credential-bearing, local, private, link-local, and otherwise non-public destinations. DNS is checked again for each attempt, and HTTP redirects are disabled.
- On startup, previously queued or in-progress jobs are marked failed because the in-memory work queue is not durable. Their delivery records and attempt history remain available.

## Requirements

- Java 17
- MongoDB 6.0 or later
- Maven (or the included Maven Wrapper)

For local development, start MongoDB with Docker:

```powershell
docker run --rm --name webhook-mongo -p 27017:27017 -v webhook-mongo-data:/data/db mongo:7
```

In another terminal, run the service from `Backend_Intern`:

```powershell
.\mvnw.cmd spring-boot:run
```

The default MongoDB connection is `mongodb://localhost:27017/webhook_delivery`; the service listens on port `8080`.

## Configuration

All settings may be supplied as environment variables:

| Environment variable | Default | Description |
|---|---:|---|
| `PORT` | `8080` | HTTP server port |
| `MONGODB_URI` | `mongodb://localhost:27017/webhook_delivery` | MongoDB connection string and database |
| `WEBHOOK_WORKER_CORE_POOL_SIZE` | `10` | Core delivery worker threads |
| `WEBHOOK_WORKER_MAX_POOL_SIZE` | `50` | Maximum delivery worker threads |
| `WEBHOOK_WORKER_QUEUE_CAPACITY` | `1000` | Bounded pending-work queue capacity |
| `WEBHOOK_RATE_LIMIT_TOKENS_PER_SECOND` | `10` | Refill rate for each destination |
| `WEBHOOK_RATE_LIMIT_BURST_CAPACITY` | `10` | Maximum burst for each destination |
| `WEBHOOK_RATE_LIMIT_BUCKET_IDLE_MS` | `600000` | Idle time before a destination bucket expires |
| `WEBHOOK_RATE_LIMIT_CLEANUP_INTERVAL_MS` | `60000` | Interval for removing expired buckets |
| `WEBHOOK_HTTP_CONNECT_TIMEOUT_MS` | `10000` | Downstream connection timeout |
| `WEBHOOK_HTTP_READ_TIMEOUT_MS` | `10000` | Downstream response timeout |

Use a secured MongoDB URI and credentials in deployed environments. The local Docker example above is for development only.

## Deployment

The service is deployed on Render at [https://web3task-backend-assignment.onrender.com](https://web3task-backend-assignment.onrender.com).
The API base URL is `https://web3task-backend-assignment.onrender.com/api/webhooks`.

## API

Base path: `/api/webhooks`

### Submit a delivery

`POST /api/webhooks/dispatch`

```json
{
  "destinationUrl": "https://example.com/webhook",
  "eventId": "order.created",
  "payload": {
    "orderId": "12345",
    "amount": 2499
  }
}
```

Accepted response (`202 Accepted`):

```json
{
  "jobId": "8e5e2b2c-8a38-4e40-bec5-2c9c6e3f2d23",
  "status": "queued"
}
```

Invalid input or unsafe destination URLs return `400 Bad Request`. If the worker queue or scheduler cannot accept the job, the service persists a failed record and returns `503 Service Unavailable`.

### Get delivery status and attempts

`GET /api/webhooks/{jobId}`

```json
{
  "jobId": "8e5e2b2c-8a38-4e40-bec5-2c9c6e3f2d23",
  "destinationUrl": "https://example.com/webhook",
  "eventId": "order.created",
  "payload": {
    "orderId": "12345",
    "amount": 2499
  },
  "status": "success",
  "attemptCount": 1,
  "responseCode": 200,
  "responseBody": "accepted",
  "error": null,
  "createdAt": "2026-11-27T13:30:00Z",
  "updatedAt": "2026-11-27T13:30:01Z",
  "attempts": [
    {
      "attemptNumber": 1,
      "status": "success",
      "startedAt": "2026-11-27T13:30:00Z",
      "completedAt": "2026-11-27T13:30:01Z",
      "responseCode": 200,
      "responseBody": "accepted",
      "errorMessage": null
    }
  ]
}
```

Returns `404 Not Found` when the job ID does not exist.

## Retry and rate-limit behavior

- Three retries after the initial attempt (up to four attempts total).
- Exponential delays of 2, 4, and 8 seconds.
- Retries HTTP `429`, HTTP `5xx`, and downstream connection/read failures. Other HTTP errors are terminal.
- A token bucket is maintained per destination URL, with a default rate of 10 requests/second and burst capacity of 10.
- Rate-limit and retry delays are scheduled without sleeping on delivery worker threads.

## Docker

Build the image from the repository root (the directory containing `Dockerfile`):

```powershell
docker build -t webhook-delivery .
```

For a local app-and-database setup:

```powershell
docker network create webhook-net
docker run -d --name webhook-mongo --network webhook-net -v webhook-mongo-data:/data/db mongo:7
docker run --rm --name webhook-api --network webhook-net -p 8080:8080 `
  -e MONGODB_URI=mongodb://webhook-mongo:27017/webhook_delivery webhook-delivery
```

Configure `MONGODB_URI` with the deployed database's secured connection string in production.

## Tests

Run the test suite from `Backend_Intern`:

```powershell
.\mvnw.cmd test
```

The tests cover HTTP success, `429`, `500`, timeout/retry exhaustion and backoff, per-destination concurrent rate limiting, fast acceptance with a slow downstream server, SSRF validation, and delivery/attempt persistence across an application restart.
