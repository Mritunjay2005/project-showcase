# AutoScale Notify — Architecture

> Stage 0 design document. Status: **awaiting owner review** (2026-12-23).
> No AWS resources have been created and no application code or Terraform exists yet.
> Implementation must follow the approval gates in `AGENTS.md` and
> `.opencode/skills/aws-terraform-engineering/SKILL.md`.

## 1. Purpose and scope

AutoScale Notify is a serverless AWS monitoring and alerting platform. It receives
infrastructure and cost events, normalizes them into a common alert model, enriches
them with AWS metadata (tags, EC2, Auto Scaling group details), classifies severity,
and delivers formatted notifications through independently configurable channels.

**Goals**

- Event-driven, at-least-once alert delivery built on managed AWS services.
- Low operating cost: target **USD 5 per month as a budget alert threshold** (not a
  hard spending cap) for the default configuration.
- Least-privilege IAM, no long-lived AWS keys, secrets outside code and Terraform
  variables, encrypted and versioned remote state.
- Independently configurable notification channels: SNS email, SNS SMS, Slack
  webhooks, Microsoft Teams Workflows webhooks.
- Reproducible Terraform with reusable modules and separate `dev`/`prod` roots.
- Testable Python 3.12 code with no network access in unit/contract tests.

**Non-goals**

- Exactly-once delivery. SQS and Lambda are at-least-once; duplicates are possible.
- Creating or managing monitored workload infrastructure (EC2, ASGs) by default.
- A web UI, API, ticketing integration, auto-remediation, or long-term event archive.
- Replacing AWS Budgets or Cost Anomaly Detection; this project ingests their alerts.
- A hard spending cap. AWS Budgets notifications do not stop spending; no budget
  actions are configured.

**Account-wide reality (important):** this is a single-account deployment.
EventBridge rules for AWS service events, AWS Budgets and Cost Anomaly Detection are
account/region-wide. If both `dev` and `prod` are deployed in the same account and
region, both receive the same account-level events and produce duplicate alerts.
Account-level cost controls (Budgets and Cost Anomaly Detection) are therefore
intended to be owned by **one** environment — recommended `prod` — while `dev` keeps
them disabled unless the owner explicitly enables them for testing and disables them
before production deployment. ASG/EC2/CloudTrail rules can be narrowed with optional
name-prefix filters or disabled per environment.

## 2. Fixed constraints

| Area | Decision |
| --- | --- |
| Runtime | Python 3.12 on AWS Lambda, `arm64` |
| Default region | `ap-south-1` (configurable; local AWS profile currently points at `us-east-1`, so every command must pass the region explicitly) |
| Account model | Single AWS account; `dev` and `prod` environments with separate state keys |
| IaC | Terraform `= 1.12.2`, AWS provider `= 6.75.0`, S3 backend with `use_lockfile = true` (no DynamoDB lock table) |
| Ingestion | EventBridge and SNS → SQS standard queues (+ DLQ) → Lambda |
| State | S3 bucket created by separate bootstrap root; SSE-S3, versioning, Block Public Access, TLS-only policy |
| Secrets | SSM Parameter Store `SecureString` placeholders managed by Terraform with `ignore_changes = [value]` |
| Optional paid features | SMS, DynamoDB idempotency, demo infrastructure: **disabled by default** |
| Excluded by default | EC2 instances, RDS, VPC/NAT, KMS customer-managed keys, CloudWatch dashboards, custom metrics, X-Ray, provisioned concurrency |

## 3. High-level architecture

See [`architecture-diagram.mmd`](architecture-diagram.mmd) for the diagram source.

```text
Infrastructure path
  EventBridge rules (default bus)                     ┌──► infra Lambda ──┐
  aws.autoscaling service events ──┐                  │                   │
  aws.autoscaling CloudTrail API ──┼─► infra SQS ─────┤                   │
  aws.ec2 state-change events ─────┘   (+ DLQ)        │                   │
                                                       ├──► alarms Lambda ─┤
  aws.cloudwatch alarm state ──────► alarms SQS ──────┤      (+ DLQ)      │
                                                       │                   ▼
Cost path                                              ├──► cost Lambda ──► dispatcher Lambda
  aws.ce "Anomaly Detected" ───────► cost SQS ────────┤      (+ DLQ)       │
  AWS Budgets ─► cost-budgets SNS ──► (SNS subscription, raw)               │
                                                                           ▼
  Alerts / ops alarms ◄── SNS topics ◄── dispatcher ─► NotificationRouter ─► providers
                                      (email/ops)       Slack / Teams / SMS (optional)
```

Per-event pipeline in the three processor Lambdas:

```text
SQS record (EventBridge envelope, SNS envelope, or Budgets JSON)
  └─► event_normalizer (pure, tolerant of extra fields, strict on required fields)
        └─► deduplication (optional DynamoDB claim; no-op when disabled)
              └─► tagging/enrichment (Tagging API, EC2, Auto Scaling; best effort)
                    └─► severity classification
                          └─► Alert model
                                └─► async invoke dispatcher Lambda (Alert JSON)
```

The dispatcher renders and delivers the alert:

```text
Alert JSON
  └─► NotificationRouter (enabled channels, minimum severity per channel)
        ├─► SNS email provider  ─► SNS topic alerts-email ─► confirmed email subscribers
        ├─► Slack provider      ─► HTTPS webhook (Block Kit)
        ├─► Teams provider      ─► HTTPS Workflows webhook (Adaptive Card envelope)
        └─► SNS SMS provider    ─► SNS Publish(PhoneNumber)   [disabled by default]
```

### Why a separate dispatcher Lambda

