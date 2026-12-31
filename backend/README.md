# SURFIRA backend

Java backend for SURFIRA booking notifications. Design documents:

- [High-level design](https://claude.ai/artifact/HsKRdZLDDqn9fxcXGNkjMC)
- [Low-level design: email and WhatsApp notifications](https://claude.ai/artifact/QKhxh9GgKYukDMcgS6Q8AC)
- [Specification: booking notifications](https://claude.ai/artifact/AdZGVzbiuerYrPVmvXswKr)

## Modules

| Module | What it does | Status |
| --- | --- | --- |
| `notification-worker` | AWS Lambda that reads the `booking-notifications` SQS queue and sends booking emails (SES) and WhatsApp messages (Meta Cloud API) | Built |
| `booking-api` | AWS Lambda behind `POST /bookings`: validates and saves a booking, queues its notifications | Built |

## Requirements

- JDK 21 or newer (the Lambda runs on the Java 21 runtime)
- Maven, or the included Maven wrapper (`./mvnw`, or `mvnw.cmd` on Windows), which downloads Maven on first use
- Docker, only for the DynamoDB integration tests (they are skipped without it)

## Build and test

```sh
./mvnw verify
```

This compiles, runs the unit tests and the integration tests, and builds
`notification-worker/target/notification-worker-lambda.zip` and `booking-api/target/booking-api-lambda.zip`,
the files that run on Lambda.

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

## Booking API

`POST /bookings` takes JSON with `requestId` (a UUID made by the form), `course`, `name`, `phone`, `email`,
`date` (`YYYY-MM-DD`) and `whatsappConsent`. It answers `201` with `bookingId`, `400` with a message per
field in `errors`, or `503` if the booking couldn't be saved or queued. Sending the same `requestId` and
date again never books twice. If the API can't be reached, the form falls back to WhatsApp.

The course list is in `BookingValidator.java` and must match `courses` in `src/data/site.js`.

## Deployment

`.github/workflows/backend.yml` tests every pull request. On `main` it also deploys `infra/backend.yaml`
(everything the backend needs in AWS, Mumbai region) as the stack `surfira-backend`.

One-time setup:

1. Create the SSM parameter `/surfira/staff-email` (type String) with the staff inbox.
2. Create the CloudFormation stack `surfira-github-deploy` from `infra/github-deploy.yaml`.
3. Set the GitHub repository variables `AWS_DEPLOY_ROLE_ARN` and `AWS_DEPLOY_BUCKET` from its outputs.
4. After the first deployment, add the three DKIM records from the `surfira-backend` outputs to the
   domain's DNS, and set `PUBLIC_BOOKING_API_URL` in Amplify to the `BookingApiUrl` output.

The website runs on Amplify at `www.surfira.co`. GoDaddy can't point the bare domain at Amplify, so
`surfira.co` is forwarded to `https://www.surfira.co` there.

To switch WhatsApp on, put the access token in the secret `surfira/whatsapp/access-token`, set the
repository variables `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_API_VERSION` and `WHATSAPP_ENABLED=true`, and
run the Backend workflow again. Then set `PUBLIC_WHATSAPP_ENABLED=true` in Amplify and redeploy the
website, so the booking form offers customers a WhatsApp message.
