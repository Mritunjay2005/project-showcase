"""Unit tests for pure event normalization and severity classification."""

from __future__ import annotations

import copy
import json
from datetime import UTC, datetime
from decimal import Decimal
from typing import Any

import pytest

from autoscale_notify.models.alerts import EnrichmentStatus, Severity, parse_utc
from autoscale_notify.models.events import (
    EVENT_ALARM_STATE_CHANGE,
    EVENT_ASG_API_CALL,
    EVENT_ASG_LAUNCH_SUCCESSFUL,
    EVENT_ASG_LAUNCH_UNSUCCESSFUL,
    EVENT_ASG_LIFECYCLE_LAUNCH,
    EVENT_ASG_LIFECYCLE_TERMINATE,
    EVENT_ASG_REFRESH_CANCELLED,
    EVENT_ASG_REFRESH_CHECKPOINT_REACHED,
    EVENT_ASG_REFRESH_FAILED,
    EVENT_ASG_REFRESH_ROLLBACK_FAILED,
    EVENT_ASG_REFRESH_ROLLBACK_STARTED,
    EVENT_ASG_REFRESH_ROLLBACK_SUCCEEDED,
    EVENT_ASG_REFRESH_STARTED,
    EVENT_ASG_REFRESH_STARTED_BAKING,
    EVENT_ASG_REFRESH_SUCCEEDED,
    EVENT_ASG_TERMINATE_SUCCESSFUL,
    EVENT_ASG_TERMINATE_UNSUCCESSFUL,
    EVENT_BUDGET_THRESHOLD,
    EVENT_COST_ANOMALY,
    EVENT_EC2_STATE_CHANGE,
)
from autoscale_notify.services.event_normalizer import (
    MUTATING_ASG_API_CALLS,
    build_alert,
    classify_anomaly_severity,
    classify_asg_instance_refresh_severity,
    normalize_budget_notification,
    normalize_eventbridge_event,
    normalize_payload,
    normalize_sns_notification,
)
from autoscale_notify.utils.errors import EventValidationError, UnsupportedEventError

ACCOUNT = "123456789012"
REGION = "ap-south-1"
RECEIVED_AT = datetime(2026, 12, 23, 14, 0, 0, tzinfo=UTC)


def _asg_event(
    detail_type: str = "EC2 Instance Launch Successful",
    *,
    source: str = "aws.autoscaling",
    detail: dict[str, Any] | None = None,
    time: str = "2026-12-23T10:15:30Z",
    event_id: str = "evt-1",
    resources: list[str] | None = None,
) -> dict[str, Any]:
    base_detail: dict[str, Any] = {
        "AutoScalingGroupName": "example-asg",
        "EC2InstanceId": "i-0123456789abcdef0",
        "ActivityId": "activity-0001",
        "StatusCode": "InProgress",
        "Description": "Launching a new EC2 instance",
        "Details": {"Availability Zone": "ap-south-1a", "Subnet ID": "subnet-1"},
        "RequestId": "request-0001",
        "StatusMessage": "",
        "StartTime": "2026-12-23T10:15:30Z",
        "EndTime": "2026-12-23T10:15:31Z",
        "Cause": "capacity difference",
        "Origin": "EC2",
        "Destination": "AutoScalingGroup",
    }
    if detail:
        base_detail.update(detail)
    return {
        "version": "0",
        "id": event_id,
        "detail-type": detail_type,
        "source": source,
        "account": ACCOUNT,
        "time": time,
        "region": REGION,
        "resources": resources
        if resources is not None
        else [
            f"arn:aws:autoscaling:{REGION}:{ACCOUNT}:autoScalingGroup:uuid:autoScalingGroupName/example-asg",
            f"arn:aws:ec2:{REGION}:{ACCOUNT}:instance/i-0123456789abcdef0",
        ],
        "detail": base_detail,
    }


def _refresh_event(detail_type: str, detail: dict[str, Any] | None = None) -> dict[str, Any]:
    base = {"AutoScalingGroupName": "example-asg", "InstanceRefreshId": "refresh-0001"}
    if detail:
        base.update(detail)
    return {
        "version": "0",
        "id": "evt-refresh",
        "detail-type": detail_type,
        "source": "aws.autoscaling",
        "account": ACCOUNT,
        "time": "2026-12-23T11:00:00Z",
        "region": REGION,
        "resources": [
            f"arn:aws:autoscaling:{REGION}:{ACCOUNT}:autoScalingGroup:uuid:autoScalingGroupName/example-asg"
        ],
        "detail": base,
    }


def _budget(**overrides: Any) -> dict[str, Any]:
    payload: dict[str, Any] = {
        "awsAccountId": ACCOUNT,
        "budgetName": "monthly-cost-budget",
        "budgetType": "COST",
        "budgetLimit": {"amount": "5.0", "unit": "USD"},
        "notificationType": "ACTUAL",
        "threshold": 80.0,
        "actualSpend": {"amount": "4.10", "unit": "USD"},
        "forecastedSpend": {"amount": "5.50", "unit": "USD"},
    }
    payload.update(overrides)
    return payload


def _alarm_event(
    *,
    state: str = "ALARM",
    previous_state: str | None = "OK",
    alarm_name: str = "example-alarm",
) -> dict[str, Any]:
    detail: dict[str, Any] = {
        "alarmName": alarm_name,
        "configuration": {"description": "Example alarm", "alarmRule": "ALARM(HighCpu)"},
        "state": {
            "reason": "Threshold Crossed",
            "timestamp": "2026-12-23T12:15:00.000+0000",
            "value": state,
        },
        "previousState": {
            "reason": "Threshold not crossed",
            "timestamp": "2026-12-23T12:10:00.000+0000",
            "value": previous_state,
        },
        "alarmTags": {"Environment": "prod"},
    }
    if previous_state is None:
        detail.pop("previousState")
    return {
        "version": "0",
        "id": "evt-alarm",
        "detail-type": "CloudWatch Alarm State Change",
        "source": "aws.cloudwatch",
        "account": ACCOUNT,
        "time": "2026-12-23T12:15:00Z",
        "region": REGION,
        "resources": [f"arn:aws:cloudwatch:{REGION}:{ACCOUNT}:alarm:{alarm_name}"],
        "detail": detail,
    }