- Processing (parse, dedupe, enrich, classify) is independent from channel latency
  and third-party failures.
- The dispatcher can render one alert once and fan out to several channels.
- It is invoked asynchronously by the processors. Lambda retries an async invocation
  twice on error; after that, failures are visible through the dispatcher `Errors`
  alarm and structured logs. A replay DLQ for async invocations is intentionally not
  part of the default deployment (see Risks).

## 4. Components

### 4.1 Event sources and EventBridge rules

All rules use the default EventBridge bus. AWS service events are delivered on a
best-effort basis unless noted. CloudTrail API events require CloudTrail management
event logging in the region.

| Rule suffix | Pattern (summary) | Target | Default |
| --- | --- | --- | --- |
| `asg-instance-events` | `source: aws.autoscaling`; detail-type in launch/terminate successful/unsuccessful and launch/terminate lifecycle actions | infra queue | enabled |
| `asg-instance-refresh` | `source: aws.autoscaling`; detail-type in all 10 instance refresh event types | infra queue | enabled |
| `ec2-state-change` | `source: aws.ec2`; `detail-type: EC2 Instance State-change Notification`; `detail.state` in configured list (default `stopped`, `shutting-down`, `terminated`) | infra queue | enabled |
| `asg-api-calls` | `source: aws.autoscaling`; `detail-type: AWS API Call via CloudTrail`; `detail.eventSource: autoscaling.amazonaws.com`; `detail.eventName` in configured mutating-API allowlist | infra queue | enabled (`enable_cloudtrail_api_events`) |
| `alarm-state-change` | `source: aws.cloudwatch`; `detail-type: CloudWatch Alarm State Change`; `detail.alarmName` prefix matches configured workload-alarm prefixes (default `autoscale-notify-<env>-app-`) | alarms queue | enabled |
| `cost-anomaly` | `source: aws.ce`; `detail-type: Anomaly Detected` | cost queue | created when Cost Anomaly Detection is enabled |

Notes:

- EventBridge rules deliver to SQS with a queue policy that allows
  `events.amazonaws.com` only from the specific rule ARN (`aws:SourceArn`) and
  account (`aws:SourceAccount`).
- The EC2 and ASG rules are account/region-wide unless name prefixes are configured.
  The CloudWatch alarm rule defaults to the project's workload-alarm prefix
  (`autoscale-notify-<env>-app-`) to avoid ingesting every alarm in the account.
  Ops alarms use a separate prefix (`autoscale-notify-<env>-ops-`) and notify
  `ops-alerts` directly; they are intentionally excluded from the alarm-ingestion
  rule so ops failures are not routed back through the alert pipeline (no
  duplication, and an `alarms` Lambda failure cannot block its own ops alarm).
  Workload health alarms, when enabled, must use the app prefix to be ingested.
- CloudTrail API event names use an allowlist of mutating calls (for example
  `SetDesiredCapacity`, `ExecutePolicy`, `UpdateAutoScalingGroup`,
  `StartInstanceRefresh`, `RollbackInstanceRefresh`, `CancelInstanceRefresh`,
  `CompleteLifecycleAction`, `AttachInstances`, `DetachInstances`, `EnterStandby`,
  `ExitStandby`, `TerminateInstanceInAutoScalingGroup`, `PutScalingPolicy`,
  `DeleteScalingPolicy`, `SuspendProcesses`, `ResumeProcesses`). The list is
  configurable; read-only `Describe*` calls are excluded to avoid noise.
- See [`event-schemas.md`](event-schemas.md) for source documentation and field
  inventories. That file is finalized with fixtures in Stage 1.

### 4.2 SQS queues and DLQ behavior

| Queue | Purpose | Retention | Visibility timeout | DLQ |
| --- | --- | --- | --- | --- |
| `autoscale-notify-<env>-infra` | ASG/EC2/CloudTrail events | 4 days | 180 s | `-infra-dlq` |
| `autoscale-notify-<env>-alarms` | CloudWatch alarm state changes | 4 days | 180 s | `-alarms-dlq` |
| `autoscale-notify-<env>-cost` | Budgets and Cost Anomaly Detection events | 4 days | 180 s | `-cost-dlq` |

- Standard queues, SSE-SQS, `maxReceiveCount = 5` (configurable), DLQ retention
  14 days.
- Visibility timeout is at least 6× the processor Lambda timeout (30 s × 6 = 180 s).
- Event source mappings use `ReportBatchItemFailures` so only transient failures are
  retried. Permanent failures (malformed/unrecognized events, validation errors) are
  logged and acknowledged so they cannot poison the queue.
- SNS → SQS subscription on `cost-budgets` uses raw message delivery so the budget
  JSON reaches the cost normalizer without an SNS envelope. The normalizer still
  accepts an SNS envelope as a defensive fallback.

### 4.3 Handlers (Lambda)

All functions: Python 3.12, `arm64`, 256 MB memory. Processors have a 30 s timeout;
the dispatcher has a 20 s timeout. No reserved/provisioned concurrency. Each function
has its own execution role and log group with 14-day retention (configurable).

| Function | Trigger | Responsibility |
| --- | --- | --- |
| `infrastructure` | infra SQS mapping | Normalize ASG/EC2/CloudTrail events; dedupe; enrich; classify; invoke dispatcher |
| `cost` | cost SQS mapping | Normalize AWS Budgets SNS notifications and Cost Anomaly Detection EventBridge events; dedupe; classify; invoke dispatcher |
| `alarms` | alarms SQS mapping | Normalize CloudWatch alarm state-change events; dedupe; classify; invoke dispatcher |
| `dispatcher` | async Lambda invoke (payload = Alert JSON) | Route alert to enabled channels; render templates/messages; deliver with bounded retries; isolate channel failures |

