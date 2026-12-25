# AutoScale Notify — Cost Estimation

> Stage 0 estimate, retrieved **2026-12-23**. Prices are list prices for
> **Asia Pacific (Mumbai) / `ap-south-1`**, in USD, excluding taxes and duties.
> Free-tier credits are **not** subtracted; they are discussed separately.
> Verify against the AWS Pricing Calculator and the current price list before
> deployment; AWS prices and free-tier terms can change.

## 1. Cost objective and what it does and does not mean

- Target: **USD 5 per month as an AWS Budgets alert threshold**, not a hard cap.
- AWS Budgets notifies; it does **not** stop spending or block resource creation.
  No budget actions (which can modify IAM/resources) are configured.
- Budgets and Cost Anomaly Detection are delayed (see architecture §6); costs can
  exceed a threshold before a notification arrives.
- Default deployment avoids every known fixed monthly charge: no EC2, RDS, NAT/VPC,
  KMS customer-managed keys, CloudWatch dashboards, custom metrics, provisioned
  concurrency, or CloudTrail trail/S3 log bucket.
- Optional paid capabilities (SMS, DynamoDB, workload health alarms, demo
  infrastructure) are off by default or explicitly called out.

## 2. Unit prices used (retrieved 2026-12-23, `ap-south-1`)

Verified from the public AWS Price List Bulk API for `ap-south-1`:
`https://pricing.us-east-1.amazonaws.com/offers/v1.0/aws/<service>/current/ap-south-1/index.json`

| Service | Meter | Unit price (USD) | Source |
| --- | --- | --- | --- |
| Lambda | Requests | $0.0000002 per request (ARM and x86; ARM is used) | `AWSLambda` price list |
| Lambda | Compute, ARM (`arm64`) | $0.0000133334 per GB-second (Tier-1) | `AWSLambda` price list |
| Lambda | Compute, x86 | $0.0000166667 per GB-second (not used) | `AWSLambda` price list |
| SQS | Standard requests | $0.40 per million requests (Tier-1) | `AWSQueueService` price list |
| SNS | API requests | $0.50 per million requests after first 1M free | SNS FAQ / price list |
| SNS | HTTP/HTTPS deliveries | $0.06 per 100,000 after first 100,000 free | `AmazonSNS` price list |
| SNS | Email deliveries | $2.00 per 100,000 after first 1,000 free | SNS FAQ (global email transport) |
| CloudWatch | Standard alarms | $0.10 per alarm-month | `AmazonCloudWatch` price list |
| CloudWatch Logs | Standard log ingestion | $0.67 per GB ingested | `AmazonCloudWatch` price list |
| CloudWatch Logs | Log storage | $0.03 per GB-month | `AmazonCloudWatch` price list |
| EventBridge | AWS service events on default bus | $0.00 assumed; custom/partner events are $1.00/M | EventBridge pricing page + price list |
| S3 (state bucket) | Standard storage | $0.025 per GB-month (first 50 TB) | `AmazonS3` price list |
| S3 | PUT/COPY/POST/LIST | $0.005 per 1,000 requests | `AmazonS3` price list |
| S3 | GET and other | $0.0004 per 1,000 requests | `AmazonS3` price list |
| DynamoDB (optional) | On-demand writes | $0.71 per million WRU | `AmazonDynamoDB` price list |
| DynamoDB (optional) | On-demand reads | $0.1425 per million RRU | `AmazonDynamoDB` price list |
| DynamoDB (optional) | Storage | $0.285 per GB-month beyond 25 GB; first 25 GB free | `AmazonDynamoDB` price list |
| SSM Parameter Store | Standard parameters | $0.00 (standard parameters) | SSM pricing (standard tier) |
| IAM | Roles/policies | $0.00 | — |
| AWS Budgets | Monitoring + notifications | $0.00; only action-enabled budgets cost (first two action-enabled free, then $0.10/day each) | AWS Budgets pricing page, retrieved 2026-12-23 |
| Cost Anomaly Detection | Monitor + immediate subscription | No separate charge per AWS CAD FAQ; Cost Explorer must be enabled; no Cost Explorer API calls are made by this project | AWS CAD FAQ, retrieved 2026-12-23 |
| SNS SMS (optional) | Per SMS segment by destination country | Variable; not included in this estimate | AWS End User Messaging SMS pricing |