def _anomaly_event(
    *,
    total_impact: Any = 1001.0,
    anomaly_id: str = "anomaly-0001",
    link: str = "https://console.aws.amazon.com/cost-management/home#/anomaly",
) -> dict[str, Any]:
    detail: dict[str, Any] = {
        "anomalyId": anomaly_id,
        "accountId": ACCOUNT,
        "monitorArn": f"arn:aws:ce::{ACCOUNT}:anomalymonitor/monitor-1",
        "monitorName": "example-monitor",
        "dimensionValue": "Amazon Elastic Compute Cloud - Compute",
        "anomalyStartDate": "2026-12-22T00:00:00Z",
        "anomalyEndDate": "2026-12-22T23:59:59Z",
        "anomalyScore": {"currentScore": 0.47, "maxScore": 0.47},
        "impact": {
            "totalImpact": total_impact,
            "totalImpactPercentage": 333.67,
            "totalActualSpend": 1301.0,
            "totalExpectedSpend": 300.0,
            "maxImpact": 151.0,
        },
        "rootCauses": [
            {
                "linkedAccount": ACCOUNT,
                "linkedAccountName": "example-account",
                "region": REGION,
                "service": "Amazon EC2",
                "usageType": "BoxUsage:example",
                "impact": {"contribution": 601.0},
            }
        ],
        "feedback": "NO_FEEDBACK",
        "anomalyDetailsLink": link,
    }
    if total_impact is None:
        detail["impact"] = {}
    return {
        "version": "0",
        "id": "evt-anomaly",
        "detail-type": "Anomaly Detected",
        "source": "aws.ce",
        "account": ACCOUNT,
        "region": "us-east-1",
        "time": "2026-12-23T13:00:00Z",
        "resources": [f"arn:aws:ce::{ACCOUNT}:anomalymonitor/monitor-1"],
        "detail": detail,
    }


# ---------------------------------------------------------------------------
# EventBridge envelope validation
# ---------------------------------------------------------------------------


def test_normalize_eventbridge_rejects_invalid_envelopes() -> None:
    with pytest.raises(EventValidationError):
        normalize_eventbridge_event(["not", "a", "mapping"])  # type: ignore[arg-type]
    with pytest.raises(EventValidationError, match="source"):
        normalize_eventbridge_event(
            {"detail-type": "X", "detail": {}, "time": "2026-12-23T00:00:00Z"}
        )
    with pytest.raises(EventValidationError, match="detail-type"):
        normalize_eventbridge_event(
            {"source": "aws.autoscaling", "detail": {}, "time": "2026-12-23T00:00:00Z"}
        )
    with pytest.raises(EventValidationError, match="detail"):
        normalize_eventbridge_event(
            {
                "source": "aws.autoscaling",
                "detail-type": "X",
                "detail": [],
                "time": "2026-12-23T00:00:00Z",
            }
        )
    with pytest.raises(EventValidationError, match=r"event\.time"):
        normalize_eventbridge_event(
            {"source": "aws.autoscaling", "detail-type": "X", "detail": {}, "time": "bad"}
        )
    with pytest.raises(EventValidationError, match=r"event\.time"):
        normalize_eventbridge_event({"source": "aws.autoscaling", "detail-type": "X", "detail": {}})
    with pytest.raises(EventValidationError, match=r"event\.time"):
        normalize_eventbridge_event(
            {
                "source": "aws.autoscaling",
                "detail-type": "X",
                "detail": {},
                "time": "2026-12-23T00:00:00",
            }
        )


def test_normalize_eventbridge_rejects_unsupported_sources_and_detail_types() -> None:
    base = {
        "source": "aws.s3",
        "detail-type": "Object Created",
        "detail": {},
        "time": "2026-12-23T00:00:00Z",
    }
    with pytest.raises(UnsupportedEventError, match=r"source/detail-type"):
        normalize_eventbridge_event(base)

    with pytest.raises(UnsupportedEventError, match=r"detail-type"):
        normalize_eventbridge_event(
            {**base, "source": "aws.autoscaling", "detail-type": "Unexpected Event"}
        )
    with pytest.raises(UnsupportedEventError, match=r"detail-type"):
        normalize_eventbridge_event(
            {**base, "source": "aws.ec2", "detail-type": "EC2 Instance State-change"}
        )
    with pytest.raises(UnsupportedEventError, match=r"detail-type"):
        normalize_eventbridge_event(
            {**base, "source": "aws.cloudwatch", "detail-type": "Other Alarm Event"}
        )
    with pytest.raises(UnsupportedEventError, match=r"detail-type"):
        normalize_eventbridge_event({**base, "source": "aws.ce", "detail-type": "Other Cost Event"})


# ---------------------------------------------------------------------------
# Auto Scaling scaling events and lifecycle hooks
# ---------------------------------------------------------------------------


def test_asg_launch_successful_normalization() -> None:
    event = normalize_eventbridge_event(_asg_event())

    assert event.event_type == EVENT_ASG_LAUNCH_SUCCESSFUL
    assert event.source == "aws.autoscaling"
    assert event.detail_type == "EC2 Instance Launch Successful"
    assert event.account_id == ACCOUNT
    assert event.region == REGION
    assert event.occurred_at == parse_utc("2026-12-23T10:15:30Z")
    assert event.severity is Severity.INFO
    assert event.title == "ASG instance launched: example-asg (i-0123456789abcdef0)"
    assert "instance i-0123456789abcdef0" in event.summary
    assert event.resource is not None
    assert event.resource.resource_id == "example-asg"
    assert event.resource.name == "example-asg"
    assert event.resource.resource_type == "auto-scaling-group"
    assert event.resource.arn is not None
    assert ":autoScalingGroup:" in event.resource.arn
    assert event.details["asg_name"] == "example-asg"
    assert event.details["instance_id"] == "i-0123456789abcdef0"
    assert event.details["activity_id"] == "activity-0001"
    assert event.details["availability_zone"] == "ap-south-1a"
    assert event.details["subnet_id"] == "subnet-1"
    assert event.details["status_message"] is None
    assert len(event.dedupe_key) == 64


@pytest.mark.parametrize(
    ("detail_type", "expected_type", "expected_severity"),
    [
        ("EC2 Instance Launch Successful", EVENT_ASG_LAUNCH_SUCCESSFUL, Severity.INFO),
        ("EC2 Instance Launch Unsuccessful", EVENT_ASG_LAUNCH_UNSUCCESSFUL, Severity.WARNING),
        ("EC2 Instance Terminate Successful", EVENT_ASG_TERMINATE_SUCCESSFUL, Severity.INFO),
        (
            "EC2 Instance Terminate Unsuccessful",
            EVENT_ASG_TERMINATE_UNSUCCESSFUL,
            Severity.WARNING,
        ),
    ],
)
def test_asg_scaling_event_mapping(
    detail_type: str, expected_type: str, expected_severity: Severity
) -> None:
    event = normalize_eventbridge_event(_asg_event(detail_type, time="2026-12-23T10:15:30+00:00"))
    assert event.event_type == expected_type
    assert event.severity is expected_severity


