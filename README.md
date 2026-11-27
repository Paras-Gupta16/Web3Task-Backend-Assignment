# Backend Intern Webhook Service 🚀

A Spring Boot webhook dispatch service that accepts delivery requests, sends JSON payloads asynchronously to destination URLs, tracks delivery status, retries transient failures, and applies a per-destination rate limit.

## Features

- Dispatch webhooks asynchronously with an in-memory thread pool
- Return a unique job ID immediately after a request is accepted
- Track queued, retrying, success, and failed delivery states
- Retry HTTP `429` and `5xx` responses up to three attempts
- Retry network/resource access failures up to three attempts
- Apply a token-bucket rate limit of 10 requests per second with a burst of 10 per destination
- Enforce HTTP/HTTPS destination URL validation
- Use 10-second REST connect and read timeouts
- Record structured delivery logs for monitoring

## 🛠 Technology Stack

- Java 17
- Spring Boot 4.2.0
- Spring Web MVC
- Spring Async
- Maven Wrapper
- JUnit 5

## Project Structure

```text
src/
├── main/
│   ├── java/com/example/Backend_Intern/
│   │   ├── BackendInternApplication.java
│   │   ├── config/WebhookConfiguration.java
│   │   ├── controller/WebhookController.java
│   │   ├── model/
│   │   └── service/
│   └── resources/application.properties
└── test/
    └── java/com/example/Backend_Intern/
```

## Configuration

The application reads these settings:

| Setting | Environment variable | Default |
|---|---|---|
| HTTP server port | `PORT` | `8080` |
| Spring application name | `spring.application.name` | `Backend_Intern` |

Example:

```powershell
$env:PORT="8080"
.\mvnw.cmd spring-boot:run
```

## ▶Running the Application

### Windows

```powershell
.\mvnw.cmd spring-boot:run
```

### macOS/Linux

```bash
./mvnw spring-boot:run
```

The service starts at `http://localhost:8080` by default.

### Docker

The root-level `Dockerfile` uses Maven and Java 17 to build the application, then runs the packaged JAR in a Java 17 runtime image. Run these commands from the repository root (the directory containing `Dockerfile`):

```bash
docker build -t backend-intern .
docker run --rm -p 8080:8080 backend-intern
```

The application listens on port `8080` by default. To use a different port, set `PORT` in the container and publish that same port:

```bash
docker run --rm -e PORT=9090 -p 9090:9090 backend-intern
```

## API

Base path: `/api/webhooks`

### Dispatch a webhook

`POST /api/webhooks/dispatch`

Content-Type: `application/json`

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

Success response (`202 Accepted`):

```json
{
  "jobId": "8e5e2b2c-8a38-4e40-bec5-2c9c6e3f2d23",
  "status": "queued"
}
```

Validation error (`400 Bad Request`):

```json
{
  "error": "destinationUrl, eventId and payload are required"
}
```

Invalid destination response (`400 Bad Request`):

```json
{
  "error": "destinationUrl must be a valid HTTP or HTTPS URL"
}
```

### Get delivery status

`GET /api/webhooks/{jobId}`

Example:

```json
{
  "jobId": "8e5e2b2c-8a38-4e40-bec5-2c9c6e3f2d23",
  "destinationUrl": "https://example.com/webhook",
  "eventId": "order.created",
  "status": "success",
  "attemptCount": 1,
  "responseCode": 200,
  "responseBody": "accepted",
  "error": null,
  "createdAt": "2026-11-27T13:30:00Z",
  "updatedAt": "2026-11-27T13:30:01Z"
}
```

Unknown job response (`404 Not Found`):

```json
{
  "error": "Delivery job not found"
}
```

## Delivery Lifecycle

1. The controller validates the request and creates a unique UUID job ID.
2. The delivery record is stored with `queued` status.
3. An async worker sends a JSON POST to the destination URL.
4. The record is updated after every attempt.
5. Successful deliveries end with `success`.
6. Exhausted retries end with `failed`.
7. A non-retryable error is recorded without additional retries.

## Retry and Rate-Limit Behavior

- Maximum attempts: 3
- Retryable HTTP responses: `429` and all `5xx`
- Retry delays: 2 seconds after attempt 1, 4 seconds after attempt 2
- Rate limit: 10 tokens per second per destination URL
- Burst capacity: 10 requests per destination

## Testing

Run all tests:

```powershell
.\mvnw.cmd test
```