Pricing notes:

- **Free tier:** Lambda includes 1M requests + 400,000 GB-seconds/month; SQS includes
  1M requests/month; SNS includes 1M requests, 100,000 HTTP deliveries and 1,000 email
  deliveries/month; CloudWatch includes a limited free tier. Free-tier terms apply at
  the account level and may change; they are intentionally ignored in the totals
  below, so actual bills should be lower or equal at these volumes.
- **EventBridge:** AWS service events on the default bus are treated as $0. Even if
  they were billed like custom events at $1.00/M, 3,250 events/month would be
  $0.003/month. This is a conservative assumption, not a hard guarantee.
- **Taxes/duties:** excluded; AWS prices are exclusive of VAT/GST.
- **Exchange rates:** none; all estimates in USD.

## 3. Usage assumptions (per environment, per month)

| Assumption | Value | Rationale |
| --- | --- | --- |
| Infrastructure events | 3,000/month (~100/day) | ASG launch/terminate, lifecycle, instance refresh, EC2 state changes, CloudTrail scaling API calls |
| CloudWatch alarm events | 200/month | Alarm transitions in a small account |
| Cost events | 50/month | Budget notifications and anomaly detections |
| Total source events | 3,250/month | Used for SQS volume and processor invocations |
| Processor Lambda invocations | 3,250/month (1 record per invocation, worst case) | Batching can reduce this |
| Dispatcher invocations | 3,250/month | One async invoke per alert |
| Total Lambda invocations for estimate | 10,000/month | Adds ~50% headroom for retries and split batches |
| Lambda memory | 256 MB | Processors and dispatcher |
| Average Lambda duration | 1.0 s (estimate) | Cold starts + boto3/Jinja2/HTTP; conservative for a ~0.3–0.8 s typical execution |
| Lambda compute | 10,000 × 0.25 GB × 1.0 s = 2,500 GB-s/month | Derived |
| SQS requests | 1,000,000/month | Sends, receives, deletes, visibility changes, event-source polling |
| Email recipients | 2 for alerts (plus ops recipients) | Owner-supplied; configurable |
| Alert emails delivered | 2,000 alerts × 2 recipients = 4,000/month | Many INFO events filtered by default email threshold |
| Log ingestion | 0.15 GB/month (150 MB) | Structured JSON logs + Lambda platform log lines at 10k invocations |
| Log retention | 14 days; average stored ~0.075 GB | Configurable |
| CloudWatch ops alarms | 7 | 3 DLQ-not-empty + 4 Lambda Errors |
| Environments | Low-cost total shown per environment and for dev+prod | Account-level Budgets/CAD are prod-owned |
| Slack / Teams | External webhook delivery | Requires owner's Slack/Teams plan; no incremental AWS charge beyond Lambda/SQS/SNS |

## 4. Low-cost profile (default deployment)

Default: email only (SMS off), DynamoDB off, Slack/Teams off, 7 ops alarms, no
workload health alarms, 14-day log retention, one Lambda zip per function.

| Service / item | Calculation | Monthly USD (per env) |
| --- | --- | ---: |
| Lambda requests | 10,000 × $0.0000002 | $0.00 |
| Lambda compute (arm64) | 2,500 GB-s × $0.0000133334 = $0.0333 | $0.03 |
| SQS standard requests | 1,000,000 × $0.40/M | $0.40 |
| SNS API requests | ~10,000 × $0.50/M ≈ $0.005 | $0.01 |
| SNS email deliveries | 4,000 × $2.00/100,000 = $0.08 | $0.08 |
| CloudWatch alarms | 7 × $0.10 | $0.70 |
| CloudWatch Logs ingestion | 0.15 GB × $0.67 = $0.1005 | $0.10 |
| CloudWatch Logs storage | 0.075 GB × $0.03 ≈ $0.002 | $0.00 |
| EventBridge (AWS service events) | assumed $0.00 | $0.00 |
| S3 state bucket (storage + requests) | <10 MB state; plan/apply requests | $0.01 |
| SSM Parameter Store (standard) | 3 parameters | $0.00 |
| IAM | 4 execution roles | $0.00 |
| AWS Budgets (prod-owned) | monitoring + 6 notifications | $0.00 |
| Cost Anomaly Detection (prod-owned) | monitor/subscription; no CE API calls | $0.00 |
| **Rounded total per environment** | | **≈ $1.33** |
| **Two environments (dev + prod)** | 2 × $1.33 | **≈ $2.66** |

