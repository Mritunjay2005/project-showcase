# AutoScale Notify — Event Schemas (Stage 0 reference)

> Stage 0 field reference compiled from AWS documentation on **2026-12-23**.
> No fixtures exist yet; contract fixtures are created in Stage 1 from these shapes
> and, where noted, confirmed against real samples during an approved live test.
> Normalizers must be **tolerant of extra fields and strict about required fields**,
> and must never fabricate values that are absent from an event.

## 1. Envelope types

| Envelope | Producer → transport | Notes |
| --- | --- | --- |
| EventBridge event | EventBridge rule → SQS (raw event in `detail`-style body) | Fields: `version`, `id`, `detail-type`, `source`, `account`, `time`, `region`, `resources`, `detail`. |
| SNS notification | SNS → SQS (JSON string in `Body`) | Used only for Budgets (`cost-budgets`, raw message delivery so body is the budget JSON, not an SNS envelope). Normalizer also accepts an SNS envelope (`Type`, `MessageId`, `Message`, `TopicArn`, `Timestamp`, ...) as a defensive fallback. |

Every normalizer validates `source`/`detail-type` (or SNS topic) and required
`detail` fields. Missing or wrong types raise `EventValidationError` (a
`PermanentError` subclass, see `utils/errors.py`); the record is logged and
acknowledged, not retried.
Unknown event types are dropped with a structured log (`event_type = "unknown"`).

## 2. EC2 Auto Scaling service events (`source: aws.autoscaling`)