def test_asg_status_message_and_warm_pool_are_included_in_summary() -> None:
    event = normalize_eventbridge_event(
        _asg_event(
            "EC2 Instance Launch Unsuccessful",
            detail={
                "StatusMessage": "Insufficient capacity.",
                "Destination": "WarmPool",
            },
        )
    )
    assert "Insufficient capacity." in event.summary
    assert "Destination: WarmPool." in event.summary


def test_asg_scaling_event_missing_required_fields() -> None:
    event = _asg_event()
    del event["detail"]["AutoScalingGroupName"]
    with pytest.raises(EventValidationError, match="AutoScalingGroupName"):
        normalize_eventbridge_event(event)

    event = _asg_event()
    event["detail"]["EC2InstanceId"] = "  "
    with pytest.raises(EventValidationError, match="EC2InstanceId"):
        normalize_eventbridge_event(event)


def test_asg_scaling_tolerates_extra_fields_and_bad_optional_types() -> None:
    event = _asg_event()
    event["extra_top_level"] = {"ignored": True}
    event["detail"]["FutureField"] = 12345
    event["detail"]["Details"] = "not-a-mapping"
    event["resources"] = ["not-an-asg-arn", 42]
    normalized = normalize_eventbridge_event(event)
    assert normalized.resource is not None
    assert normalized.resource.arn is None
    assert normalized.details["availability_zone"] is None
    assert normalized.account_id == ACCOUNT


def test_asg_lifecycle_events_exclude_secrets_from_details() -> None:
    detail = {
        "AutoScalingGroupName": "example-asg",
        "EC2InstanceId": "i-0123456789abcdef0",
        "LifecycleTransition": "autoscaling:EC2_INSTANCE_LAUNCHING",
        "LifecycleHookName": "example-launch-hook",
        "LifecycleActionToken": "lifecycle-token-must-not-be-rendered",
        "NotificationMetadata": "sensitive-metadata-must-not-be-rendered",
        "Origin": "EC2",
        "Destination": "AutoScalingGroup",
    }
    launch = normalize_eventbridge_event(
        _asg_event("EC2 Instance-launch Lifecycle Action", detail=detail)
    )
    assert launch.event_type == EVENT_ASG_LIFECYCLE_LAUNCH
    assert launch.severity is Severity.INFO
    assert launch.details["lifecycle_transition"] == "autoscaling:EC2_INSTANCE_LAUNCHING"
    assert launch.details["lifecycle_hook_name"] == "example-launch-hook"
    serialized = json.dumps(launch.details) + launch.summary + launch.title
    assert "lifecycle-token-must-not-be-rendered" not in serialized
    assert "sensitive-metadata-must-not-be-rendered" not in serialized

    terminate_detail = {
        **detail,
        "LifecycleTransition": "autoscaling:EC2_INSTANCE_TERMINATING",
        "LifecycleHookName": "example-terminate-hook",
    }
    terminate = normalize_eventbridge_event(
        _asg_event("EC2 Instance-terminate Lifecycle Action", detail=terminate_detail)
    )
    assert terminate.event_type == EVENT_ASG_LIFECYCLE_TERMINATE
    assert terminate.severity is Severity.INFO
    assert terminate.details["lifecycle_transition"] == "autoscaling:EC2_INSTANCE_TERMINATING"


def test_asg_lifecycle_requires_transition_and_instance() -> None:
    detail = {
        "AutoScalingGroupName": "example-asg",
        "EC2InstanceId": "i-1",
        "LifecycleTransition": "autoscaling:EC2_INSTANCE_LAUNCHING",
    }
    detail_without_transition = dict(detail)
    del detail_without_transition["LifecycleTransition"]
    with pytest.raises(EventValidationError, match=r"LifecycleTransition"):
        normalize_eventbridge_event(
            _asg_event("EC2 Instance-launch Lifecycle Action", detail=detail_without_transition)
        )

    raw_without_instance = _asg_event("EC2 Instance-launch Lifecycle Action", detail=detail)
    del raw_without_instance["detail"]["EC2InstanceId"]
    with pytest.raises(EventValidationError, match=r"EC2InstanceId"):
        normalize_eventbridge_event(raw_without_instance)


# ---------------------------------------------------------------------------
# Instance refresh events
# ---------------------------------------------------------------------------


@pytest.mark.parametrize(
    ("detail_type", "expected_type", "expected_severity"),
    [
        ("EC2 Auto Scaling Instance Refresh Started", EVENT_ASG_REFRESH_STARTED, Severity.INFO),
        (
            "EC2 Auto Scaling Instance Refresh Checkpoint Reached",
            EVENT_ASG_REFRESH_CHECKPOINT_REACHED,
            Severity.INFO,
        ),
        (
            "EC2 Auto Scaling Instance Refresh Started Baking",
            EVENT_ASG_REFRESH_STARTED_BAKING,
            Severity.INFO,
        ),
        (
            "EC2 Auto Scaling Instance Refresh Succeeded",
            EVENT_ASG_REFRESH_SUCCEEDED,
            Severity.INFO,
        ),
        (
            "EC2 Auto Scaling Instance Refresh Failed",
            EVENT_ASG_REFRESH_FAILED,
            Severity.CRITICAL,
        ),
        (
            "EC2 Auto Scaling Instance Refresh Cancelled",
            EVENT_ASG_REFRESH_CANCELLED,
            Severity.WARNING,
        ),
        (
            "EC2 Auto Scaling Instance Refresh Rollback Started",
            EVENT_ASG_REFRESH_ROLLBACK_STARTED,
            Severity.WARNING,
        ),
        (
            "EC2 Auto Scaling Instance Refresh Rollback Succeeded",
            EVENT_ASG_REFRESH_ROLLBACK_SUCCEEDED,
            Severity.WARNING,
        ),
        (
            "EC2 Auto Scaling Instance Refresh Rollback Failed",
            EVENT_ASG_REFRESH_ROLLBACK_FAILED,
            Severity.CRITICAL,
        ),
    ],
)
def test_instance_refresh_event_mapping(
    detail_type: str, expected_type: str, expected_severity: Severity
) -> None:
    event = normalize_eventbridge_event(_refresh_event(detail_type))
    assert event.event_type == expected_type
    assert event.severity is expected_severity
    assert event.resource is not None
    assert event.resource.resource_type == "auto-scaling-group"
    assert event.details["asg_name"] == "example-asg"
    assert event.details["instance_refresh_id"] == "refresh-0001"
    assert classify_asg_instance_refresh_severity(expected_type) is expected_severity