Interpretation:

- **~$2.66/month** worst-case without free-tier discounts for both environments,
  comfortably below the USD 5 budget threshold. If only `prod` is deployed, the
  estimate is **~$1.33/month**.
- Actual cost may be lower: SQS free tier alone removes $0.40/env, and SNS/Lambda/
  CloudWatch free tiers reduce the rest. Do not rely on free-tier eligibility;
  totals above already exclude it.
- Rounding to cents means line items may not sum exactly to displayed totals.

## 5. Full-featured profile (excluding SMS)

Assumptions changed from the default:

- DynamoDB idempotency enabled.
- Slack and Teams enabled; dispatcher performs extra HTTP calls, so total Lambda
  compute is estimated at 5,000 GB-s/month (doubled for estimate).
- 5 optional workload health alarms added (12 total alarms).
- More verbose logs: 0.5 GB/month ingested; average stored ~0.25 GB.
- SQS volume unchanged at 1M requests/month (could rise slightly; small).
- Email deliveries unchanged; Slack/Teams have no per-message AWS fee.

| Service / item | Calculation | Monthly USD (per env) |
| --- | --- | ---: |
| Lambda requests | 10,000 × $0.0000002 | $0.00 |
| Lambda compute (arm64) | 5,000 GB-s × $0.0000133334 = $0.0667 | $0.07 |
| SQS standard requests | 1,000,000 × $0.40/M | $0.40 |
| SNS API + email deliveries | requests ~$0.01 + 4,000 emails $0.08 | $0.09 |
| CloudWatch alarms | 12 × $0.10 (7 ops + 5 workload) | $1.20 |
| CloudWatch Logs ingestion | 0.5 GB × $0.67 = $0.335 | $0.34 |
| CloudWatch Logs storage | 0.25 GB × $0.03 ≈ $0.008 | $0.01 |
| EventBridge | assumed $0.00 | $0.00 |
| S3 state bucket | | $0.01 |
| DynamoDB on-demand | few thousand WRU/RRU + <1 MB storage | $0.01 |
| SSM / IAM / Budgets / CAD | | $0.00 |
| **Rounded total per environment (excl. SMS)** | | **≈ $2.13** |
| **Two environments (dev + prod)** | 2 × $2.13 | **≈ $4.27** |

**SMS is deliberately excluded from the full-featured total.** SMS pricing varies
by destination country and message segment and is billed through AWS End User
Messaging SMS pricing. Even a small number of messages to higher-cost destinations
can consume or exceed the USD 5 target. Enabling SMS requires explicit owner
approval, a destination-country cost lookup, and a separate budget review.

## 6. Cost sensitivity and hidden drivers