Handlers stay thin: parsing/orchestration only. Business logic lives in `services/`,
channel formatting/transport in `providers/`, data shapes in `models/`.

### 4.4 Services

- `services/event_normalizer.py` — pure functions converting raw EventBridge, SNS,
  and Budgets payloads into typed normalized event models. Tolerant of extra fields,
  strict on required fields; missing optional values stay `None` (never fabricated).
- `services/tagging.py` — best-effort enrichment through Resource Groups Tagging API
  (`tag:GetResources`), EC2 (`ec2:DescribeInstances`), and Auto Scaling
  (`autoscaling:DescribeAutoScalingGroups`). Client calls are injectable and cached
  per invocation. AccessDenied/throttling/timeouts degrade gracefully: the alert is
  still sent with `enrichment_status = "degraded"` and empty/partial metadata.
- `services/deduplication.py` — deterministic dedupe-key derivation per event type
  and an injectable dedupe store. When DynamoDB is disabled, a no-op implementation
  allows all events (documented at-least-once duplicates). When enabled, a
  conditional `PutItem` with TTL claims the key; the claim is released if processing
  fails so SQS retries can deliver the alert.
- `services/notification_router.py` — selects channels from configuration and
  per-channel minimum severity, renders content, invokes providers, and aggregates
  outcomes. Channel failures are isolated; no secrets or message bodies are logged.
- `services/pipeline.py` — shared orchestration for processors: normalizer →
  dedupe → enrichment → classifier → alert model → dispatcher invoke. (Small helper
  added to avoid duplicating handler flow; documented in the implementation plan.)

### 4.5 Providers

| Provider | Transport | Default state | Key rules |
| --- | --- | --- | --- |
| `providers/sns_email.py` | `sns:Publish` to `alerts-email` topic | enabled | Subject = alert title/summary, max 100 chars, no line breaks/control characters; body is plain text. SNS email is text-based, so the HTML template is converted to readable plain text by a small stdlib HTML parser before publishing. |
| `providers/slack.py` | HTTPS POST webhook | disabled | Block Kit JSON with top-level `text` fallback; URL from SSM SecureString; host allowlist (default exact `hooks.slack.com`); success requires HTTP 200 and body `ok`. |
| `providers/teams.py` | HTTPS POST Workflows webhook | disabled | Adaptive Card wrapped in `{"type":"message","attachments":[{"contentType":"application/vnd.microsoft.card.adaptive","contentUrl":null,"content":{...}}]}`; URL from SSM SecureString; allowlisted host suffixes; accept 2xx (documented Workflows response, verified in Stage 1/2); `Action.Submit` is not used because Workflows webhooks do not support it. |
| `providers/sns_sms.py` | `sns:Publish(PhoneNumber=...)` | disabled | CRITICAL only by default; E.164 validation; recipients from SSM SecureString; message <= 160 characters with safe truncation; `SMSType=Transactional`; no phone numbers in logs. |

Common HTTP transport in `providers/base.py` uses only the Python standard library
`urllib.request` (no `requests` dependency). Outbound webhook URLs must be HTTPS,
must match the host allowlist, and use bounded timeouts. Retries are bounded (max 3
attempts) with jittered exponential backoff; `429` respects `Retry-After`; `5xx`,
timeouts and connection errors are retried; other `4xx` responses are permanent
failures and are not retried. Secrets are redacted from logs and exception messages.

**Templates**

`templates/infrastructure.html`, `templates/cost.html`, and `templates/alarm.html`
are Jinja2 templates with autoescaping enabled. They are the single source of truth
for the alert layout. Because SNS email sends plain text, `providers/sns_email.py`
renders the chosen HTML template and converts it to plain text; Slack and Teams
render structured JSON from the alert model (not from HTML). HTML is never sent to
SNS email, so users do not see raw markup.

**SMS activation prerequisites (not enabled by default)**

- AWS account must exit the SNS SMS sandbox for unverified destinations, or only
  send to verified numbers while in the sandbox.
- SMS to India requires a registered alphabetic sender ID plus TRAI Entity ID (PE ID)
  and Template ID attributes; sender ID support and origination requirements vary by
  destination country. See `docs/event-schemas.md` and AWS End User Messaging SMS
  documentation. Enabling SMS requires explicit owner approval, a cost review, and a
  region where SNS SMS is supported.

### 4.6 Notification channels and routing defaults

Defaults are provided through environment variables on the dispatcher; channels can
be enabled or disabled independently without code changes.

| Channel | Enabled by default | Minimum severity (default) | Notes |
| --- | --- | --- | --- |
| Email (`alerts-email`) | yes | `WARNING` (configurable to `INFO`) | Recipients supplied by owner at deploy time; SNS email subscriptions must be confirmed. |
| Slack | no | `WARNING` | Webhook URL set by operator in SSM. |
| Teams | no | `WARNING` | Workflows webhook URL set by operator in SSM. |
| SMS | no | `CRITICAL` | Requires approval and SMS prerequisites; excluded from USD 5 estimate. |

An alert is delivered to every enabled channel whose minimum severity is less than or
equal to the alert severity. Ops alarms notify the separate `ops-alerts` SNS topic
(not through the dispatcher), so platform failures are not blocked by dispatcher
failures.

**Partial dispatch failures:** each provider retries transient failures in-process.
If all enabled channels fail, the dispatcher raises (async retry, then alarm/log).
If only some channels fail, the dispatcher logs the failed channel and alert ID
without retrying the whole alert, avoiding duplicate deliveries to channels that
already succeeded. This trade-off is documented in Risks.