def test_instance_refresh_checkpoint_values_are_preserved() -> None:
    event = normalize_eventbridge_event(
        _refresh_event(
            "EC2 Auto Scaling Instance Refresh Checkpoint Reached",
            {"CheckpointPercentage": "50", "CheckpointDelay": 300},
        )
    )
    assert event.details["checkpoint_percentage"] == 50
    assert event.details["checkpoint_delay"] == 300
    assert "Checkpoint: 50%." in event.summary
    assert "Checkpoint delay: 300s." in event.summary


def test_instance_refresh_checkpoint_ignores_unusable_values() -> None:
    event = normalize_eventbridge_event(
        _refresh_event(
            "EC2 Auto Scaling Instance Refresh Checkpoint Reached",
            {
                "CheckpointPercentage": 50.0,
                "CheckpointDelay": "not-a-number",
                "CheckpointPercentageExtra": True,
            },
        )
    )
    assert event.details["checkpoint_percentage"] == 50
    assert event.details["checkpoint_delay"] is None

    fractional = normalize_eventbridge_event(
        _refresh_event(
            "EC2 Auto Scaling Instance Refresh Checkpoint Reached",
            {"CheckpointPercentage": 50.5, "CheckpointDelay": True},
        )
    )
    assert fractional.details["checkpoint_percentage"] is None
    assert fractional.details["checkpoint_delay"] is None


def test_instance_refresh_failed_title_and_required_fields() -> None:
    event = normalize_eventbridge_event(_refresh_event("EC2 Auto Scaling Instance Refresh Failed"))
    assert event.title == "ASG instance refresh failed: example-asg"
    assert "refresh-0001" in event.summary

    missing_refresh = _refresh_event("EC2 Auto Scaling Instance Refresh Failed")
    del missing_refresh["detail"]["InstanceRefreshId"]
    with pytest.raises(EventValidationError, match="InstanceRefreshId"):
        normalize_eventbridge_event(missing_refresh)

    missing_asg = _refresh_event("EC2 Auto Scaling Instance Refresh Failed")
    del missing_asg["detail"]["AutoScalingGroupName"]
    with pytest.raises(EventValidationError, match="AutoScalingGroupName"):
        normalize_eventbridge_event(missing_asg)


def test_classify_asg_instance_refresh_severity_rejects_unknown() -> None:
    with pytest.raises(UnsupportedEventError):
        classify_asg_instance_refresh_severity("asg.launch.successful")


# ---------------------------------------------------------------------------
# CloudTrail Auto Scaling API calls
# ---------------------------------------------------------------------------


def _cloudtrail_event(**detail_overrides: Any) -> dict[str, Any]:
    detail: dict[str, Any] = {
        "eventVersion": "1.08",
        "userIdentity": {
            "type": "AssumedRole",
            "arn": f"arn:aws:sts::{ACCOUNT}:assumed-role/example-deploy-role/session",
            "userName": "session",
            "accountId": ACCOUNT,
            "sessionContext": {"sensitive": "must-not-copy"},
        },
        "eventTime": "2026-12-23T12:10:00Z",
        "eventSource": "autoscaling.amazonaws.com",
        "eventName": "SetDesiredCapacity",
        "awsRegion": REGION,
        "sourceIPAddress": "203.0.113.10",
        "userAgent": "aws-cli/2.x",
        "requestParameters": {
            "autoScalingGroupName": "example-asg",
            "desiredCapacity": 4,
            "honorCooldown": False,
            "sensitiveExtra": "must-not-copy",
        },
        "responseElements": None,
        "requestID": "request-0002",
        "eventID": "cloudtrail-event-0001",
        "eventType": "AwsApiCall",
        "recipientAccountId": ACCOUNT,
    }
    detail.update(detail_overrides)
    return {
        "version": "0",
        "id": "evt-ct",
        "detail-type": "AWS API Call via CloudTrail",
        "source": "aws.autoscaling",
        "account": ACCOUNT,
        "time": "2026-12-23T12:10:00Z",
        "region": REGION,
        "resources": [],
        "detail": detail,
    }


def test_cloudtrail_asg_api_call_normalization() -> None:
    event = normalize_eventbridge_event(_cloudtrail_event())

    assert event.event_type == EVENT_ASG_API_CALL
    assert event.source == "aws.autoscaling"
    assert event.severity is Severity.INFO
    assert event.title == "Auto Scaling API call: SetDesiredCapacity (example-asg)"
    assert "on Auto Scaling group example-asg" in event.summary
    assert "example-deploy-role/session" in event.summary
    assert event.resource is not None
    assert event.resource.resource_type == "auto-scaling-group"
    assert event.details["event_name"] == "SetDesiredCapacity"
    assert event.details["request_parameters"] == {
        "autoScalingGroupName": "example-asg",
        "desiredCapacity": 4,
        "honorCooldown": False,
    }
    assert event.details["user_identity"] == {
        "type": "AssumedRole",
        "arn": f"arn:aws:sts::{ACCOUNT}:assumed-role/example-deploy-role/session",
        "userName": "session",
    }
    rendered = json.dumps(event.details) + event.summary
    assert "sensitiveExtra" not in rendered
    assert "must-not-copy" not in rendered
    assert "203.0.113.10" not in rendered
    assert "userAgent" not in rendered


def test_cloudtrail_asg_api_call_optional_fields() -> None:
    event = normalize_eventbridge_event(
        _cloudtrail_event(
            requestParameters={"autoScalingGroupName": "example-asg"},
            userIdentity={"type": "IAMUser", "userName": "operator"},
        )
    )
    assert event.resource is not None
    assert "by operator" in event.summary
    assert event.details["request_parameters"] == {"autoScalingGroupName": "example-asg"}

    event_without_asg = normalize_eventbridge_event(
        _cloudtrail_event(
            eventName="ExecutePolicy",
            requestParameters={"scalingPolicyName": "scale-out"},
            userIdentity="not-a-mapping",
        )
    )
    assert event_without_asg.resource is None
    assert event_without_asg.title == "Auto Scaling API call: ExecutePolicy"
    assert event_without_asg.details["user_identity"] is None

    event_with_actor_only = normalize_eventbridge_event(
        _cloudtrail_event(userIdentity={"invokedBy": "autoscaling.amazonaws.com"})
    )
    assert "by autoscaling.amazonaws.com" in event_with_actor_only.summary

    event_no_params = normalize_eventbridge_event(
        _cloudtrail_event(requestParameters="not-a-mapping")
    )
    assert event_no_params.details["request_parameters"] == {}