Docs: [Amazon EC2 Auto Scaling events](https://docs.aws.amazon.com/eventbridge/latest/ref/events-ref-autoscaling.html),
[EC2 Auto Scaling event reference](https://docs.aws.amazon.com/autoscaling/ec2/userguide/ec2-auto-scaling-event-reference.html),
[Instance refresh event examples](https://docs.aws.amazon.com/autoscaling/ec2/userguide/instance-refresh-eventbridge-events.html).
Delivery: best effort.

### 2.1 Instance launch / terminate events

`detail-type` in:

- `EC2 Instance Launch Successful`
- `EC2 Instance Launch Unsuccessful`
- `EC2 Instance Terminate Successful`
- `EC2 Instance Terminate Unsuccessful`

Required top-level: `id`, `detail-type`, `source`, `account`, `time`, `region`,
`detail.AutoScalingGroupName`, `detail.EC2InstanceId`.

Common `detail` fields (all optional unless noted):

| Field | Notes |
| --- | --- |
| `StatusCode` | e.g. `InProgress`, `Failed` |
| `Description` | launch/terminate description, includes instance ID |
| `AutoScalingGroupName` | required |
| `ActivityId` | scaling activity ID |
| `Details` | map, e.g. `Availability Zone`, `Subnet ID` |
| `RequestId`, `StatusMessage`, `Cause`, `Origin`, `Destination` | optional; `StatusMessage` may be empty |
| `StartTime`, `EndTime` | ISO 8601 |
| `EC2InstanceId` | required in these examples |

`resources` contains the Auto Scaling group ARN and usually the instance ARN.
`Destination` can be `WarmPool` for scale-in events; `Origin`/`Destination` are
reported as-is. Warm-pool events are treated like their normal counterparts
(document in the summary when `Destination == "WarmPool"`).

Normalized `event_type`: `asg.launch.successful`, `asg.launch.unsuccessful`,
`asg.terminate.successful`, `asg.terminate.unsuccessful`.

### 2.2 Lifecycle action events

`detail-type` in:

- `EC2 Instance-launch Lifecycle Action`
- `EC2 Instance-terminate Lifecycle Action`

Example `detail`:

```json
{
  "LifecycleActionToken": "87654321-4321-4321-4321-210987654321",
  "AutoScalingGroupName": "my-asg",
  "LifecycleHookName": "my-lifecycle-hook",
  "EC2InstanceId": "i-1234567890abcdef0",
  "LifecycleTransition": "autoscaling:EC2_INSTANCE_LAUNCHING",
  "NotificationMetadata": "additional-info",
  "Origin": "EC2",
  "Destination": "AutoScalingGroup"
}
```

Required: `AutoScalingGroupName`, `EC2InstanceId`, `LifecycleTransition`.
Optional: `LifecycleHookName`, `LifecycleActionToken`, `NotificationMetadata`
(rendered only if present and safe), `Origin`, `Destination`, `Action` (for
instance refresh replace-root-volume actions).

Normalized `event_type`: `asg.lifecycle.launch`, `asg.lifecycle.terminate`.

### 2.3 Instance refresh events

All use `source: aws.autoscaling`. `detail-type` (14 documented):

| `detail-type` | Severity | Normalized `event_type` |
| --- | --- | --- |
| `EC2 Auto Scaling Instance Refresh Started` | INFO | `asg.instance_refresh.started` |
| `EC2 Auto Scaling Instance Refresh Checkpoint Reached` | INFO | `asg.instance_refresh.checkpoint_reached` |
| `EC2 Auto Scaling Instance Refresh Started Baking` | INFO | `asg.instance_refresh.started_baking` |
| `EC2 Auto Scaling Instance Refresh Succeeded` | INFO | `asg.instance_refresh.succeeded` |
| `EC2 Auto Scaling Instance Refresh Failed` | CRITICAL | `asg.instance_refresh.failed` |
| `EC2 Auto Scaling Instance Refresh Cancelled` | WARNING | `asg.instance_refresh.cancelled` |
| `EC2 Auto Scaling Instance Refresh Rollback Started` | WARNING | `asg.instance_refresh.rollback_started` |
| `EC2 Auto Scaling Instance Refresh Rollback Succeeded` | WARNING | `asg.instance_refresh.rollback_succeeded` |
| `EC2 Auto Scaling Instance Refresh Rollback Failed` | CRITICAL | `asg.instance_refresh.rollback_failed` |

Required `detail`: `AutoScalingGroupName`, `InstanceRefreshId`. `resources` =
`[auto-scaling-group-arn]`.

Optional field: `CheckpointPercentage`, `CheckpointDelay` (checkpoint event).
Note: `Started Baking` is listed in the EventBridge reference; its exact `detail`
shape is not shown in the instance-refresh example page — verify with a captured
sample if used. Any unrecognized fields in `detail` are ignored.

## 3. EC2 instance state-change notifications (`source: aws.ec2`)

Docs: [EC2 events](https://docs.aws.amazon.com/eventbridge/latest/ref/events-ref-ec2.html)
(verify page during Stage 1). `detail-type`: `EC2 Instance State-change Notification`.
Delivery: best effort.

Documented shape:

```json
{
  "version": "0",
  "id": "ee376c57-6f8d-4a91-9e0f-9c1c2f3a4b5c",
  "detail-type": "EC2 Instance State-change Notification",
  "source": "aws.ec2",
  "account": "123456789012",
  "time": "2019-10-02T17:04:40Z",
  "region": "ap-south-1",
  "resources": ["arn:aws:ec2:ap-south-1:123456789012:instance/i-0123456789abcdef0"],
  "detail": {
    "instance-id": "i-0123456789abcdef0",
    "state": "stopped"
  }
}
```

Required `detail`: `instance-id`, `state`. `state` is one of `pending`, `running`,
`stopping`, `stopped`, `shutting-down`, `terminated`. Default rule filter: only
configured states (`stopped`, `shutting-down`, `terminated`) are routed to avoid
noise from routine transitions. Instance ID is also parsed from `resources[0]` if
`detail.instance-id` is absent? **No** — required in `detail`; resources are
defensive fallback only for enrichment.

Normalized `event_type`: `ec2.instance.state_change` (the state is in `details`).

## 4. Auto Scaling API calls via CloudTrail (`source: aws.autoscaling`, `detail-type: AWS API Call via CloudTrail`)

Docs: [Auto Scaling events via CloudTrail](https://docs.aws.amazon.com/eventbridge/latest/ref/events-ref-autoscaling.html#event-ref-autoscaling-events-via-CT).
Requires CloudTrail management event logging in the region; delivery best effort.

Rule pattern:

```json
{
  "source": ["aws.autoscaling"],
  "detail-type": ["AWS API Call via CloudTrail"],
  "detail": {
    "eventSource": ["autoscaling.amazonaws.com"],
    "eventName": ["SetDesiredCapacity", "UpdateAutoScalingGroup", "..."]
  }
}
```

Allowlisted mutating `eventName` values (configurable): `SetDesiredCapacity`,
`ExecutePolicy`, `UpdateAutoScalingGroup`, `StartInstanceRefresh`,
`RollbackInstanceRefresh`, `CancelInstanceRefresh`, `CompleteLifecycleAction`,
`AttachInstances`, `DetachInstances`, `EnterStandby`, `ExitStandby`,
`TerminateInstanceInAutoScalingGroup`, `PutScalingPolicy`,
`DeleteScalingPolicy`, `SuspendProcesses`, `ResumeProcesses`. Read-only
`Describe*`/`PredictiveScaling*` calls are excluded.

Typical CloudTrail `detail` fields: `eventVersion`, `userIdentity`,
`eventTime`, `eventSource`, `eventName`, `awsRegion`, `sourceIPAddress`,
`userAgent`, `requestParameters`, `responseElements`, `requestID`, `eventID`,
`eventType`, `recipientAccountId`, `eventCategory`. Required for normalization:
`eventName`, `eventSource`. Optional: `requestParameters` (extract only safe
fields such as `autoScalingGroupName`, `instanceId`, `desiredCapacity`,
`minSize`, `maxSize`, `honorCooldown`), `userIdentity` (extract `type`, `arn`,
`userName` only; never log raw values). Do not render `sourceIPAddress` or
`userAgent` in alerts. `resources` is usually absent; resource ARN is constructed
only if the group name is present and account/region are known.

Normalized `event_type`: `asg.api_call`.

## 5. CloudWatch alarm state changes (`source: aws.cloudwatch`, `detail-type: CloudWatch Alarm State Change`)

Docs: [Alarm events and EventBridge](https://docs.aws.amazon.com/AmazonCloudWatch/latest/monitoring/cloudwatch-and-eventbridge.html).
Delivery: durable.

`detail-type` may also be `CloudWatch Alarm Configuration Change` and `CloudWatch
Alarm Contributor State Change`; the rule matches only `CloudWatch Alarm State
Change` and alarm-name prefixes.

Example fields:

```json
{
  "version": "0",
  "id": "...",
  "detail-type": "CloudWatch Alarm State Change",
  "source": "aws.cloudwatch",
  "account": "123456789012",
  "time": "2019-10-02T17:04:40Z",
  "region": "ap-south-1",
  "resources": ["arn:aws:cloudwatch:ap-south-1:123456789012:alarm:autoscale-notify-prod-app-cpu-high"],
  "detail": {
    "alarmName": "autoscale-notify-prod-app-cpu-high",
    "configuration": {
      "description": "...",
      "metrics": [],
      "alarmRule": "..."
    },
    "previousState": {
      "reason": "...",
      "reasonData": "...",
      "timestamp": "2019-10-01T13:56:40.987+0000",
      "value": "OK"
    },
    "state": {
      "reason": "...",
      "reasonData": "...",
      "timestamp": "2019-10-02T17:04:40.989+0000",
      "value": "ALARM"
    }
  }
}
```

Required: `detail.alarmName`, `detail.state.value` (`ALARM`, `OK`,
`INSUFFICIENT_DATA`). Optional: `detail.state.reason`, `detail.state.timestamp`,
`detail.state.reasonData` (JSON string — not rendered raw unless parsed into safe
fields), `detail.previousState.value/reason/timestamp`,
`detail.configuration.description`, `detail.configuration.alarmRule`,
`detail.alarmTags`. `reason` strings can be long; truncate for display and treat
as untrusted text (escape in HTML, plain text in email/chat).
`detail.state.actionsSuppressedBy` / `actionsSuppressedReason` may exist on
composite alarms.

Normalized `event_type`: `cloudwatch.alarm.state_change` (state in `details`).

## 6. AWS Budgets SNS notification

Docs: [Managing costs with AWS Budgets](https://docs.aws.amazon.com/cost-management/latest/userguide/budgets-managing-costs.html),
[AWS Budgets best practices](https://docs.aws.amazon.com/cost-management/latest/userguide/budgets-best-practices.html).
Budgets does **not** emit a budget-threshold service event directly to
EventBridge; the configured SNS notification is delivered to `cost-budgets`, whose
SQS subscription uses raw message delivery.

**Open item (verify before freezing fixtures):** the exact JSON schema of a Budgets
SNS notification was not fully confirmed from official documentation in Stage 0.
Expected fields (based on AWS Budgets notification payloads; accept both
top-level and SNS-wrapped `Message`):

| Expected field | Type | Notes |
| --- | --- | --- |
| `awsAccountId` | string | 12-digit account |
| `budgetName` | string | required |
| `budgetType` | string | e.g. `COST` |
| `budgetLimit` | object | `{ "amount": string, "unit": "USD" }` |
| `notificationType` | string | `ACTUAL` or `FORECASTED` |
| `threshold` | number | percent of limit (e.g. 80.0) |
| `actualSpend` | object/string/number | `{ amount, unit }` likely; **may be absent** |
| `forecastedSpend` | object/string/number | **may be absent** |

Rules:

- Missing `actualSpend`/`forecastedSpend` are rendered as **"not reported"** or
  the row is omitted — never computed, estimated, or fabricated.
- If `budgetLimit` is absent, threshold percentage still renders; the dollar
  equivalent is omitted.
- Accept defensive aliases where unambiguous (e.g. `accountId`/`awsAccountId`)
  and log unknown extra fields only as a count.
- Capture a real sample during approved live testing in Stage 5/6 and freeze it
  into `tests/fixtures/` as a contract fixture before claiming Budgets support is
  verified.

`notificationType` values observed on AWS Budgets are `ACTUAL` and `FORECASTED`
(configurable `ACTUAL`/`FORECASTED` in Terraform). Comparison operator is
`GREATER_THAN` in the budget definition; the alert model records
`threshold_type = PERCENTAGE` as configured.

Normalized `event_type`: `budget.threshold`. Severity rules are in
`docs/architecture.md` §5.

## 7. Cost Anomaly Detection (`source: aws.ce`, `detail-type: Anomaly Detected`)

Docs: [Using EventBridge with Cost Anomaly Detection](https://docs.aws.amazon.com/cost-management/latest/userguide/cost-anomaly-detection-eventbridge.html).
Delivery: best effort; emitted for **immediate** subscriptions.

```json
{
  "version": "0",
  "id": "<id>",
  "source": "aws.ce",
  "detail-type": "Anomaly Detected",
  "account": "123456789012",
  "region": "<CAD home region>",
  "time": "2021-05-25T00:00:00Z",
  "resources": ["arn:aws:ce::123456789012:anomalymonitor/<monitor-id>"],
  "detail": {
    "accountName": "<account name>",
    "anomalyId": "12345678-abcd-ef12-3456-987654321a12",
    "anomalyScore": { "currentScore": 0.47, "maxScore": 0.47 },
    "anomalyStartDate": "2021-05-25T00:00:00Z",
    "anomalyEndDate": "2021-05-25T00:00:00Z",
    "dimensionValue": "<service name for AWS Service Monitor>",
    "feedback": "string",
    "impact": {
      "maxImpact": 151,
      "totalActualSpend": 1301,
      "totalExpectedSpend": 300,
      "totalImpact": 1001,
      "totalImpactPercentage": 333.67
    },
    "rootCauses": [
      {
        "linkedAccount": "123456789012",
        "linkedAccountName": "<name>",
        "region": "ap-south-1",
        "service": "Amazon EC2",
        "usageType": "BoxUsage:...",
        "impact": { "contribution": 601 }
      }
    ],
    "accountId": "123456789012",
    "monitorArn": "arn:aws:ce::123456789012:anomalymonitor/<monitor-id>",
    "monitorName": "<monitor name>",
    "anomalyDetailsLink": "https://console.aws.amazon.com/cost-management/home#/anomaly-detection/..."
  }
}
```

Required: `detail.anomalyId`, `detail.monitorArn` (or `resources[0]`), `detail.impact`
(or impact fields may be omitted — then severity is WARNING and values show "not
reported"). Optional: `anomalyScore`, `anomalyStartDate`, `anomalyEndDate`,
`dimensionValue`, `feedback`, `rootCauses` (render at most a bounded number of
rows), `monitorName`, `accountName`, `accountId`, `anomalyDetailsLink` (HTTPS
console link only; validate host `console.aws.amazon.com`).

Severity: `totalImpact >= 10` USD → CRITICAL; otherwise (or if not reported) →
WARNING (threshold configurable in `config`).

Normalized `event_type`: `cost.anomaly`.

## 8. Source links (retrieved 2026-12-23)

- EventBridge event reference index: <https://docs.aws.amazon.com/eventbridge/latest/ref/events-ref-autoscaling.html>
- Auto Scaling instance refresh events: <https://docs.aws.amazon.com/autoscaling/ec2/userguide/instance-refresh-eventbridge-events.html>
- CloudWatch alarm events and EventBridge: <https://docs.aws.amazon.com/AmazonCloudWatch/latest/monitoring/cloudwatch-and-eventbridge.html>
- Cost Anomaly Detection EventBridge events: <https://docs.aws.amazon.com/cost-management/latest/userguide/cost-anomaly-detection-eventbridge.html>
- AWS Budgets best practices: <https://docs.aws.amazon.com/cost-management/latest/userguide/budgets-best-practices.html>

Stage 1 adds JSON fixtures under `tests/fixtures/` with synthetic placeholder IDs
(never real account IDs, emails, phone numbers, webhook URLs, or event bodies from
production).