### 4.7 Alert model

The `models/alerts.py` model (conceptual fields; finalized in Stage 1):

| Field | Description |
| --- | --- |
| `schema_version` | Alert schema version, initially `"1.0"` |
| `alert_id` | Stable ID for this alert instance (UUID or deterministic hash) |
| `dedupe_key` | Deterministic key derived from source event identity/content |
| `event_type` | Normalized event type identifier |
| `source` | Originating AWS source (`aws.autoscaling`, `aws.ec2`, `aws.cloudwatch`, `aws.ce`, `aws.budgets`) |
| `severity` | `CRITICAL`, `WARNING`, or `INFO` |
| `title` | Short human-readable title |
| `summary` | One-line summary with key facts only |
| `occurred_at` | Event timestamp from the source (UTC) |
| `account_id`, `region` | Account and region from the event envelope |
| `resource` | Optional resource identity: ARN, ID, name, type |
| `details` | Event-specific fields (typed per event; no invented values) |
| `tags` | Resource tags from enrichment (may be empty) |
| `enrichment_status` | `ok`, `partial`, `degraded`, or `skipped` |
| `links` | Optional AWS console link(s) when safe to construct |

Never log or publish full raw events, webhook URLs, tokens, phone numbers, email
addresses, or message bodies. Logs are structured JSON through `utils/logger.py`
with defense-in-depth redaction.

## 5. Event coverage and severity

Full field-level documentation and source links live in
[`event-schemas.md`](event-schemas.md). The initial classification table:

| Source event | Severity |
| --- | --- |
| ASG `EC2 Instance Launch Successful`, `Terminate Successful` | `INFO` |
| ASG `EC2 Instance Launch Unsuccessful`, `Terminate Unsuccessful` | `WARNING` |
| ASG `EC2 Instance-launch Lifecycle Action`, `EC2 Instance-terminate Lifecycle Action` | `INFO` |
| Instance refresh `Started`, `Checkpoint Reached`, `Succeeded`, `Started Baking` | `INFO` |
| Instance refresh `Cancelled`, `Rollback Started`, `Rollback Succeeded` | `WARNING` |
| Instance refresh `Failed`, `Rollback Failed` | `CRITICAL` |
| EC2 state change `stopped` | `WARNING` |
| EC2 state change `shutting-down`, `terminated` (and other configured states) | `INFO` |
| Auto Scaling API call via CloudTrail (allowlisted mutating calls) | `INFO` |
| CloudWatch alarm state `ALARM` | `CRITICAL` |
| CloudWatch alarm state `INSUFFICIENT_DATA` | `WARNING` |
| CloudWatch alarm state `OK` (recovery) | `INFO` |
| Budget threshold `ACTUAL` ≥ 100% | `CRITICAL` |
| Budget threshold `ACTUAL` ≥ 80% and < 100% | `WARNING` |
| Budget threshold `ACTUAL` < 80% | `INFO` |
| Budget threshold `FORECASTED` ≥ 80% (including 100%) | `WARNING` |
| Budget threshold `FORECASTED` < 80% | `INFO` |
| Cost Anomaly `Anomaly Detected`, total impact ≥ USD 10 | `CRITICAL` |
| Cost Anomaly `Anomaly Detected`, total impact < USD 10 or impact not reported | `WARNING` |

Unknown event types and malformed payloads are dropped with a structured log
(including a safe error code but not raw sensitive content). They are not retried.

## 6. Cost event paths (critical details)

### 6.1 AWS Budgets

- AWS Budgets does **not** emit a budget-threshold event to EventBridge. The budget
  notification is published to an SNS topic; the `cost-budgets` topic policy allows
  `budgets.amazonaws.com` with `aws:SourceAccount` and a source ARN condition
  (`arn:aws:budgets::<account>:*`).
- The topic has an SQS subscription to the cost queue with raw message delivery. SQS
  subscriptions are confirmed automatically; no operator click is needed for the
  SQS path. Email subscriptions to `alerts-email`/`ops-alerts` still require
  recipient confirmation.
- Budget: monthly cost budget, limit variable (default USD 5), notifications at
  `50%`, `80%`, `100%` of the limit for both `ACTUAL` and `FORECASTED` (six
  notifications), all targeting `cost-budgets`. Comparison operator
  `GREATER_THAN`.
- Per AWS Budgets pricing (retrieved 2026-12-23), budget monitoring and notifications
  are free of charge; only action-enabled budgets incur charges, and no budget
  actions are configured.
- Budgets data updates up to three times per day, typically 8–12 hours after the
  previous update; notifications can be delayed. Threshold values and
  `actualSpend`/`forecastedSpend` are shown only when present in the notification.
  Missing fields are rendered as "not reported", never fabricated.
- Exact budgets SNS notification JSON field names are to be verified during an
  approved live test and fixed into contract fixtures in Stage 1/2 (open item).

### 6.2 Cost Anomaly Detection (CAD)

- CAD EventBridge events (`source: aws.ce`, `detail-type: Anomaly Detected`) are
  emitted only for **immediate** alert subscriptions (`frequency = IMMEDIATE`).
- An immediate subscription requires an SNS subscriber. Design:
  - `aws_ce_anomaly_subscription` (IMMEDIATE) with an SNS subscriber pointing to
    `cost-anomaly-anchor` SNS topic (policy allows `costalerts.amazonaws.com` with
    source account conditions).
  - The anchor topic has **no subscriptions**. Its only role is to satisfy the CAD
    immediate-alert requirement while EventBridge delivers the richer event to the
    cost queue.
  - If live verification shows that the SNS anchor receives notifications but
    EventBridge does not, the fallback is an SQS subscription on the anchor topic
    (which requires removing the EventBridge rule or deduplicating on `anomalyId`).
    This is an explicit verification step, not assumed.