def test_cloudtrail_request_parameters_only_keep_safe_flat_values() -> None:
    event = normalize_eventbridge_event(
        _cloudtrail_event(
            requestParameters={
                "autoScalingGroupName": "example-asg",
                "availabilityZones": ["ap-south-1a", "ap-south-1b"],
                "desiredCapacity": None,
                "scalingPolicyARN": {"nested": "drop-me"},
                "lifecycleHookName": ["mixed", 2],
            }
        )
    )
    assert event.details["request_parameters"] == {
        "autoScalingGroupName": "example-asg",
        "availabilityZones": ["ap-south-1a", "ap-south-1b"],
    }


def test_cloudtrail_asg_api_call_rejects_non_allowlisted_or_wrong_source() -> None:
    with pytest.raises(UnsupportedEventError, match=r"Unsupported Auto Scaling API call"):
        normalize_eventbridge_event(_cloudtrail_event(eventName="DescribeAutoScalingGroups"))
    with pytest.raises(UnsupportedEventError, match=r"Unsupported CloudTrail eventSource"):
        normalize_eventbridge_event(_cloudtrail_event(eventSource="ec2.amazonaws.com"))
    with pytest.raises(EventValidationError, match=r"eventName"):
        normalize_eventbridge_event(_cloudtrail_event(eventName=""))


def test_mutating_asg_api_call_allowlist_is_sane() -> None:
    assert "SetDesiredCapacity" in MUTATING_ASG_API_CALLS
    assert "StartInstanceRefresh" in MUTATING_ASG_API_CALLS
    assert all(not name.startswith(("Describe", "Get", "List")) for name in MUTATING_ASG_API_CALLS)


# ---------------------------------------------------------------------------
# EC2 instance state changes
# ---------------------------------------------------------------------------


def _ec2_event(state: str, detail: dict[str, Any] | None = None) -> dict[str, Any]:
    base: dict[str, Any] = {"instance-id": "i-0123456789abcdef0", "state": state}
    if detail is not None:
        base = detail
    return {
        "version": "0",
        "id": "evt-ec2",
        "detail-type": "EC2 Instance State-change Notification",
        "source": "aws.ec2",
        "account": ACCOUNT,
        "time": "2026-12-23T12:00:00Z",
        "region": REGION,
        "resources": [f"arn:aws:ec2:{REGION}:{ACCOUNT}:instance/i-0123456789abcdef0"],
        "detail": base,
    }


def test_ec2_state_change_normalization() -> None:
    stopped = normalize_eventbridge_event(_ec2_event("STOPPED"))
    assert stopped.event_type == EVENT_EC2_STATE_CHANGE
    assert stopped.severity is Severity.WARNING
    assert stopped.title == "EC2 instance stopped: i-0123456789abcdef0"
    assert stopped.details == {"instance_id": "i-0123456789abcdef0", "state": "stopped"}
    assert stopped.resource is not None
    assert stopped.resource.resource_type == "ec2-instance"
    assert stopped.resource.arn == f"arn:aws:ec2:{REGION}:{ACCOUNT}:instance/i-0123456789abcdef0"

    terminated = normalize_eventbridge_event(_ec2_event("terminated"))
    assert terminated.severity is Severity.INFO
    assert terminated.title == "EC2 instance terminated: i-0123456789abcdef0"


def test_ec2_state_change_missing_fields_and_no_resources() -> None:
    with pytest.raises(EventValidationError, match="instance-id"):
        normalize_eventbridge_event(_ec2_event("stopped", detail={"state": "stopped"}))
    with pytest.raises(EventValidationError, match="state"):
        normalize_eventbridge_event(_ec2_event("stopped", detail={"instance-id": "i-1"}))

    event = _ec2_event("running")
    event["resources"] = []
    normalized = normalize_eventbridge_event(event)
    assert normalized.resource is not None
    assert normalized.resource.arn is None


# ---------------------------------------------------------------------------
# CloudWatch alarm state changes
# ---------------------------------------------------------------------------


@pytest.mark.parametrize(
    ("state", "previous", "severity"),
    [
        ("ALARM", "OK", Severity.CRITICAL),
        ("OK", "ALARM", Severity.INFO),
        ("INSUFFICIENT_DATA", "OK", Severity.WARNING),
        ("alarm", "ok", Severity.CRITICAL),
    ],
)
def test_cloudwatch_alarm_state_severity(state: str, previous: str, severity: Severity) -> None:
    event = normalize_eventbridge_event(_alarm_event(state=state, previous_state=previous))
    assert event.event_type == EVENT_ALARM_STATE_CHANGE
    assert event.severity is severity
    assert event.details["state"] == state.upper()
    assert event.details["previous_state"] == previous.upper()
    assert event.title.startswith(f"CloudWatch alarm {state.upper()}: example-alarm")
    assert event.details["state_timestamp"] == "2026-12-23T12:15:00Z"
    assert event.details["previous_state_timestamp"] == "2026-12-23T12:10:00Z"
    assert event.details["alarm_tags"] == {"Environment": "prod"}
    assert event.details["alarm_rule"] == "ALARM(HighCpu)"
    assert event.resource is not None
    assert event.resource.resource_type == "cloudwatch-alarm"


def test_cloudwatch_alarm_optional_sections_and_reason_summary() -> None:
    event = normalize_eventbridge_event(_alarm_event(previous_state=None))
    assert event.details["previous_state"] is None
    assert event.details["previous_state_reason"] is None
    assert event.details["previous_state_timestamp"] is None
    assert "previously" not in event.summary
    assert "Threshold Crossed." in event.summary

    raw = _alarm_event()
    del raw["detail"]["configuration"]
    del raw["detail"]["alarmTags"]
    del raw["detail"]["state"]["reason"]
    del raw["detail"]["state"]["timestamp"]
    raw["detail"]["previousState"] = {"value": "OK", "timestamp": "not-a-timestamp"}
    raw["detail"]["alarmTags"] = {"key": 1}
    normalized = normalize_eventbridge_event(raw)
    assert normalized.details["configuration_description"] is None
    assert normalized.details["alarm_tags"] == {}
    assert normalized.details["state_reason"] is None
    assert normalized.details["state_timestamp"] is None
    assert normalized.details["previous_state_timestamp"] is None
    assert normalized.summary.endswith(".")


def test_cloudwatch_alarm_invalid_or_missing_state() -> None:
    raw = _alarm_event(state="PENDING")
    with pytest.raises(EventValidationError, match=r"detail\.state\.value"):
        normalize_eventbridge_event(raw)

    raw = _alarm_event()
    del raw["detail"]["state"]
    with pytest.raises(EventValidationError, match="state"):
        normalize_eventbridge_event(raw)

    raw = _alarm_event()
    del raw["detail"]["alarmName"]
    with pytest.raises(EventValidationError, match="alarmName"):
        normalize_eventbridge_event(raw)


