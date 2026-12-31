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

## Running the backend

Open the command line in this **`backend/` folder** (`surfira/backend/`), not in the repository
root: the Maven wrapper (`mvnw`, `mvnw.cmd`) and the parent `pom.xml` are here. On Windows, open
the folder in File Explorer, type `cmd` in the address bar and press Enter, or:

```bat
cd C:\path\to\surfira\backend
```

Replace `C:\path\to\surfira` with where the repository is on your computer. The prompt then ends
in `\surfira\backend>`.

Commands are shown for Windows (Command Prompt or PowerShell) and macOS/Linux (bash). On Windows
type the `.\` before `mvnw.cmd`: many computers won't run a program from the current folder
without it. The first wrapper run downloads Maven, which needs internet access. If you have
several JDKs, point `JAVA_HOME` at a JDK 21 or newer first (`set JAVA_HOME=C:\Program
Files\Java\<jdk folder>` in Command Prompt).

### Build and test

```sh
.\mvnw.cmd verify      # Windows: Command Prompt or PowerShell
./mvnw verify          # macOS/Linux
```

This compiles, runs the unit tests and the integration tests, and builds
`notification-worker/target/notification-worker-lambda.zip` and `booking-api/target/booking-api-lambda.zip`,
the files that run on Lambda. Without Docker the DynamoDB integration tests are
skipped, not failed.

Test coverage (JaCoCo) is written to `notification-worker/target/site/jacoco/index.html`.

Other useful commands (`./mvnw` in place of `.\mvnw.cmd` on macOS/Linux):

| Command | What it does |
| --- | --- |
| `.\mvnw.cmd package -DskipTests` | Builds the Lambda zip without running tests |
| `.\mvnw.cmd test -pl notification-worker -Dtest=NotificationProcessorTest` | Runs one test class |
| `.\mvnw.cmd clean verify` | Deletes earlier build output first |

### Run locally

The worker has no web server and no queue listener of its own: in AWS, Lambda calls it with each
SQS message. Run locally, it starts, checks its settings, and exits, which shows whether a set of
settings is valid.

With the `dev` profile email and WhatsApp are switched off, so it needs no environment variables
and sends nothing:

```sh
.\mvnw.cmd -pl notification-worker spring-boot:run "-Dspring-boot.run.profiles=dev"  # Windows
./mvnw -pl notification-worker spring-boot:run -Dspring-boot.run.profiles=dev       # macOS/Linux
```

A good run ends with `Started NotificationWorkerApplication in … seconds`.

Without `dev`, it uses the production settings and refuses to start until the environment
variables below are set. The error names each missing one, for example:

```text
APPLICATION FAILED TO START
    Reason: surfira.email.from-address is not set: set SURFIRA_EMAIL_FROM_ADDRESS
    Reason: is not set: set SURFIRA_STAFF_EMAIL
```

To check production settings locally, set them first, then run the same command without the
profile:

```bat
set SURFIRA_STAFF_EMAIL=staff@example.com
set SURFIRA_EMAIL_FROM_ADDRESS=bookings@example.com
set SURFIRA_WHATSAPP_ENABLED=false
```

The block above is for Command Prompt; these last only until you close that window.

```sh
export SURFIRA_STAFF_EMAIL=staff@example.com                       # macOS/Linux
export SURFIRA_EMAIL_FROM_ADDRESS=bookings@example.com
export SURFIRA_WHATSAPP_ENABLED=false
```

```powershell
$env:SURFIRA_STAFF_EMAIL = "staff@example.com"                     # PowerShell
$env:SURFIRA_EMAIL_FROM_ADDRESS = "bookings@example.com"
$env:SURFIRA_WHATSAPP_ENABLED = "false"
```

Processing real messages needs the AWS resources (DynamoDB table, SQS queue, SES identity), so it
is only possible once they exist; see "Deployment".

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

To switch WhatsApp on, put the access token in the secret `surfira/whatsapp/access-token`, set the
repository variables `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_API_VERSION` and `WHATSAPP_ENABLED=true`, and
run the Backend workflow again.