- Monitor strategy is open because new accounts may already have a default AWS
  Services monitor and daily email subscription from AWS. The Terraform module
  accepts an existing monitor ARN (adopt) or creates a configured monitor; the
  owner choice is recorded in the decisions/risks log after a read-only preflight.
- CAD requires Cost Explorer to be enabled. No Cost Explorer API calls are made by
  this project. CAD is free of separate AWS charges per the AWS CAD FAQ (no
  additional cost); it runs roughly three times a day, relies on Cost Explorer data
  delayed up to 24 hours, can take up to 24 hours after usage to detect an anomaly,
  needs 24 hours after monitor creation, and needs 10 days of historical data for a
  new service. It is not a real-time control.
- The default anomaly subscription threshold is configurable; planned default is
  total impact **greater than USD 1** (`ANOMALY_TOTAL_IMPACT_ABSOLUTE`). This is
  independent of the USD 5 budget.

## 7. Security and IAM design

### 7.1 Principles

- No `AdministratorAccess` managed policy, no wildcard actions except where an AWS
  API does not support resource-level permissions, and no wildcard resources unless
  unavoidable; every exception is commented in Terraform and documented below.
- Separate IAM role per Lambda function, scoped to its log group and only the AWS
  actions it needs.
- No long-lived AWS access keys in GitHub. CI/CD uses GitHub OIDC with separate
  `dev` and `prod` roles, scoped trust policies, and the `prod` GitHub Environment
  requiring reviewer approval.
- Secrets never in git, tfvars, GitHub secrets, logs, or Terraform state values:
  Slack/Teams webhook URLs and SMS recipients live in SSM `SecureString` (encrypted
  with the AWS-managed `alias/aws/ssm` key). Terraform creates placeholder values
  and ignores later value changes. Operators set real values out-of-band with
  `aws ssm put-parameter --overwrite`.
- No customer-managed KMS keys: a CMK costs USD 1/month and would consume 20% of the
  cost target. SQS uses SSE-SQS, S3 uses SSE-S3, DynamoDB uses AWS-owned encryption,
  SSM uses the AWS-managed key. (Budgets' SNS topic must not be encrypted with a CMK
  without extra KMS permissions; plain SNS topic is used for that reason.)
- Email addresses for SNS subscriptions are supplied as sensitive Terraform
  variables (or added out-of-band) and are never committed; they may appear in the
  encrypted private S3 state, which is acceptable and documented. Logs must never
  include email addresses.

### 7.2 Lambda execution role permissions (target)

| Function | Actions | Resources / conditions |
| --- | --- | --- |
| infra, alarms, cost | `sqs:ReceiveMessage`, `sqs:DeleteMessage`, `sqs:GetQueueAttributes`, `sqs:ChangeMessageVisibility` (only on own queue) | Own queue ARN |
| infra, alarms, cost | `lambda:InvokeFunction` (`Event`) | Dispatcher function ARN |
| infra | `tag:GetResources`, `ec2:DescribeInstances`, `autoscaling:DescribeAutoScalingGroups` | Resource `*` (APIs do not support resource-level scoping for these calls); condition `aws:RequestedRegion = <region>`; comment explains the unavoidable wildcard |
| infra, alarms, cost (when DynamoDB enabled) | `dynamodb:PutItem`, `dynamodb:DeleteItem`, `dynamodb:GetItem` | Idempotency table ARN only |
| infra, alarms, cost | `logs:CreateLogStream`, `logs:PutLogEvents` | Own log group ARN (`:*` stream suffix) |
| dispatcher | `sns:Publish` | `alerts-email` topic ARN |
| dispatcher | `ssm:GetParameter` (decrypt) | Exactly the Slack/Teams/SMS parameter ARNs |
| dispatcher | `logs:CreateLogStream`, `logs:PutLogEvents` | Own log group ARN (`:*`) |
| dispatcher (only when SMS enabled) | `sns:Publish` for direct SMS | Direct SMS publish does not support a phone-number ARN resource; policy uses `Resource: "*"` with a comment and is attached only when SMS is enabled |
| dispatcher (when DynamoDB enabled) | DynamoDB actions for dedupe if dispatch-level dedupe is used | Idempotency table ARN; final scope in Stage 4 |

No Lambda role gets S3 state access, SSM parameter creation, IAM permissions, or
CloudWatch alarm administration. CloudWatch Logs permissions are scoped to each
function's own log group. KMS permissions are not required for SSE-SQS/SSE-S3/SSM
AWS-managed keys in the function's case (SSM decrypt uses the service-managed key
through the SSM API; adjust only if an AWS policy check requires explicit KMS).

### 7.3 Resource policies and trust

- **SQS queue policies**: allow the specific EventBridge rule ARN to send messages
  (`events.amazonaws.com` with `aws:SourceArn` = rule ARN and `aws:SourceAccount`);
  allow `sns.amazonaws.com` to send only for the `cost-budgets` topic subscription
  with `aws:SourceArn` = topic ARN. Deny non-TLS requests.
