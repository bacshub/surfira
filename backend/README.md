# SURFIRA backend

Java backend for SURFIRA booking notifications. Design documents:

- [High-level design](https://claude.ai/artifact/HsKRdZLDDqn9fxcXGNkjMC)
- [Low-level design: email and WhatsApp notifications](https://claude.ai/artifact/QKhxh9GgKYukDMcgS6Q8AC)
- [Specification: booking notifications](https://claude.ai/artifact/AdZGVzbiuerYrPVmvXswKr)

## Modules

| Module | What it does | Status |
| --- | --- | --- |
| `notification-worker` | AWS Lambda that reads the `booking-notifications` SQS queue and sends booking emails (SES) and WhatsApp messages (Meta Cloud API) | Built |
| `booking-api` | `POST /bookings`: validates and saves a booking, queues its notifications | Not started |

## Requirements

- JDK 21 or newer (the Lambda runs on the Java 21 runtime)
- Maven, or the included Maven wrapper (`./mvnw`, or `mvnw.cmd` on Windows), which downloads Maven on first use
- Docker, only for the DynamoDB integration tests (they are skipped without it)

## Build and test

```sh
./mvnw verify
```

This compiles, runs the unit tests and the integration tests, and builds
`notification-worker/target/notification-worker-lambda.zip`, the file to upload to Lambda.

Test coverage (JaCoCo) is written to `notification-worker/target/site/jacoco/index.html`.

## How the worker behaves

- One SQS message = one notification: an email or a WhatsApp message to the customer, the staff
  inbox, or a staff WhatsApp number.
- A failed send is retried 3 times, after **5 s, 10 s and 20 s** (exponential backoff, using the
  message's SQS visibility timeout). If the 4th attempt also fails, or the error can never succeed
  (for example the number is not on WhatsApp), the notification is marked `FAILED` and an alert
  email goes to the staff inbox with the booking details and the error.
- If that alert email can't be sent, only the alert is retried, every 5 minutes
  (`surfira.worker.alert-retry-delay`). After 10 receives in total SQS moves the message to the
  dead-letter queue; moving it back to the main queue sends the alert again.
- A message the worker can't use (unreadable, with no notification record in the table, or with a
  record that can never be claimed, such as one without a status) is not deleted. It is delivered
  again every 30 seconds and reaches the dead-letter queue after 10 receives, about 5 minutes.
  Correct the message or the record before moving it back.
- Each notification is claimed with a conditional DynamoDB update before sending, so a duplicate
  SQS delivery of a notification that was already sent is skipped.
- In rare cases a customer or staff member can still get the same message twice: if SES or Meta
  accepts it but the reply is lost (for example a timeout), or the worker stops before it records
  the result. The retry then sends it again. Staff alerts can also arrive twice for the same reason.
- A notification on a channel that is switched off is recorded as `SKIPPED`, not `SENT`.
- Replies to the staff booking email go to the customer. If the customer's email address is
  malformed, they go to the staff address instead, so SES doesn't reject the whole email.

## Lambda settings

| Setting | Value |
| --- | --- |
| Runtime | Java 21 |
| Handler | `com.surfira.notification.handler.LambdaHandler::handleRequest` |
| Memory / timeout | 512 MB / 50 s |
| SnapStart | On (published versions) |
| SQS trigger | Batch size 1, **Report batch item failures** on |
| Queue | Visibility timeout 180 s; dead-letter queue after 10 receives |

With batch size 1 every message gets the full 50 s. The slowest possible message takes about 44 s:
six AWS calls (4 s each), two WhatsApp calls (5 s each, the second after a token refresh) and one
alert email (10 s). If you raise a time limit, keep that total below the Lambda timeout, and the
Lambda timeout below `surfira.worker.lease` (60 s), so that two runs never send the same message.

Environment variables:

| Variable | Example |
| --- | --- |
| `SURFIRA_STAFF_EMAIL` | The staff inbox: booking alerts and failure alerts go here, and customers' replies |
| `SURFIRA_EMAIL_FROM_ADDRESS` | `bookings@<domain>`, once the domain is verified in SES |
| `WHATSAPP_PHONE_NUMBER_ID` | Phone number ID of the sending number in Meta |
| `WHATSAPP_API_VERSION` | Current Graph API version, for example `v23.0` |

The staff email address is set only on the Lambda, never in Git. No queue address is needed: the
worker sets retry waits on the queue each message came from.

The worker refuses to start if one of these is missing or invalid, and the log says which one. The
email address is only needed while `surfira.email.enabled` is true, and the two WhatsApp values while
`surfira.whatsapp.enabled` is true, so email can go live first with `SURFIRA_WHATSAPP_ENABLED=false`
(WhatsApp messages are then recorded as `SKIPPED`). WhatsApp can't be on while email is off,
because staff are told about failed messages by email.

Every other setting is in `notification-worker/src/main/resources/application.yml` and can also be
overridden with an environment variable (for example `SURFIRA_WORKER_MAX_ATTEMPTS`).

The WhatsApp access token is read from the Secrets Manager secret `surfira/whatsapp/access-token`,
stored as a plain string.

IAM permissions for the worker role: `dynamodb:GetItem` and `dynamodb:UpdateItem` on the table;
`sqs:ReceiveMessage`, `sqs:DeleteMessage`, `sqs:GetQueueAttributes` and `sqs:ChangeMessageVisibility`
on the queue; `ses:SendEmail` on the SURFIRA identity and configuration set;
`secretsmanager:GetSecretValue` on the WhatsApp token secret.

## Local run without sending anything

With the `dev` profile, email and WhatsApp are switched off: every notification is only logged
and recorded as `SKIPPED`. Dev mode needs no environment variables.

```sh
SPRING_PROFILES_ACTIVE=dev
```

## Still to do before going live

- Buy and verify the domain in SES, then set `SURFIRA_EMAIL_FROM_ADDRESS`.
- Register a new WhatsApp sending number with the Cloud API, and get the two templates
  (`booking_received_customer`, `booking_alert_staff`) approved.
- Create the AWS resources (table, queue and dead-letter queue, Lambda, alarms) and the booking API.
