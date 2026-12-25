"""Typed normalized event model and canonical event-type identifiers."""

from __future__ import annotations

from collections.abc import Mapping
from dataclasses import dataclass, field
from datetime import datetime
from typing import Any

from autoscale_notify.models.alerts import ResourceRef, Severity

# EC2 Auto Scaling instance launch/terminate events.
EVENT_ASG_LAUNCH_SUCCESSFUL = "asg.launch.successful"
EVENT_ASG_LAUNCH_UNSUCCESSFUL = "asg.launch.unsuccessful"
EVENT_ASG_TERMINATE_SUCCESSFUL = "asg.terminate.successful"
EVENT_ASG_TERMINATE_UNSUCCESSFUL = "asg.terminate.unsuccessful"

# EC2 Auto Scaling lifecycle actions.
EVENT_ASG_LIFECYCLE_LAUNCH = "asg.lifecycle.launch"
EVENT_ASG_LIFECYCLE_TERMINATE = "asg.lifecycle.terminate"

# EC2 Auto Scaling instance refresh events.
EVENT_ASG_REFRESH_STARTED = "asg.instance_refresh.started"
EVENT_ASG_REFRESH_CHECKPOINT_REACHED = "asg.instance_refresh.checkpoint_reached"
EVENT_ASG_REFRESH_STARTED_BAKING = "asg.instance_refresh.started_baking"
EVENT_ASG_REFRESH_SUCCEEDED = "asg.instance_refresh.succeeded"
EVENT_ASG_REFRESH_FAILED = "asg.instance_refresh.failed"
EVENT_ASG_REFRESH_CANCELLED = "asg.instance_refresh.cancelled"
EVENT_ASG_REFRESH_ROLLBACK_STARTED = "asg.instance_refresh.rollback_started"
EVENT_ASG_REFRESH_ROLLBACK_SUCCEEDED = "asg.instance_refresh.rollback_succeeded"
EVENT_ASG_REFRESH_ROLLBACK_FAILED = "asg.instance_refresh.rollback_failed"

# EC2 instance state changes and Auto Scaling API calls via CloudTrail.
EVENT_EC2_STATE_CHANGE = "ec2.instance.state_change"
EVENT_ASG_API_CALL = "asg.api_call"

# CloudWatch alarms and cost events.
EVENT_ALARM_STATE_CHANGE = "cloudwatch.alarm.state_change"
EVENT_BUDGET_THRESHOLD = "budget.threshold"
EVENT_COST_ANOMALY = "cost.anomaly"


@dataclass(frozen=True, slots=True)
class NormalizedEvent:
    """Provider-independent normalized event before enrichment and dispatch."""

    event_type: str
    source: str
    detail_type: str | None
    account_id: str | None
    region: str | None
    occurred_at: datetime
    severity: Severity
    title: str
    summary: str
    dedupe_key: str
    event_id: str | None = None
    resource: ResourceRef | None = None
    details: Mapping[str, Any] = field(default_factory=dict)