- **SNS topic policies**:
  - `alerts-email`: publisher = dispatcher role only; subscribers = email endpoints
    managed by Terraform/operator. No public `*` publish.
  - `ops-alerts`: publisher = CloudWatch alarms service via alarm actions
    (`cloudwatch.amazonaws.com` with source account/ARN conditions) and operator
    management; subscribers = ops email endpoints.
  - `cost-budgets`: publisher = `budgets.amazonaws.com` restricted to account and
    source ARN; no KMS encryption.
  - `cost-anomaly-anchor`: publisher = `costalerts.amazonaws.com` restricted to
    account; no subscriptions in the default design.
- **Lambda resource policy**: only the processors' roles may invoke the dispatcher
  asynchronously (configured via Lambda permission with `aws:SourceArn` for each
  processor function).
- **EventBridge target role**: none needed for SQS targets; queue policies grant
  EventBridge access.

### 7.4 Webhook security

- Only HTTPS URLs; reject userinfo, fragments, non-443 ports, and hosts outside the
  allowlist. Slack default allowlist: `hooks.slack.com`. Teams default suffixes:
  configurable; validate against the actual Workflows URL domain at deployment and
  tighten before production. Host matching is exact or dot-boundary suffix matching
  (never simple substring matching).
- SSM parameter values are read lazily in the dispatcher and cached briefly; values
  are not placed in environment variables, logs, error messages, or CloudWatch
  metrics.
- Retries respect rate limiting (`Retry-After`) to avoid spamming Slack/Teams;
  Teams Workflows rate limits apply.

### 7.5 Logging and audit

- Structured JSON logs via `utils/logger.py`; fields include timestamp, level,
  event, request/message ID (where safe), event type, severity, channel names,
  status codes, durations, and error codes. No raw event bodies, tags containing
  secrets, webhook URLs, phone numbers, email addresses, or message bodies.
- CloudTrail management event history (if enabled in the account) provides audit of
  AWS API calls. This project does not create a CloudTrail trail or an S3 log bucket
  by default because that adds S3/storage cost and attack surface; this can be
  revisited if account policy requires it.

## 8. Terraform design

### 8.1 Repository layout

```text
src/autoscale_notify/
  handlers/      infrastructure.py, cost.py, alarms.py, dispatcher.py
  services/      event_normalizer.py, tagging.py, deduplication.py,
                 notification_router.py, pipeline.py (small shared helper)
  providers/     base.py, sns_email.py, sns_sms.py, slack.py, teams.py
  templates/     infrastructure.html, cost.html, alarm.html
  models/        events.py, alerts.py
  utils/         config.py, logger.py, errors.py
tests/           unit/, contract/, integration/ (opt-in), fixtures/, conftest.py
terraform/
  modules/       lambda, eventbridge, sqs, sns, iam, cloudwatch, budgets,
                 cost-anomaly, dynamodb, secrets
  environments/  dev/, prod/
  bootstrap/     S3 state bucket (+ optional GitHub OIDC roles)
scripts/         build_lambda.py, check_prerequisites.py, deploy.py,
                 verify_deployment.py, destroy.py
docs/            architecture, architecture-diagram, event-schemas, cost-estimation,
                 implementation-plan
.opencode/skills/aws-terraform-engineering/SKILL.md
.github/workflows/  ci.yml, terraform-check.yml, security-scan.yml, deploy.yml
```

### 8.2 Terraform modules and responsibilities

| Module | Responsibility |
| --- | --- |
| `lambda` | IAM-independent Lambda function resources, env vars, async invoke config, SQS event source mappings with partial batch response; takes role ARNs, zip path, queue/DLQ ARNs |
| `eventbridge` | Default-bus rules, targets, optional name-prefix filters, target retry/dead-letter settings (main queue DLQ handles failures) |
| `sqs` | 3 main queues, 3 DLQs, redrive policy, SSE-SQS, queue policies for EventBridge/SNS |
| `sns` | 4 topics, topic policies, email subscriptions, SNS→SQS raw subscription for cost budgets, outputs |
| `iam` | 4 Lambda execution roles and least-privilege inline policies (per-handler) |
| `cloudwatch` | 4 log groups with retention, 7 default ops alarms, optional workload health alarms (off by default) |
| `budgets` | Monthly USD 5 cost budget, 50/80/100% ACTUAL+FORECASTED notifications to cost-budgets |
| `cost-anomaly` | CAD monitor (adopt existing or create) + IMMEDIATE subscription to anchor SNS topic |
| `dynamodb` | Optional idempotency table (on-demand, TTL, SSE), disabled by default |
| `secrets` | SSM SecureString placeholder parameters with `ignore_changes = [value]` |

Every module has `main.tf`, `variables.tf`, `outputs.tf`, `README.md`; all variables
have types/descriptions, secrets marked `sensitive = true`, and enums/ranges validated
where practical.

### 8.3 State backend

- Bootstrap root creates one S3 bucket per account:
  `autoscale-notify-tfstate-<account-id>` (name configurable).
- Bucket: versioning enabled, SSE-S3 (`AES256`), Block Public Access enabled (all
  four settings), bucket owner enforced, TLS-only bucket policy, lifecycle rule to
  expire noncurrent versions after 90 days.
- Environment roots use partial S3 backend configuration (`backend "s3" {}`) with
  a gitignored `backend.hcl` (provided as `backend.hcl.example`). State keys:
  - `autoscale-notify/dev/terraform.tfstate`
  - `autoscale-notify/prod/terraform.tfstate`
- Native S3 locking: `use_lockfile = true` (Terraform ≥ 1.10; pinned 1.12.2). No
  DynamoDB lock table is created.
- Bootstrap itself uses a local state file (`bootstrap.tfstate`) kept out of git;
  it is the one state file not in S3 because it creates the bucket. It must be
  stored securely by the owner.