# ---------------------------------------------------------------------------
# Cost Anomaly Detection
# ---------------------------------------------------------------------------


def test_cost_anomaly_normalization_high_and_low_impact() -> None:
    high = normalize_eventbridge_event(_anomaly_event(total_impact=1001.0))
    assert high.event_type == EVENT_COST_ANOMALY
    assert high.source == "aws.ce"
    assert high.severity is Severity.CRITICAL
    assert high.account_id == ACCOUNT
    assert high.title == "Cost anomaly detected: example-monitor"
    assert "total impact: USD 1001." in high.summary
    assert high.details["anomaly_id"] == "anomaly-0001"
    assert high.details["impact"]["total_impact"] == 1001.0
    assert high.details["root_causes"][0]["service"] == "Amazon EC2"
    assert high.details["anomaly_score"] == {"current_score": 0.47, "max_score": 0.47}
    assert high.resource is not None
    assert high.resource.resource_type == "cost-anomaly-monitor"

    low = normalize_eventbridge_event(_anomaly_event(total_impact=2.5))
    assert low.severity is Severity.WARNING
    assert "total impact: USD 2.5." in low.summary

    boundary = normalize_eventbridge_event(_anomaly_event(total_impact=10))
    assert boundary.severity is Severity.CRITICAL


def test_cost_anomaly_custom_threshold_and_missing_optional_fields() -> None:
    event = normalize_eventbridge_event(
        _anomaly_event(total_impact=25.0), anomaly_critical_impact_usd=Decimal("50")
    )
    assert event.severity is Severity.WARNING
    assert event.details["impact"]["total_impact"] == 25.0

    raw = _anomaly_event(total_impact=None)
    del raw["detail"]["rootCauses"]
    del raw["detail"]["anomalyScore"]
    del raw["detail"]["anomalyDetailsLink"]
    raw["detail"]["monitorArn"] = None
    raw["resources"] = [f"arn:aws:ce::{ACCOUNT}:anomalymonitor/from-resources"]
    normalized = normalize_eventbridge_event(raw)
    assert normalized.severity is Severity.WARNING
    assert "total impact: not reported" in normalized.summary
    assert normalized.details["impact"]["total_impact"] is None
    assert normalized.details["anomaly_score"] is None
    assert normalized.details["root_causes"] == []
    assert normalized.resource is not None
    assert normalized.resource.arn == f"arn:aws:ce::{ACCOUNT}:anomalymonitor/from-resources"
    assert normalized.details["anomaly_details_link"] is None


def test_cost_anomaly_rejects_unsafe_link_and_missing_identifiers() -> None:
    for unsafe in (
        "http://console.aws.amazon.com/cost-management/home",
        "https://example.com/console",
        "https://console.aws.amazon.com/cost mgmt",
        None,
        123,
    ):
        event = normalize_eventbridge_event(_anomaly_event(link=unsafe))  # type: ignore[arg-type]
        assert event.details["anomaly_details_link"] is None

    raw = _anomaly_event()
    del raw["detail"]["anomalyId"]
    with pytest.raises(EventValidationError, match="anomalyId"):
        normalize_eventbridge_event(raw)

    raw = _anomaly_event()
    raw["detail"]["monitorArn"] = None
    raw["resources"] = []
    with pytest.raises(EventValidationError, match="monitorArn"):
        normalize_eventbridge_event(raw)


def test_cost_anomaly_handles_odd_optional_shapes() -> None:
    raw = _anomaly_event()
    raw["detail"]["impact"] = "not-a-mapping"
    raw["detail"]["anomalyScore"] = "not-a-mapping"
    raw["detail"]["rootCauses"] = [
        "not-a-mapping",
        {"linkedAccount": ACCOUNT, "impact": "not-a-mapping"},
        {"service": "Amazon EC2", "impact": {"contribution": 5.0}},
    ]
    raw["detail"]["accountId"] = None
    normalized = normalize_eventbridge_event(raw)
    assert normalized.severity is Severity.WARNING
    assert normalized.details["root_causes"][0]["service"] is None
    assert normalized.details["root_causes"][1]["contribution"] == 5.0
    assert normalized.account_id == ACCOUNT


def test_classify_anomaly_severity_helper() -> None:
    assert classify_anomaly_severity(10) is Severity.CRITICAL
    assert classify_anomaly_severity("10.5") is Severity.CRITICAL
    assert classify_anomaly_severity(Decimal("9.99")) is Severity.WARNING
    assert classify_anomaly_severity(None) is Severity.WARNING
    assert classify_anomaly_severity("not-a-number") is Severity.WARNING
    assert classify_anomaly_severity(True) is Severity.WARNING
    assert classify_anomaly_severity(25, critical_threshold_usd=Decimal("50")) is Severity.WARNING


# ---------------------------------------------------------------------------
# AWS Budgets notifications
# ---------------------------------------------------------------------------


def test_budget_raw_notification_normalization() -> None:
    event = normalize_budget_notification(_budget(), received_at=RECEIVED_AT)

    assert event.event_type == EVENT_BUDGET_THRESHOLD
    assert event.source == "aws.budgets"
    assert event.source == "aws.budgets"
    assert event.detail_type == "AWS Budgets Notification"
    assert event.severity is Severity.WARNING
    assert event.account_id == ACCOUNT
    assert event.region is None
    assert event.occurred_at == RECEIVED_AT
    assert event.details["occurred_at_source"] == "processing_time"
    assert event.title == "AWS Budget ACTUAL at 80%: monthly-cost-budget"
    assert "limit USD 5.0" in event.summary
    assert "actual spend USD 4.10" in event.summary
    assert "forecasted spend USD 5.50" in event.summary
    assert event.details["budget_limit"] == {"amount": "5.0", "unit": "USD"}
    assert event.details["actual_spend"] == {"amount": "4.10", "unit": "USD"}
    assert event.details["forecasted_spend"] == {"amount": "5.50", "unit": "USD"}
    assert event.resource is not None
    assert event.resource.resource_type == "aws-budget"
    assert event.resource.resource_id == "monthly-cost-budget"


