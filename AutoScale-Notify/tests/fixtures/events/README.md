# Event fixtures

Synthetic JSON payloads used by contract tests. All account IDs, resource IDs,
ARNs, links, tokens and names are documentation-style placeholders; no real
account data, email addresses, phone numbers or webhook URLs appear here.

Sources (retrieved 2026-12-23; field references in `docs/event-schemas.md`):

- Auto Scaling scaling/lifecycle events: <https://docs.aws.amazon.com/autoscaling/ec2/userguide/ec2-auto-scaling-event-reference.html>
- Auto Scaling instance refresh events: <https://docs.aws.amazon.com/autoscaling/ec2/userguide/instance-refresh-eventbridge-events.html>
- Auto Scaling EventBridge event reference: <https://docs.aws.amazon.com/eventbridge/latest/ref/events-ref-autoscaling.html>
- CloudWatch alarm state change events: <https://docs.aws.amazon.com/AmazonCloudWatch/latest/monitoring/cloudwatch-and-eventbridge.html>
- Cost Anomaly Detection EventBridge event: <https://docs.aws.amazon.com/cost-management/latest/userguide/cost-anomaly-detection-eventbridge.html>
- AWS Budgets notifications: <https://docs.aws.amazon.com/cost-management/latest/userguide/budgets-best-practices.html>

Notes and items to verify with real samples during an approved live test:

- The Budgets notification fixture uses the expected documented/observed fields
  (`budgetName`, `budgetLimit`, `notificationType`, `threshold`) plus optional
  `actualSpend` / `forecastedSpend`. The exact presence and shape of spend fields
  in a real Budgets SNS notification are **not yet verified**; the normalizer
  accepts their absence and never fabricates them.
- `asg_instance_refresh_started_baking.json` uses the minimal detail shape from
  the other instance refresh events because the AWS example page does not show a
  full sample for `Started Baking`.
- Lifecycle fixtures intentionally include `LifecycleActionToken` and
  `NotificationMetadata` to prove the normalizer excludes them from alerts.