- Provider `default_tags` on all taggable resources: `Project = "autoscale-notify"`,
  `Environment = <env>`, `ManagedBy = "Terraform"`.

### 8.4 Environment roots

- `terraform/environments/dev` and `prod` instantiate the same modules with separate
  variables: region, prefix, processor/dispatcher settings, alarm counts, recipients,
  feature flags.
- Account-level cost controls: prod defaults `enable_budget = true` and
  `enable_cost_anomaly_detection = true`; dev defaults both `false` to avoid
  duplicate account-wide alerts. Either can be enabled deliberately in dev for
  testing, with the duplicate-alert risk documented.
- Required owner-supplied values (no real values committed): alert and ops email
  addresses (sensitive), optional existing CAD monitor ARN, optional ASG/alarm name
  prefixes, channel enable flags. Example files contain placeholders only.

### 8.5 AWS resource inventory (default, per environment unless noted)

| Category | Resources | Count / notes | Default cost impact |
| --- | --- | --- | --- |
| Lambda | `infra`, `cost`, `alarms`, `dispatcher` functions | 4, arm64, 256 MB | pennies |
| CloudWatch Logs | `/aws/lambda/...` log groups | 4, 14-day retention | ~$0.10/mo at assumed volume |
| SQS | 3 main queues + 3 DLQs | 6 standard queues, SSE-SQS | ≤$0.40/mo |
| SNS | `alerts-email`, `ops-alerts`, `cost-budgets`, `cost-anomaly-anchor` | 4 topics + subscriptions | ~$0.10/mo |
| EventBridge | default-bus rules listed in §4.1 | 5 default + 1 when CAD enabled | $0.00 assumed for AWS service events |
| CloudWatch alarms | 3 DLQ-not-empty + 4 Lambda-error alarms | 7 standard alarms | $0.70/mo |
| IAM | 4 Lambda execution roles | 4 | free |
| SSM | Slack, Teams, SMS parameter placeholders | 3 SecureString standard params | free |
| DynamoDB | idempotency table | optional, disabled | ~$0.01/mo if enabled |
| Budgets | monthly USD 5 budget, 6 notifications | account-level, prod-owned; dev off | free (monitoring/notifications) |
| Cost Anomaly Detection | monitor (or adopted existing) + IMMEDIATE subscription | account-level, prod-owned; dev off | free of separate charge |
| Bootstrap (account-level) | S3 state bucket; optional OIDC provider + 2 deploy roles | 1 bucket + optional IAM | <$0.01/mo |
| **Excluded** | EC2, RDS, VPC/NAT, KMS CMK, CloudTrail trail/S3 logs, dashboards, custom metrics, X-Ray, SES, API Gateway, provisioned concurrency | none created | $0 |

The cost calculation, assumptions, and full-featured scenario are in
[`cost-estimation.md`](cost-estimation.md).

## 9. Observability and operations

- **Default ops alarms** (7): SQS DLQ `ApproximateNumberOfMessagesVisible >= 1` for
  each of the three DLQs, and Lambda `Errors >= 1` for each of the four functions
  (5-minute periods, 1 evaluation period; configurable). Alarm names use the
  `autoscale-notify-<env>-ops-` prefix and alarm actions publish to the
  `ops-alerts` SNS topic. They are excluded from the `alarm-state-change` rule
  (which matches only the `-app-` prefix) to avoid duplicate delivery and feedback
  through the alert pipeline.
- **No custom metrics/dashboards** by default to avoid metric charges. Built-in
  CloudWatch metrics (Lambda, SQS, SNS, EventBridge) are used.
- **Logs**: 14-day retention default, JSON structured logs. Log level configurable.
- **Verification**: `scripts/verify_deployment.py` performs read-only checks
  (resources exist, retention/encryption/policies, DLQs empty, subscriptions
  confirmed, alarms and budget/CAD configuration). It does not send notifications.
- **Notification testing**: unit/contract tests use fake transports and Moto. Real
  external notification tests (email/Slack/Teams/SMS) require explicit owner
  approval and the approval checklist.

## 10. Deployment lifecycle (summary)

1. **Preflight (read-only):** verify account with `aws sts get-caller-identity`,
   explicit region `ap-south-1`, tool versions, required permissions, CloudTrail and
   Cost Explorer status, existing CAD monitors, recipients/webhooks availability.
2. **Bootstrap backend:** review plan, obtain approval, apply bootstrap root
   (creates S3 bucket; optional OIDC provider/roles), verify bucket controls.
3. **Build and validate:** `uv sync --frozen`, Ruff, Pytest, build Lambda zip,
   `terraform fmt -check`, `init -backend=false`, `validate`, TFLint, Checkov.
4. **Dev plan → approval → apply:** init with dev backend key, create plan file,
   show approval checklist (operation, environment, account/region, resources,
   cost, risks, rollback), wait for explicit approval, apply the exact reviewed plan.
5. **Configure secrets/subscriptions:** operator sets SSM SecureString values;
   recipients confirm SNS email subscriptions; verify confirmation state.
6. **Verify dev:** run read-only verification; owner-approved smoke test (no real
   notifications without approval).
7. **Prod plan → approval → apply:** repeat independently with prod state key,
   prod deploy role, prod reviewer approval, exact plan apply.
8. **Rollback:** revert code/config, review plan, apply under approval. State bucket
   remains; S3 versioning allows state recovery.
9. **Destroy:** never automatic; show exact env/resources/data loss and obtain
   separate approval. Preserve the state bucket until separately approved for
   deletion.

Details, gates, and the approval checklist template are in
[`implementation-plan.md`](implementation-plan.md) and the skill's
`references/approval-gate-checklist.md`.