def test_budget_sns_envelope_normalization() -> None:
    envelope = {
        "Type": "Notification",
        "MessageId": "20000000-0000-4000-8000-000000000001",
        "TopicArn": f"arn:aws:sns:{REGION}:{ACCOUNT}:cost-budgets",
        "Message": json.dumps(_budget()),
        "Timestamp": "2026-12-23T12:30:00Z",
    }
    event = normalize_payload(envelope, now=RECEIVED_AT)

    assert event.occurred_at == parse_utc("2026-12-23T12:30:00Z")
    assert event.details["occurred_at_source"] == "sns_envelope"
    assert event.event_id == "20000000-0000-4000-8000-000000000001"
    assert "20000000-0000-4000-8000-000000000001" in event.dedupe_key or len(event.dedupe_key) == 64

    # Source timestamp wins over the SNS envelope timestamp and processing time.
    with_source_ts = _budget(timestamp="2026-12-23T11:55:00Z")
    sourced = normalize_budget_notification(
        {
            **envelope,
            "Message": json.dumps(with_source_ts),
        },
        received_at=RECEIVED_AT,
    )
    assert sourced.occurred_at == parse_utc("2026-12-23T11:55:00Z")
    assert sourced.details["occurred_at_source"] == "source"

    no_timestamps = normalize_budget_notification(
        {"Type": "Notification", "MessageId": "m-1", "Message": _budget()},
        received_at=RECEIVED_AT,
    )
    assert no_timestamps.occurred_at == RECEIVED_AT
    assert no_timestamps.details["occurred_at_source"] == "processing_time"

    notification_timestamp = normalize_budget_notification(
        _budget(notificationTimestamp="2026-12-23T11:40:00Z"), received_at=None
    )
    assert notification_timestamp.occurred_at == parse_utc("2026-12-23T11:40:00Z")
    assert notification_timestamp.details["occurred_at_source"] == "source"


def test_budget_normalization_accepts_preencoded_sns_and_nested_envelopes() -> None:
    inner = json.dumps(_budget())
    nested_envelope = {
        "Type": "Notification",
        "MessageId": "outer",
        "Message": json.dumps({"Type": "Notification", "MessageId": "inner", "Message": inner}),
        "Timestamp": "2026-12-23T12:30:00Z",
    }
    event = normalize_payload(json.dumps(nested_envelope).encode("utf-8"))
    assert event.event_type == EVENT_BUDGET_THRESHOLD
    assert event.event_id == "inner"

    mapped_message = {
        "Type": "Notification",
        "MessageId": "mapped",
        "Message": _budget(),
    }
    event = normalize_sns_notification(mapped_message)
    assert event.event_type == EVENT_BUDGET_THRESHOLD


@pytest.mark.parametrize(
    ("notification_type", "threshold", "expected_severity"),
    [
        ("ACTUAL", 50, Severity.INFO),
        ("ACTUAL", 79.99, Severity.INFO),
        ("ACTUAL", 80, Severity.WARNING),
        ("ACTUAL", 99.5, Severity.WARNING),
        ("ACTUAL", 100, Severity.CRITICAL),
        ("ACTUAL", 150, Severity.CRITICAL),
        ("FORECASTED", 50, Severity.INFO),
        ("FORECASTED", 79.99, Severity.INFO),
        ("FORECASTED", 80, Severity.WARNING),
        ("FORECASTED", 100, Severity.WARNING),
        ("forecasted", 120, Severity.WARNING),
    ],
)
def test_budget_severity_thresholds(
    notification_type: str, threshold: float, expected_severity: Severity
) -> None:
    event = normalize_budget_notification(
        _budget(notificationType=notification_type, threshold=threshold)
    )
    assert event.severity is expected_severity


def test_budget_impact_and_score_string_numbers_are_parsed() -> None:
    event = normalize_eventbridge_event(_anomaly_event(total_impact="15.5"))
    assert event.severity is Severity.CRITICAL
    assert event.details["impact"]["total_impact"] == 15.5

    invalid_event = _anomaly_event()
    invalid_event["detail"]["impact"] = {"totalImpact": "NaN"}
    invalid_event["detail"]["anomalyScore"] = {"currentScore": "NaN", "maxScore": float("nan")}
    normalized = normalize_eventbridge_event(invalid_event)
    assert normalized.severity is Severity.WARNING
    assert normalized.details["impact"]["total_impact"] is None
    assert normalized.details["anomaly_score"] is None


def test_budget_source_timestamp_invalid_falls_back_to_processing_time() -> None:
    event = normalize_budget_notification(
        _budget(timestamp="not-a-timestamp"), received_at=RECEIVED_AT
    )
    assert event.occurred_at == RECEIVED_AT
    assert event.details["occurred_at_source"] == "processing_time"


def test_budget_missing_spend_values_are_not_fabricated() -> None:
    payload = _budget()
    del payload["actualSpend"]
    del payload["forecastedSpend"]
    event = normalize_budget_notification(payload, received_at=RECEIVED_AT)

    assert event.details["actual_spend"] is None
    assert event.details["forecasted_spend"] is None
    assert "actual spend" not in event.summary
    assert "forecasted spend" not in event.summary
    assert event.details["budget_limit"] == {"amount": "5.0", "unit": "USD"}

    partial = _budget(actualSpend=None, forecastedSpend={"amount": "3.0"})
    event = normalize_budget_notification(partial, received_at=RECEIVED_AT)
    assert event.details["actual_spend"] is None
    assert "forecasted spend 3.0" in event.summary


def test_budget_summary_formats_optional_money_shapes() -> None:
    event = normalize_budget_notification(
        _budget(actualSpend="4.10 USD", forecastedSpend={"amount": "5.50"}),
        received_at=RECEIVED_AT,
    )
    assert "actual spend 4.10 USD" in event.summary
    assert "forecasted spend 5.50" in event.summary

    event = normalize_budget_notification(
        _budget(actualSpend={"unit": "USD"}, forecastedSpend=12.5),
        received_at=RECEIVED_AT,
    )
    assert "actual spend not reported" in event.summary
    assert "forecasted spend 12.5" in event.summary

    event = normalize_budget_notification(_budget(budgetLimit=[]), received_at=RECEIVED_AT)
    assert "limit" not in event.summary


def test_budget_normalization_accepts_string_threshold_and_alternate_keys() -> None:
    event = normalize_budget_notification(
        {
            "budget_name": "alt-budget",
            "notification_type": "actual",
            "threshold": "85.5",
            "budget_limit": {"amount": "5", "unit": "USD"},
            "account_id": ACCOUNT,
            "timestamp": "2026-12-23T10:00:00Z",
        },
        received_at=RECEIVED_AT,
    )
    assert event.details["budget_name"] == "alt-budget"
    assert event.details["threshold"] == 85.5
    assert event.severity is Severity.WARNING
    assert event.account_id == ACCOUNT
    assert event.title == "AWS Budget ACTUAL at 85.5%: alt-budget"