| Scenario / driver | Effect | Comment |
| --- | --- | --- |
| Workload health alarms | $0.10 per alarm-month | 20 extra alarms = +$2.00/month per env; 50 extra = +$5.00/month. Alarm count is the largest controllable driver. |
| CloudWatch Logs volume | $0.67 per GB ingested in `ap-south-1` Standard class | Verbose/debug logging at high event volume can exceed compute cost. Keep `LOG_LEVEL=INFO`, 14-day retention. |
| Event storm / retries | SQS $0.40/M requests; Lambda per request/GB-s | Still cheap at thousands of events, but a runaway loop (e.g., alarms flapping) multiplies invocations and emails. DLQ and dedupe (optional) limit impact. |
| Email fan-out | $2.00 per 100,000 email deliveries after 1,000 free | 50,000 emails/month across 10 recipients ≈ $1.00/month; still modest. |
| DynamoDB | $0.71/M WRU, $0.1425/M RRU; storage free first 25 GB | Tiny at this scale (~$0.01/month); keep TTL enabled and avoid scans/PITR (PITR is $0.228/GB-month). |
| SNS SMS | Variable by country/segment | Not in USD 5 estimate; approval + cost check required. |
| EC2 / RDS / NAT / VPC | Hourly charges | Not created by default; an always-on instance or NAT gateway can exceed USD 5/month alone. Any demo workload requires separate approval. |
| KMS customer-managed key | $1.00/month per key + request charges | Avoided by using SSE-S3/SSE-SQS/AWS-owned/SSM-managed keys. |
| CloudTrail trail with S3 delivery | S3 storage + requests (first copy of management events free, but storage/requests bill) | No trail created; default Event history is used if present. |
| Cost Explorer API | $0.01 per API request | Not called by this project. |
| Budget actions | $0.10/day after first two action-enabled budgets | Not configured. Monitoring/notifications are free. |
| Two environments both running account-level rules | Duplicate events/invocations/alerts, not double fixed infrastructure per se | Avoid by disabling account cost controls and narrowing/disable dev rules; see architecture §1/§8.4. |

Sensitivity examples (two environments, low-cost baseline $2.66):

- +20 workload alarms in prod only: +$2.00 → $4.66/month (still just under $5).
- +20 workload alarms in both environments: +$4.00 → $6.66/month (exceeds $5;
  budget alerts should fire).
- 1 GB/month logs in both environments instead of 0.15 GB: +$1.14 → $3.80/month.
- One year of free-tier-eligible usage would reduce the bill, but estimates above
  intentionally assume no free-tier credits.

## 7. Cost guardrails in the design

1. Account-level monthly cost budget of **USD 5** with `ACTUAL` and `FORECASTED`
   notifications at **50%, 80%, 100%** to the cost path; no budget actions.
2. Cost Anomaly Detection immediate subscription with a low absolute-impact
   threshold (planned default: total impact > USD 1) and EventBridge delivery into
   the cost alert path.
3. Fixed alarm count (7 default); optional workload alarms are opt-in and must be
   counted against the estimate before enabling.
4. 14-day log retention; structured logs contain metadata only (also reduces log
   volume and privacy exposure).
5. Optional features default off: SMS, DynamoDB, Slack/Teams, workload health
   alarms, demo infrastructure. No EC2/RDS/VPC/NAT/KMS CMK resources are defined.
6. No custom metrics, dashboards, X-Ray, provisioned concurrency, or Cost Explorer
   API calls.
7. `scripts/verify_deployment.py` and the pre-deployment approval checklist require
   the expected monthly delta to be stated before every apply.

## 8. Budget vs actual spend: verification plan

- After bootstrap and each approved apply, check AWS Cost Explorer / Billing for
  the first days of the month and compare against this estimate. Record observed
  costs in the decisions/log section of `docs/implementation-plan.md` (only after
  actually observing them).
- Verify the budget exists with the expected limit and six notifications.
- Verify SNS email delivery is confirmed and no SMS is enabled.
- If free-tier credits disappear or usage assumptions change (more alarms, more
  logs, higher event volume), update this document and re-run the estimate before
  the next apply.

## 9. Cleanup and cost after destroy

- `terraform destroy` for an environment removes its Lambdas, log groups, queues,
  SNS topics/subscriptions, EventBridge rules, alarms, IAM roles, SSM parameters,
  optional DynamoDB table, and (when enabled) its budget/CAD monitor/subscription.
- **S3 state bucket** is created by bootstrap and is intentionally preserved when
  destroying an environment; it costs well under $0.01/month. Deleting it requires a
  separate explicit approval after all environment states are no longer needed.
- Removing the state bucket or Terraform resources does not delete S3 state
  history immediately if versioning is enabled; old versions expire via lifecycle or
  explicit deletion.
- External Slack/Teams subscriptions (if any) are outside AWS billing; cancel them
  separately if no longer used.
- Any temporary demo resources created for verification must be destroyed under a
  separate approval and verified absent.