## 11. Decisions (ADR summary)

| ID | Date | Status | Decision | Consequences |
| --- | --- | --- | --- | --- |
| D1 | 2026-12-23 | accepted (Stage 0) | S3 native locking (`use_lockfile = true`) with Terraform 1.12.2; no DynamoDB lock table | Requires Terraform ≥1.10 and S3 lockfile permissions; fewer resources |
| D2 | 2026-12-23 | accepted (Stage 0) | SQS + Lambda at-least-once; DynamoDB idempotency optional and disabled by default | Duplicates possible when disabled; enable per environment if needed |
| D3 | 2026-12-23 | accepted (Stage 0) | No KMS CMK; SSE-S3 / SSE-SQS / AWS-owned / SSM AWS-managed key | Avoids USD 1/key/month; budgets SNS topic unencrypted per AWS guidance |
| D4 | 2026-12-23 | accepted (Stage 0) | Budgets notifications via SNS→SQS raw subscription, not EventBridge | Matches AWS Budgets behavior; SQS subscription auto-confirms |
| D5 | 2026-12-23 | accepted (Stage 0) | CAD IMMEDIATE subscription with subscription-less anchor SNS topic; EventBridge `aws.ce` event to cost queue | Meets CAD EventBridge prerequisite without duplicate SNS delivery; must validate live |
| D6 | 2026-12-23 | accepted (Stage 0) | SNS email is plain text; HTML templates converted to plain text for email; Slack/Teams use structured JSON | Avoids raw HTML in emails; one template set, provider-specific rendering |
| D7 | 2026-12-23 | proposed | Prod owns account-level Budgets/CAD; dev defaults them off | Avoids duplicate account-wide alerts when both envs are deployed; owner confirmation needed |
| D8 | 2026-12-23 | proposed | Default email threshold `WARNING`; Slack/Teams `WARNING` disabled; SMS `CRITICAL` disabled | INFO events are stored/logged but not emailed unless threshold is lowered; confirm preference |
| D9 | 2026-12-23 | proposed | No dispatcher async DLQ in default; dispatcher Errors alarm + logs provide visibility | Simpler/cheaper; a failed async invocation after retries is not replayed automatically |
| D10 | 2026-12-23 | proposed | CloudTrail API rule enabled by default; requires CloudTrail management logging; no trail created | Zero extra cost if account default logging is active; if not enabled rule silently receives nothing |

## 12. Risks and unresolved decisions

1. **Repository/GitHub identity:** `AutoScale-Notify/` is a subfolder of the existing
   `project-showcase` repository, not its own repo. GitHub OIDC trust policies and
   publication depend on whether this becomes a standalone repository or stays a
   subfolder. Owner decision required.
2. **Local Python version:** only Python 3.13.2 is installed locally; Lambda target
   is 3.12. Keep syntax compatible with 3.12, run CI tests on 3.12, and consider
   installing 3.12 or using `uv`-managed Python locally.
3. **Local tooling gaps:** `uv`, `ruff`, `tflint`, `checkov`, `make` are not installed
   locally. CI will be authoritative; install locally if pre-commit parity is desired.
4. **AWS profile region/account:** local profile currently reports `us-east-1`,
   while the design default is `ap-south-1`; account `602423288906` was verified
   read-only. Every script must require an explicit region/account match; never
   assume profile defaults. Current IAM user was denied
   `pricing:GetProducts` and IAM listing calls; owner must confirm or grant deploy
   permissions before bootstrap/apply.
5. **Budgets notification JSON:** exact field names from AWS docs could not be
   confirmed in Stage 0 research; normalizer will accept documented/defensive keys
   and render absent values as "not reported". Capture and verify a real sample
   during approved live testing before freezing contract fixtures.
6. **CAD monitor collision:** account may already have an AWS default services
   monitor/daily email; need read-only preflight `ce:GetAnomalyMonitors` and owner
   choice to adopt it or create a custom monitor.
7. **CAD EventBridge delivery:** IMMEDIATE subscription + EventBridge event path
   needs live verification; fallback SNS→SQS anchor subscription is documented.
8. **Account-wide duplicates across dev/prod:** if both environments are deployed,
   ASG/EC2/CAD rules in both receive the same events; name prefixes or disabling
   dev rules/account cost controls are required to avoid duplicate alerts.
9. **CloudTrail dependency:** CloudTrail management events must be enabled for
   CloudTrail API events to arrive; verify account status in preflight. Do not
   create a trail/S3 bucket without separate cost approval.
10. **Partial dispatch failure semantics:** a channel that fails after retries while
    another succeeds is logged/alarmed only if all fail; no automatic replay of the
    single failed channel. Documented trade-off; revisit if reliable per-channel
    retry becomes a requirement.
11. **SMS cost/regulatory constraints:** SMS disabled by default; India requires DLT
    registration (sender ID, Entity ID, Template ID); per-destination pricing is not
    included in the USD 5 estimate and requires separate approval.
12. **Teams Workflows URL domain/response:** URL host suffix allowlist and success
    status codes will be verified against current Microsoft documentation in
    Stage 1/2; allowlist is configurable.
13. **Budget/CAD delays:** Budgets update up to 3×/day (8–12h lag); CAD can take up
    to 24h after usage and needs 10 days of history. Neither is real-time.
14. **No hard spend cap:** USD 5 budget is an alert threshold; resources can exceed
    it before notification. Cost controls are design choices, not enforcement.
15. **Production deployment is not yet approved.** No apply, push, publication, or
    real notification will occur without the explicit approval gates.