def test_budget_tolerates_extra_fields_and_deterministic_dedupe() -> None:
    first = normalize_budget_notification(
        _budget(extraFutureField={"nested": [1, 2, 3]}), received_at=RECEIVED_AT
    )
    second = normalize_budget_notification(
        _budget(sourceTimestamp="different"), received_at=RECEIVED_AT
    )
    assert first.dedupe_key == second.dedupe_key

    with_later_clock = normalize_budget_notification(_budget(), received_at=RECEIVED_AT)
    assert first.dedupe_key == with_later_clock.dedupe_key


def test_budget_validation_errors() -> None:
    payload = _budget()
    del payload["budgetName"]
    with pytest.raises(EventValidationError, match="budgetName"):
        normalize_budget_notification(payload)

    payload_without_type = _budget()
    del payload_without_type["notificationType"]
    with pytest.raises(EventValidationError, match="notificationType"):
        normalize_budget_notification(payload_without_type)

    with pytest.raises(EventValidationError, match="notificationType"):
        normalize_budget_notification(_budget(notificationType="UNKNOWN"))

    with pytest.raises(EventValidationError, match="threshold"):
        normalize_budget_notification(_budget(threshold="NaN"))

    with pytest.raises(EventValidationError, match="threshold"):
        normalize_budget_notification(_budget(threshold={"amount": "80"}))

    with pytest.raises(EventValidationError, match="threshold"):
        normalize_budget_notification(_budget(threshold=[]))

    with pytest.raises(EventValidationError, match="threshold"):
        normalize_budget_notification(_budget(threshold="not-a-number"))

    with pytest.raises(EventValidationError, match="threshold"):
        normalize_budget_notification(_budget(threshold=None))

    with pytest.raises(EventValidationError, match="threshold"):
        normalize_budget_notification(_budget(threshold=True))

    with pytest.raises(UnsupportedEventError):
        normalize_budget_notification({"unrelated": "payload"})

    with pytest.raises(UnsupportedEventError):
        normalize_budget_notification(
            {"Type": "Notification", "MessageId": "m", "Message": '{"unrelated": true}'}
        )
    with pytest.raises(UnsupportedEventError):
        normalize_budget_notification(
            {"Type": "Notification", "MessageId": "m", "Message": json.dumps({"x": 1})}
        )


def test_sns_and_json_validation_errors() -> None:
    with pytest.raises(EventValidationError):
        normalize_sns_notification(["not", "a", "mapping"])  # type: ignore[arg-type]
    with pytest.raises(EventValidationError, match="Message"):
        normalize_sns_notification({"Type": "Notification", "MessageId": "m"})
    with pytest.raises(EventValidationError, match="Message"):
        normalize_sns_notification({"Type": "Notification", "Message": 123})
    with pytest.raises(EventValidationError):
        normalize_sns_notification({"Type": "Notification", "Message": "{bad json"})
    with pytest.raises(EventValidationError):
        normalize_sns_notification({"Type": "Notification", "Message": "[]"})

    with pytest.raises(EventValidationError):
        normalize_budget_notification(None)  # type: ignore[arg-type]
    with pytest.raises(EventValidationError):
        normalize_budget_notification("{bad json")
    with pytest.raises(EventValidationError):
        normalize_budget_notification(b"\xff\xfe")
    with pytest.raises(EventValidationError):
        normalize_budget_notification("[]")


def test_normalize_payload_dispatches_all_supported_shapes() -> None:
    eventbridge = normalize_payload(json.dumps(_asg_event()))
    assert eventbridge.event_type == EVENT_ASG_LAUNCH_SUCCESSFUL

    budget = normalize_payload(json.dumps(_budget()), now=RECEIVED_AT)
    assert budget.event_type == EVENT_BUDGET_THRESHOLD

    envelope = normalize_payload(
        {
            "Type": "Notification",
            "MessageId": "m-1",
            "Message": json.dumps(_budget()),
            "Timestamp": "2026-12-23T12:30:00Z",
        }
    )
    assert envelope.event_type == EVENT_BUDGET_THRESHOLD

    with pytest.raises(UnsupportedEventError):
        normalize_payload({"unrelated": True})
    with pytest.raises(EventValidationError):
        normalize_payload(["not", "valid"])


# ---------------------------------------------------------------------------
# Dedupe keys and build_alert
# ---------------------------------------------------------------------------


def test_dedupe_keys_are_deterministic_and_event_specific() -> None:
    first = normalize_eventbridge_event(_asg_event())
    second = normalize_eventbridge_event(copy.deepcopy(_asg_event()))
    assert first.dedupe_key == second.dedupe_key

    changed_instance = _asg_event(detail={"EC2InstanceId": "i-other"})
    third = normalize_eventbridge_event(changed_instance)
    assert first.dedupe_key != third.dedupe_key

    launch = normalize_eventbridge_event(_asg_event())
    terminate = normalize_eventbridge_event(_asg_event("EC2 Instance Terminate Successful"))
    assert launch.dedupe_key != terminate.dedupe_key


def test_build_alert_preserves_event_fields_and_adds_links() -> None:
    event = normalize_eventbridge_event(_anomaly_event(link="https://console.aws.amazon.com/cost"))
    alert = build_alert(
        event,
        alert_id="alert-123",
        tags={"Environment": "prod", "Bad": 42},  # type: ignore[dict-item]
        enrichment_status=EnrichmentStatus.PARTIAL,
        links=["https://console.aws.amazon.com/ec2", "https://console.aws.amazon.com/cost"],
    )

    assert alert.schema_version == "1.0"
    assert alert.alert_id == "alert-123"
    assert alert.dedupe_key == event.dedupe_key
    assert alert.event_type == EVENT_COST_ANOMALY
    assert alert.source == "aws.ce"
    assert alert.severity is Severity.CRITICAL
    assert alert.title == event.title
    assert alert.summary == event.summary
    assert alert.occurred_at == event.occurred_at
    assert alert.account_id == ACCOUNT
    assert alert.region == "us-east-1"
    assert alert.resource == event.resource
    assert alert.tags == {"Environment": "prod"}
    assert alert.enrichment_status is EnrichmentStatus.PARTIAL
    assert alert.links == (
        "https://console.aws.amazon.com/ec2",
        "https://console.aws.amazon.com/cost",
    )

    # build_alert deep-copies details and the resulting alert round-trips.
    alert.details["root_causes"].clear()
    assert event.details["root_causes"]
    restored = type(alert).from_json(alert.to_json())
    assert restored == alert


def test_build_alert_defaults_generate_unique_ids() -> None:
    event = normalize_eventbridge_event(_asg_event())
    first = build_alert(event)
    second = build_alert(event)
    assert first.alert_id
    assert second.alert_id
    assert first.alert_id != second.alert_id
    assert first.enrichment_status is EnrichmentStatus.SKIPPED
    assert first.links == ()
    assert first.tags == {}
