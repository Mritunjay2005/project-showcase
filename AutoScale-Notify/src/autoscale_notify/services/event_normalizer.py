"""Pure normalization and severity classification for AutoScale Notify events.

Supported inputs:
- EventBridge events from ``aws.autoscaling`` (service events and CloudTrail API
  calls), ``aws.ec2``, ``aws.cloudwatch`` and ``aws.ce``.
- AWS Budgets notification JSON, raw or wrapped in an SNS notification envelope.

Normalizers are tolerant of extra fields, strict about required fields, and
never fabricate values that are absent from the source event.
"""

from __future__ import annotations

import copy
import hashlib
import json
import math
import uuid
from collections.abc import Mapping, Sequence
from datetime import UTC, datetime
from decimal import Decimal, InvalidOperation
from typing import Any

from autoscale_notify.models.alerts import (
    ALERT_SCHEMA_VERSION,
    Alert,
    EnrichmentStatus,
    ResourceRef,
    Severity,
    format_utc,
    parse_utc,
)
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
    NormalizedEvent,
)
from autoscale_notify.utils.errors import (
    EventValidationError,
    UnsupportedEventError,
)

DEFAULT_ANOMALY_CRITICAL_IMPACT_USD = Decimal("10")
BUDGET_WARNING_THRESHOLD_PERCENT = Decimal("80")
BUDGET_CRITICAL_THRESHOLD_PERCENT = Decimal("100")

# Raw payload can be a JSON string/bytes or an already-decoded mapping.
RawPayload = str | bytes | bytearray | Mapping[str, Any]

_ASG_SCALING_EVENTS: dict[str, tuple[str, Severity, str]] = {
    "EC2 Instance Launch Successful": (
        EVENT_ASG_LAUNCH_SUCCESSFUL,
        Severity.INFO,
        "ASG instance launched",
    ),
    "EC2 Instance Launch Unsuccessful": (
        EVENT_ASG_LAUNCH_UNSUCCESSFUL,
        Severity.WARNING,
        "ASG instance launch failed",
    ),
    "EC2 Instance Terminate Successful": (
        EVENT_ASG_TERMINATE_SUCCESSFUL,
        Severity.INFO,
        "ASG instance terminated",
    ),
    "EC2 Instance Terminate Unsuccessful": (
        EVENT_ASG_TERMINATE_UNSUCCESSFUL,
        Severity.WARNING,
        "ASG instance termination failed",
    ),
}

_INSTANCE_REFRESH_EVENTS: dict[str, tuple[str, Severity, str]] = {
    "EC2 Auto Scaling Instance Refresh Started": (
        EVENT_ASG_REFRESH_STARTED,
        Severity.INFO,
        "started",
    ),
    "EC2 Auto Scaling Instance Refresh Checkpoint Reached": (
        EVENT_ASG_REFRESH_CHECKPOINT_REACHED,
        Severity.INFO,
        "checkpoint reached",
    ),
    "EC2 Auto Scaling Instance Refresh Started Baking": (
        EVENT_ASG_REFRESH_STARTED_BAKING,
        Severity.INFO,
        "started baking",
    ),
    "EC2 Auto Scaling Instance Refresh Succeeded": (
        EVENT_ASG_REFRESH_SUCCEEDED,
        Severity.INFO,
        "succeeded",
    ),
    "EC2 Auto Scaling Instance Refresh Failed": (
        EVENT_ASG_REFRESH_FAILED,
        Severity.CRITICAL,
        "failed",
    ),
    "EC2 Auto Scaling Instance Refresh Cancelled": (
        EVENT_ASG_REFRESH_CANCELLED,
        Severity.WARNING,
        "cancelled",
    ),
    "EC2 Auto Scaling Instance Refresh Rollback Started": (
        EVENT_ASG_REFRESH_ROLLBACK_STARTED,
        Severity.WARNING,
        "rollback started",
    ),
    "EC2 Auto Scaling Instance Refresh Rollback Succeeded": (
        EVENT_ASG_REFRESH_ROLLBACK_SUCCEEDED,
        Severity.WARNING,
        "rollback succeeded",
    ),
    "EC2 Auto Scaling Instance Refresh Rollback Failed": (
        EVENT_ASG_REFRESH_ROLLBACK_FAILED,
        Severity.CRITICAL,
        "rollback failed",
    ),
}

# Mutating Auto Scaling API calls worth alerting on (keep in sync with the
# EventBridge rule allowlist). Read-only Describe*/PredictiveScaling* calls are
# intentionally excluded.
MUTATING_ASG_API_CALLS: frozenset[str] = frozenset(
    {
        "SetDesiredCapacity",
        "ExecutePolicy",
        "UpdateAutoScalingGroup",
        "StartInstanceRefresh",
        "RollbackInstanceRefresh",
        "CancelInstanceRefresh",
        "CompleteLifecycleAction",
        "AttachInstances",
        "DetachInstances",
        "EnterStandby",
        "ExitStandby",
        "TerminateInstanceInAutoScalingGroup",
        "PutScalingPolicy",
        "DeleteScalingPolicy",
        "SuspendProcesses",
        "ResumeProcesses",
    }
)

_SAFE_REQUEST_PARAMETER_KEYS: tuple[str, ...] = (
    "autoScalingGroupName",
    "instanceId",
    "desiredCapacity",
    "minSize",
    "maxSize",
    "honorCooldown",
    "shouldDecrementDesiredCapacity",
    "lifecycleHookName",
    "lifecycleActionResult",
    "scalingPolicyName",
    "scalingPolicyARN",
    "healthCheckType",
    "defaultCooldown",
    "availabilityZones",
    "forceDelete",
)

_SAFE_USER_IDENTITY_KEYS: tuple[str, ...] = ("type", "arn", "userName", "invokedBy")

_ALARM_STATES: frozenset[str] = frozenset({"ALARM", "OK", "INSUFFICIENT_DATA"})


# ---------------------------------------------------------------------------
# Generic helpers
# ---------------------------------------------------------------------------


def _dedupe_key(event_type: str, parts: Mapping[str, Any]) -> str:
    canonical = json.dumps(
        {"event_type": event_type, **parts},
        sort_keys=True,
        separators=(",", ":"),
        default=str,
    )
    return hashlib.sha256(canonical.encode("utf-8")).hexdigest()


def _truncate(text: str, limit: int) -> str:
    if limit <= 3 or len(text) <= limit:
        return text
    return f"{text[: limit - 3].rstrip()}..."


def _require_mapping(parent: Mapping[str, Any], key: str, context: str) -> Mapping[str, Any]:
    value = parent.get(key)
    if not isinstance(value, Mapping):
        raise EventValidationError(f"Missing or invalid object at '{context}.{key}'")
    return value


def _require_str(mapping: Mapping[str, Any], key: str, context: str) -> str:
    value = mapping.get(key)
    if not isinstance(value, str) or not value.strip():
        raise EventValidationError(f"Missing or invalid string at '{context}.{key}'")
    return value.strip()


def _optional_str(mapping: Mapping[str, Any], key: str) -> str | None:
    value = mapping.get(key)
    if isinstance(value, str):
        stripped = value.strip()
        return stripped or None
    return None


def _first_str(mapping: Mapping[str, Any], keys: Sequence[str]) -> str | None:
    for key in keys:
        value = _optional_str(mapping, key)
        if value is not None:
            return value
    return None


def _first_present(mapping: Mapping[str, Any], keys: Sequence[str]) -> Any:
    for key in keys:
        if key in mapping:
            return mapping[key]
    return None


def _optional_int(mapping: Mapping[str, Any], key: str) -> int | None:
    value = mapping.get(key)
    if isinstance(value, bool) or value is None:
        return None
    if isinstance(value, int):
        return value
    if isinstance(value, float):
        return int(value) if value.is_integer() else None
    if isinstance(value, str):
        try:
            return int(value.strip())
        except ValueError:
            return None
    return None


def _optional_number(mapping: Mapping[str, Any], key: str) -> int | float | None:
    value = mapping.get(key)
    if isinstance(value, bool) or value is None:
        return None
    if isinstance(value, int):
        return value
    if isinstance(value, float):
        return value if math.isfinite(value) else None
    if isinstance(value, str):
        decimal_value = _decimal_from_number(value)
        if decimal_value is not None:
            return float(decimal_value)
    return None


def _decimal_from_number(value: Any) -> Decimal | None:
    if isinstance(value, bool) or value is None:
        return None
    if isinstance(value, int | float):
        try:
            parsed = Decimal(str(value))
        except InvalidOperation:
            return None
    elif isinstance(value, str):
        text = value.strip()
        if not text:
            return None
        try:
            parsed = Decimal(text)
        except InvalidOperation:
            return None
    else:
        return None
    return parsed if parsed.is_finite() else None


def _parse_event_time(value: Any, context: str) -> datetime:
    if not isinstance(value, str) or not value.strip():
        raise EventValidationError(f"Missing or invalid timestamp at '{context}'")
    try:
        return parse_utc(value)
    except ValueError as exc:
        raise EventValidationError(f"Missing or invalid timestamp at '{context}'") from exc


def _optional_timestamp(mapping: Mapping[str, Any], key: str) -> datetime | None:
    value = mapping.get(key)
    if isinstance(value, str) and value.strip():
        try:
            return parse_utc(value)
        except ValueError:
            return None
    return None


def _format_decimal(value: Decimal) -> str:
    if value == value.to_integral_value():
        return str(int(value))
    return format(value.normalize(), "f")


def _format_money(value: Any) -> str | None:
    if value is None:
        return None
    if isinstance(value, Mapping):
        amount = value.get("amount")
        unit = value.get("unit")
        if amount is None:
            return None
        amount_text = str(amount)
        if isinstance(unit, str) and unit:
            return f"{unit} {amount_text}"
        return amount_text
    if isinstance(value, str | int | float) and not isinstance(value, bool):
        return str(value)
    return None


def _resource_arns(event: Mapping[str, Any]) -> tuple[str, ...]:
    resources = event.get("resources")
    if not isinstance(resources, list | tuple):
        return ()
    return tuple(item for item in resources if isinstance(item, str) and item.strip())


def _asg_arn_from_resources(resource_arns: Sequence[str]) -> str | None:
    for arn in resource_arns:
        if ":autoScalingGroup:" in arn:
            return arn
    return None


def _parse_json_object(payload: str | bytes | bytearray | Mapping[str, Any]) -> dict[str, Any]:
    if isinstance(payload, Mapping):
        return dict(payload)
    if isinstance(payload, bytes | bytearray):
        try:
            text = bytes(payload).decode("utf-8")
        except UnicodeDecodeError as exc:
            raise EventValidationError("Payload is not valid UTF-8 JSON") from exc
    elif isinstance(payload, str):
        text = payload
    else:
        raise EventValidationError("Payload must be a JSON string, bytes or object")
    try:
        decoded = json.loads(text)
    except json.JSONDecodeError as exc:
        raise EventValidationError("Payload is not valid JSON") from exc
    if not isinstance(decoded, Mapping):
        raise EventValidationError("Payload must be a JSON object")
    return dict(decoded)


def _is_sns_envelope(data: Mapping[str, Any]) -> bool:
    notification_type = data.get("Type")
    return (
        isinstance(notification_type, str)
        and notification_type.strip().lower() == "notification"
        and "Message" in data
    )


_BUDGET_MARKER_KEYS: tuple[str, ...] = (
    "budgetName",
    "budget_name",
    "notificationType",
    "notification_type",
    "budgetType",
    "budget_type",
    "budgetLimit",
    "budget_limit",
    "awsAccountId",
    "account_id",
)


def _looks_like_budget_payload(data: Mapping[str, Any]) -> bool:
    return any(key in data for key in _BUDGET_MARKER_KEYS)


# ---------------------------------------------------------------------------
# Auto Scaling service events
# ---------------------------------------------------------------------------


def _normalize_asg_scaling_event(
    *,
    detail: Mapping[str, Any],
    detail_type: str,
    event_type: str,
    severity: Severity,
    title_prefix: str,
    occurred_at: datetime,
    account_id: str | None,
    region: str | None,
    event_id: str | None,
    resource_arns: Sequence[str],
) -> NormalizedEvent:
    asg_name = _require_str(detail, "AutoScalingGroupName", "detail")
    instance_id = _require_str(detail, "EC2InstanceId", "detail")
    details_map = detail.get("Details")
    details_mapping: Mapping[str, Any] = details_map if isinstance(details_map, Mapping) else {}

    status_message = _optional_str(detail, "StatusMessage")
    details: dict[str, Any] = {
        "asg_name": asg_name,
        "instance_id": instance_id,
        "activity_id": _optional_str(detail, "ActivityId"),
        "status_code": _optional_str(detail, "StatusCode"),
        "description": _optional_str(detail, "Description"),
        "status_message": status_message,
        "cause": _optional_str(detail, "Cause"),
        "origin": _optional_str(detail, "Origin"),
        "destination": _optional_str(detail, "Destination"),
        "availability_zone": _optional_str(details_mapping, "Availability Zone"),
        "subnet_id": _optional_str(details_mapping, "Subnet ID"),
        "start_time": _optional_str(detail, "StartTime"),
        "end_time": _optional_str(detail, "EndTime"),
        "request_id": _optional_str(detail, "RequestId"),
    }

    summary = f"{detail_type} for instance {instance_id} in Auto Scaling group {asg_name}."
    if status_message:
        summary = f"{summary} {status_message}"
    if details["destination"] == "WarmPool":
        summary = f"{summary} Destination: WarmPool."

    resource = ResourceRef(
        arn=_asg_arn_from_resources(resource_arns),
        resource_id=asg_name,
        name=asg_name,
        resource_type="auto-scaling-group",
    )
    return NormalizedEvent(
        event_type=event_type,
        source="aws.autoscaling",
        detail_type=detail_type,
        account_id=account_id,
        region=region,
        occurred_at=occurred_at,
        severity=severity,
        title=_truncate(f"{title_prefix}: {asg_name} ({instance_id})", 120),
        summary=_truncate(summary, 300),
        dedupe_key=_dedupe_key(
            event_type,
            {
                "account_id": account_id,
                "region": region,
                "event_id": event_id,
                "detail_type": detail_type,
                "asg_name": asg_name,
                "instance_id": instance_id,
                "activity_id": details["activity_id"],
                "time": format_utc(occurred_at),
            },
        ),
        event_id=event_id,
        resource=resource,
        details=details,
    )


def _normalize_asg_lifecycle_event(
    *,
    detail: Mapping[str, Any],
    detail_type: str,
    occurred_at: datetime,
    account_id: str | None,
    region: str | None,
    event_id: str | None,
    resource_arns: Sequence[str],
) -> NormalizedEvent:
    asg_name = _require_str(detail, "AutoScalingGroupName", "detail")
    instance_id = _require_str(detail, "EC2InstanceId", "detail")
    transition = _require_str(detail, "LifecycleTransition", "detail")
    is_launch = detail_type == "EC2 Instance-launch Lifecycle Action"
    event_type = EVENT_ASG_LIFECYCLE_LAUNCH if is_launch else EVENT_ASG_LIFECYCLE_TERMINATE
    label = "launch" if is_launch else "terminate"
    hook_name = _optional_str(detail, "LifecycleHookName")
    # LifecycleActionToken and NotificationMetadata are deliberately excluded:
    # the token can authorize CompleteLifecycleAction and metadata is free-form
    # user input that may contain sensitive values.
    details: dict[str, Any] = {
        "asg_name": asg_name,
        "instance_id": instance_id,
        "lifecycle_transition": transition,
        "lifecycle_hook_name": hook_name,
        "origin": _optional_str(detail, "Origin"),
        "destination": _optional_str(detail, "Destination"),
        "action": _optional_str(detail, "Action"),
    }
    summary = (
        f"Instance {instance_id} entered lifecycle transition {transition} "
        f"in Auto Scaling group {asg_name}."
    )
    if hook_name:
        summary = f"{summary} Lifecycle hook: {hook_name}."
    resource = ResourceRef(
        arn=_asg_arn_from_resources(resource_arns),
        resource_id=asg_name,
        name=asg_name,
        resource_type="auto-scaling-group",
    )
    return NormalizedEvent(
        event_type=event_type,
        source="aws.autoscaling",
        detail_type=detail_type,
        account_id=account_id,
        region=region,
        occurred_at=occurred_at,
        severity=Severity.INFO,
        title=_truncate(f"ASG {label} lifecycle action: {asg_name} ({instance_id})", 120),
        summary=_truncate(summary, 300),
        dedupe_key=_dedupe_key(
            event_type,
            {
                "account_id": account_id,
                "region": region,
                "event_id": event_id,
                "detail_type": detail_type,
                "asg_name": asg_name,
                "instance_id": instance_id,
                "transition": transition,
                "time": format_utc(occurred_at),
            },
        ),
        event_id=event_id,
        resource=resource,
        details=details,
    )


def _normalize_instance_refresh_event(
    *,
    detail: Mapping[str, Any],
    detail_type: str,
    event_type: str,
    severity: Severity,
    label: str,
    occurred_at: datetime,
    account_id: str | None,
    region: str | None,
    event_id: str | None,
    resource_arns: Sequence[str],
) -> NormalizedEvent:
    asg_name = _require_str(detail, "AutoScalingGroupName", "detail")
    refresh_id = _require_str(detail, "InstanceRefreshId", "detail")
    checkpoint_percentage = _optional_int(detail, "CheckpointPercentage")
    checkpoint_delay = _optional_int(detail, "CheckpointDelay")
    details: dict[str, Any] = {
        "asg_name": asg_name,
        "instance_refresh_id": refresh_id,
        "checkpoint_percentage": checkpoint_percentage,
        "checkpoint_delay": checkpoint_delay,
    }
    summary = f"Instance refresh {refresh_id} for Auto Scaling group {asg_name}: {label}."
    if checkpoint_percentage is not None:
        summary = f"{summary} Checkpoint: {checkpoint_percentage}%."
    if checkpoint_delay is not None:
        summary = f"{summary} Checkpoint delay: {checkpoint_delay}s."

    resource = ResourceRef(
        arn=_asg_arn_from_resources(resource_arns),
        resource_id=asg_name,
        name=asg_name,
        resource_type="auto-scaling-group",
    )
    return NormalizedEvent(
        event_type=event_type,
        source="aws.autoscaling",
        detail_type=detail_type,
        account_id=account_id,
        region=region,
        occurred_at=occurred_at,
        severity=severity,
        title=_truncate(f"ASG instance refresh {label}: {asg_name}", 120),
        summary=_truncate(summary, 300),
        dedupe_key=_dedupe_key(
            event_type,
            {
                "account_id": account_id,
                "region": region,
                "event_id": event_id,
                "detail_type": detail_type,
                "asg_name": asg_name,
                "instance_refresh_id": refresh_id,
                "time": format_utc(occurred_at),
            },
        ),
        event_id=event_id,
        resource=resource,
        details=details,
    )


def _extract_safe_request_parameters(detail: Mapping[str, Any]) -> dict[str, Any]:
    request_parameters = detail.get("requestParameters")
    if not isinstance(request_parameters, Mapping):
        return {}
    extracted: dict[str, Any] = {}
    for key in _SAFE_REQUEST_PARAMETER_KEYS:
        if key not in request_parameters:
            continue
        value = request_parameters[key]
        if value is None:
            continue
        if isinstance(value, bool | int | float | str):
            extracted[key] = value
        elif isinstance(value, list | tuple) and all(isinstance(item, str) for item in value):
            extracted[key] = list(value)
    return extracted


def _normalize_asg_api_call(
    *,
    detail: Mapping[str, Any],
    detail_type: str,
    occurred_at: datetime,
    account_id: str | None,
    region: str | None,
    event_id: str | None,
) -> NormalizedEvent:
    event_source = _require_str(detail, "eventSource", "detail")
    if event_source != "autoscaling.amazonaws.com":
        raise UnsupportedEventError(
            f"Unsupported CloudTrail eventSource for Auto Scaling: {event_source!r}"
        )
    event_name = _require_str(detail, "eventName", "detail")
    if event_name not in MUTATING_ASG_API_CALLS:
        raise UnsupportedEventError(f"Unsupported Auto Scaling API call: {event_name!r}")

    request_parameters = _extract_safe_request_parameters(detail)
    user_identity_raw = detail.get("userIdentity")
    user_identity: dict[str, str] | None = None
    if isinstance(user_identity_raw, Mapping):
        extracted_identity: dict[str, str] = {}
        for key in _SAFE_USER_IDENTITY_KEYS:
            value = user_identity_raw.get(key)
            if isinstance(value, str) and value.strip():
                extracted_identity[key] = value.strip()
        if extracted_identity:
            user_identity = extracted_identity

    asg_name = request_parameters.get("autoScalingGroupName")
    if not isinstance(asg_name, str) or not asg_name:
        asg_name = None
    instance_id = request_parameters.get("instanceId")
    if not isinstance(instance_id, str) or not instance_id:
        instance_id = None

    details: dict[str, Any] = {
        "event_name": event_name,
        "event_source": event_source,
        "request_parameters": request_parameters,
        "user_identity": user_identity,
        "request_id": _optional_str(detail, "requestID"),
        "event_time": _optional_str(detail, "eventTime"),
    }
    resource = (
        ResourceRef(
            resource_id=asg_name,
            name=asg_name,
            resource_type="auto-scaling-group",
        )
        if asg_name is not None
        else None
    )
    title = f"Auto Scaling API call: {event_name}"
    if asg_name:
        title = f"{title} ({asg_name})"
    summary = f"Auto Scaling API {event_name} was called"
    if asg_name:
        summary = f"{summary} on Auto Scaling group {asg_name}"
    if user_identity is not None:
        actor = (
            user_identity.get("arn")
            or user_identity.get("userName")
            or user_identity.get("invokedBy")
        )
        if actor:
            summary = f"{summary} by {actor}"

    return NormalizedEvent(
        event_type=EVENT_ASG_API_CALL,
        source="aws.autoscaling",
        detail_type=detail_type,
        account_id=account_id,
        region=region,
        occurred_at=occurred_at,
        severity=Severity.INFO,
        title=_truncate(title, 120),
        summary=_truncate(f"{summary}.", 300),
        dedupe_key=_dedupe_key(
            EVENT_ASG_API_CALL,
            {
                "account_id": account_id,
                "region": region,
                "event_id": event_id,
                "event_id_detail": _optional_str(detail, "eventID"),
                "event_name": event_name,
                "asg_name": asg_name,
                "instance_id": instance_id,
                "time": format_utc(occurred_at),
            },
        ),
        event_id=event_id,
        resource=resource,
        details=details,
    )


# ---------------------------------------------------------------------------
# EC2, CloudWatch, Cost Anomaly Detection
# ---------------------------------------------------------------------------


def _normalize_ec2_state_change(
    *,
    detail: Mapping[str, Any],
    detail_type: str,
    occurred_at: datetime,
    account_id: str | None,
    region: str | None,
    event_id: str | None,
    resource_arns: Sequence[str],
) -> NormalizedEvent:
    instance_id = _require_str(detail, "instance-id", "detail")
    state_raw = _require_str(detail, "state", "detail")
    state = state_raw.lower()
    severity = Severity.WARNING if state == "stopped" else Severity.INFO
    arn = resource_arns[0] if resource_arns else None
    details: dict[str, Any] = {
        "instance_id": instance_id,
        "state": state,
    }
    return NormalizedEvent(
        event_type=EVENT_EC2_STATE_CHANGE,
        source="aws.ec2",
        detail_type=detail_type,
        account_id=account_id,
        region=region,
        occurred_at=occurred_at,
        severity=severity,
        title=_truncate(f"EC2 instance {state}: {instance_id}", 120),
        summary=_truncate(f"EC2 instance {instance_id} changed state to {state}.", 300),
        dedupe_key=_dedupe_key(
            EVENT_EC2_STATE_CHANGE,
            {
                "account_id": account_id,
                "region": region,
                "event_id": event_id,
                "instance_id": instance_id,
                "state": state,
                "time": format_utc(occurred_at),
            },
        ),
        event_id=event_id,
        resource=ResourceRef(
            arn=arn,
            resource_id=instance_id,
            name=instance_id,
            resource_type="ec2-instance",
        ),
        details=details,
    )


def _normalize_cloudwatch_alarm_state_change(
    *,
    detail: Mapping[str, Any],
    detail_type: str,
    occurred_at: datetime,
    account_id: str | None,
    region: str | None,
    event_id: str | None,
    resource_arns: Sequence[str],
) -> NormalizedEvent:
    alarm_name = _require_str(detail, "alarmName", "detail")
    state_obj = _require_mapping(detail, "state", "detail")
    state_value = _require_str(state_obj, "value", "detail.state").upper()
    if state_value not in _ALARM_STATES:
        raise EventValidationError(
            "Invalid 'detail.state.value': expected ALARM, OK or INSUFFICIENT_DATA"
        )

    previous_obj = detail.get("previousState")
    previous_value: str | None = None
    previous_reason: str | None = None
    previous_timestamp: str | None = None
    if isinstance(previous_obj, Mapping):
        raw_previous = _optional_str(previous_obj, "value")
        previous_value = raw_previous.upper() if raw_previous else None
        previous_reason = _optional_str(previous_obj, "reason")
        parsed_previous_timestamp = _optional_timestamp(previous_obj, "timestamp")
        previous_timestamp = (
            format_utc(parsed_previous_timestamp) if parsed_previous_timestamp is not None else None
        )

    state_reason = _optional_str(state_obj, "reason")
    parsed_state_timestamp = _optional_timestamp(state_obj, "timestamp")
    state_timestamp = format_utc(parsed_state_timestamp) if parsed_state_timestamp else None

    configuration = detail.get("configuration")
    configuration_mapping: Mapping[str, Any] = (
        configuration if isinstance(configuration, Mapping) else {}
    )
    alarm_tags_raw = detail.get("alarmTags")
    alarm_tags: dict[str, str] | None = None
    if isinstance(alarm_tags_raw, Mapping):
        alarm_tags = {
            str(key): str(value)
            for key, value in alarm_tags_raw.items()
            if isinstance(key, str) and isinstance(value, str)
        }

    severity = {
        "ALARM": Severity.CRITICAL,
        "INSUFFICIENT_DATA": Severity.WARNING,
        "OK": Severity.INFO,
    }[state_value]

    details: dict[str, Any] = {
        "alarm_name": alarm_name,
        "state": state_value,
        "previous_state": previous_value,
        "state_reason": state_reason,
        "previous_state_reason": previous_reason,
        "state_timestamp": state_timestamp,
        "previous_state_timestamp": previous_timestamp,
        "configuration_description": _optional_str(configuration_mapping, "description"),
        "alarm_rule": _optional_str(configuration_mapping, "alarmRule"),
        "alarm_tags": alarm_tags,
    }

    summary = f"CloudWatch alarm {alarm_name} is now {state_value}"
    if previous_value:
        summary = f"{summary} (previously {previous_value})"
    summary = (
        f"{summary}: {_truncate(state_reason, 220).rstrip('.')}." if state_reason else f"{summary}."
    )

    arn = resource_arns[0] if resource_arns else None
    return NormalizedEvent(
        event_type=EVENT_ALARM_STATE_CHANGE,
        source="aws.cloudwatch",
        detail_type=detail_type,
        account_id=account_id,
        region=region,
        occurred_at=occurred_at,
        severity=severity,
        title=_truncate(f"CloudWatch alarm {state_value}: {alarm_name}", 120),
        summary=_truncate(summary, 300),
        dedupe_key=_dedupe_key(
            EVENT_ALARM_STATE_CHANGE,
            {
                "account_id": account_id,
                "region": region,
                "event_id": event_id,
                "alarm_name": alarm_name,
                "state": state_value,
                "previous_state": previous_value,
                "state_timestamp": state_timestamp or format_utc(occurred_at),
            },
        ),
        event_id=event_id,
        resource=ResourceRef(
            arn=arn,
            resource_id=alarm_name,
            name=alarm_name,
            resource_type="cloudwatch-alarm",
        ),
        details=details,
    )


def _safe_console_link(value: Any) -> str | None:
    if not isinstance(value, str):
        return None
    link = value.strip()
    if not link.startswith("https://console.aws.amazon.com/"):
        return None
    if any(char.isspace() for char in link):
        return None
    return link


def _normalize_cost_anomaly(
    *,
    detail: Mapping[str, Any],
    detail_type: str,
    occurred_at: datetime,
    account_id: str | None,
    region: str | None,
    event_id: str | None,
    resource_arns: Sequence[str],
    anomaly_critical_impact_usd: Decimal,
) -> NormalizedEvent:
    anomaly_id = _require_str(detail, "anomalyId", "detail")
    monitor_arn = _optional_str(detail, "monitorArn") or (
        resource_arns[0] if resource_arns else None
    )
    if monitor_arn is None:
        raise EventValidationError("Missing or invalid 'monitorArn' in anomaly event")
    monitor_name = _optional_str(detail, "monitorName")

    impact_raw = detail.get("impact")
    impact_mapping: Mapping[str, Any] = impact_raw if isinstance(impact_raw, Mapping) else {}
    total_impact = _optional_number(impact_mapping, "totalImpact")
    total_impact_decimal = _decimal_from_number(total_impact)
    if total_impact_decimal is not None and total_impact_decimal >= anomaly_critical_impact_usd:
        severity = Severity.CRITICAL
    else:
        severity = Severity.WARNING

    score_raw = detail.get("anomalyScore")
    score_mapping: Mapping[str, Any] = score_raw if isinstance(score_raw, Mapping) else {}
    current_score = _optional_number(score_mapping, "currentScore")
    max_score = _optional_number(score_mapping, "maxScore")

    root_causes: list[dict[str, Any]] = []
    raw_root_causes = detail.get("rootCauses")
    if isinstance(raw_root_causes, list | tuple):
        for item in raw_root_causes:
            if not isinstance(item, Mapping):
                continue
            item_impact = item.get("impact")
            contribution = (
                _optional_number(item_impact, "contribution")
                if isinstance(item_impact, Mapping)
                else None
            )
            root_causes.append(
                {
                    "linked_account": _optional_str(item, "linkedAccount"),
                    "linked_account_name": _optional_str(item, "linkedAccountName"),
                    "region": _optional_str(item, "region"),
                    "service": _optional_str(item, "service"),
                    "usage_type": _optional_str(item, "usageType"),
                    "contribution": contribution,
                }
            )

    anomaly_details_link = _safe_console_link(detail.get("anomalyDetailsLink"))

    details: dict[str, Any] = {
        "anomaly_id": anomaly_id,
        "account_name": _optional_str(detail, "accountName"),
        "account_id": _optional_str(detail, "accountId"),
        "monitor_arn": monitor_arn,
        "monitor_name": monitor_name,
        "dimension_value": _optional_str(detail, "dimensionValue"),
        "anomaly_start_date": _optional_str(detail, "anomalyStartDate"),
        "anomaly_end_date": _optional_str(detail, "anomalyEndDate"),
        "anomaly_score": (
            {"current_score": current_score, "max_score": max_score}
            if current_score is not None or max_score is not None
            else None
        ),
        "impact": {
            "total_impact": total_impact,
            "total_impact_percentage": _optional_number(impact_mapping, "totalImpactPercentage"),
            "total_actual_spend": _optional_number(impact_mapping, "totalActualSpend"),
            "total_expected_spend": _optional_number(impact_mapping, "totalExpectedSpend"),
            "max_impact": _optional_number(impact_mapping, "maxImpact"),
        },
        "root_causes": root_causes,
        "feedback": _optional_str(detail, "feedback"),
        "anomaly_details_link": anomaly_details_link,
    }

    impact_text = (
        f"USD {_format_decimal(total_impact_decimal)}"
        if total_impact_decimal is not None
        else "not reported"
    )
    summary = f"Cost anomaly {anomaly_id} detected"
    if details["dimension_value"]:
        summary = f"{summary} for {details['dimension_value']}"
    if monitor_name:
        summary = f"{summary} (monitor {monitor_name})"
    summary = f"{summary}; total impact: {impact_text}."

    return NormalizedEvent(
        event_type=EVENT_COST_ANOMALY,
        source="aws.ce",
        detail_type=detail_type,
        account_id=account_id or details["account_id"],
        region=region,
        occurred_at=occurred_at,
        severity=severity,
        title=_truncate(
            f"Cost anomaly detected: {monitor_name or details['dimension_value'] or anomaly_id}",
            120,
        ),
        summary=_truncate(summary, 300),
        dedupe_key=_dedupe_key(
            EVENT_COST_ANOMALY,
            {
                "account_id": account_id or details["account_id"],
                "region": region,
                "event_id": event_id,
                "anomaly_id": anomaly_id,
                "monitor_arn": monitor_arn,
                "anomaly_start_date": details["anomaly_start_date"],
                "anomaly_end_date": details["anomaly_end_date"],
            },
        ),
        event_id=event_id,
        resource=ResourceRef(
            arn=monitor_arn,
            resource_id=anomaly_id,
            name=monitor_name,
            resource_type="cost-anomaly-monitor",
        ),
        details=details,
    )


# ---------------------------------------------------------------------------
# EventBridge entry point
# ---------------------------------------------------------------------------


def normalize_eventbridge_event(
    event: Mapping[str, Any],
    *,
    anomaly_critical_impact_usd: Decimal = DEFAULT_ANOMALY_CRITICAL_IMPACT_USD,
) -> NormalizedEvent:
    """Normalize an EventBridge event envelope into a :class:`NormalizedEvent`.

    Raises:
        EventValidationError: when required envelope or detail fields are invalid.
        UnsupportedEventError: when the source/detail-type is not supported.
    """
    if not isinstance(event, Mapping):
        raise EventValidationError("EventBridge event must be a JSON object")
    source = _require_str(event, "source", "event")
    detail_type = _require_str(event, "detail-type", "event")
    detail = _require_mapping(event, "detail", "event")
    occurred_at = _parse_event_time(event.get("time"), "event.time")
    account_id = _optional_str(event, "account")
    region = _optional_str(event, "region")
    event_id = _optional_str(event, "id")
    resource_arns = _resource_arns(event)

    common: dict[str, Any] = {
        "detail_type": detail_type,
        "occurred_at": occurred_at,
        "account_id": account_id,
        "region": region,
        "event_id": event_id,
    }

    if source == "aws.autoscaling":
        if detail_type in _ASG_SCALING_EVENTS:
            event_type, severity, title_prefix = _ASG_SCALING_EVENTS[detail_type]
            return _normalize_asg_scaling_event(
                detail=detail,
                event_type=event_type,
                severity=severity,
                title_prefix=title_prefix,
                resource_arns=resource_arns,
                **common,
            )
        if detail_type in _INSTANCE_REFRESH_EVENTS:
            event_type, severity, label = _INSTANCE_REFRESH_EVENTS[detail_type]
            return _normalize_instance_refresh_event(
                detail=detail,
                event_type=event_type,
                severity=severity,
                label=label,
                resource_arns=resource_arns,
                **common,
            )
        if detail_type == "AWS API Call via CloudTrail":
            return _normalize_asg_api_call(
                detail=detail,
                detail_type=detail_type,
                occurred_at=occurred_at,
                account_id=account_id,
                region=region,
                event_id=event_id,
            )
        if detail_type in {
            "EC2 Instance-launch Lifecycle Action",
            "EC2 Instance-terminate Lifecycle Action",
        }:
            return _normalize_asg_lifecycle_event(
                detail=detail,
                detail_type=detail_type,
                occurred_at=occurred_at,
                account_id=account_id,
                region=region,
                event_id=event_id,
                resource_arns=resource_arns,
            )
        raise UnsupportedEventError(f"Unsupported Auto Scaling event detail-type: {detail_type!r}")

    if source == "aws.ec2":
        if detail_type != "EC2 Instance State-change Notification":
            raise UnsupportedEventError(f"Unsupported EC2 event detail-type: {detail_type!r}")
        return _normalize_ec2_state_change(
            detail=detail,
            detail_type=detail_type,
            occurred_at=occurred_at,
            account_id=account_id,
            region=region,
            event_id=event_id,
            resource_arns=resource_arns,
        )

    if source == "aws.cloudwatch":
        if detail_type != "CloudWatch Alarm State Change":
            raise UnsupportedEventError(
                f"Unsupported CloudWatch event detail-type: {detail_type!r}"
            )
        return _normalize_cloudwatch_alarm_state_change(
            detail=detail,
            detail_type=detail_type,
            occurred_at=occurred_at,
            account_id=account_id,
            region=region,
            event_id=event_id,
            resource_arns=resource_arns,
        )

    if source == "aws.ce":
        if detail_type != "Anomaly Detected":
            raise UnsupportedEventError(
                f"Unsupported Cost Explorer event detail-type: {detail_type!r}"
            )
        return _normalize_cost_anomaly(
            detail=detail,
            detail_type=detail_type,
            occurred_at=occurred_at,
            account_id=account_id,
            region=region,
            event_id=event_id,
            resource_arns=resource_arns,
            anomaly_critical_impact_usd=anomaly_critical_impact_usd,
        )

    raise UnsupportedEventError(
        f"Unsupported EventBridge event source/detail-type: {source!r}/{detail_type!r}"
    )


# ---------------------------------------------------------------------------
# AWS Budgets SNS notification
# ---------------------------------------------------------------------------


def _normalize_budget_object(
    payload: Mapping[str, Any],
    *,
    received_at: datetime | None,
    sns_message_id: str | None,
    sns_timestamp: datetime | None,
) -> NormalizedEvent:
    budget_name = _first_str(payload, ("budgetName", "budget_name"))
    if budget_name is None:
        raise EventValidationError("Missing or invalid 'budgetName' in budget notification")

    notification_type_raw = _first_str(payload, ("notificationType", "notification_type"))
    if notification_type_raw is None:
        raise EventValidationError("Missing or invalid 'notificationType' in budget notification")
    notification_type = notification_type_raw.upper()
    if notification_type not in {"ACTUAL", "FORECASTED"}:
        raise EventValidationError(
            "Invalid 'notificationType' in budget notification: expected ACTUAL or FORECASTED"
        )

    threshold_raw = _first_present(payload, ("threshold",))
    threshold_decimal = _decimal_from_number(threshold_raw)
    if threshold_decimal is None:
        raise EventValidationError("Missing or invalid 'threshold' in budget notification")
    threshold = float(threshold_decimal)

    budget_type = _first_str(payload, ("budgetType", "budget_type"))
    budget_limit = copy.deepcopy(_first_present(payload, ("budgetLimit", "budget_limit")))
    actual_spend = copy.deepcopy(_first_present(payload, ("actualSpend", "actual_spend")))
    forecasted_spend = copy.deepcopy(
        _first_present(payload, ("forecastedSpend", "forecasted_spend"))
    )
    account_id = _first_str(payload, ("awsAccountId", "accountId", "account_id"))

    source_timestamp = _optional_timestamp(payload, "timestamp") or _optional_timestamp(
        payload, "notificationTimestamp"
    )
    if source_timestamp is not None:
        occurred_at = source_timestamp
        occurred_at_source = "source"
    elif sns_timestamp is not None:
        occurred_at = sns_timestamp
        occurred_at_source = "sns_envelope"
    else:
        occurred_at = received_at if received_at is not None else datetime.now(UTC)
        occurred_at_source = "processing_time"

    if notification_type == "ACTUAL":
        if threshold_decimal >= BUDGET_CRITICAL_THRESHOLD_PERCENT:
            severity = Severity.CRITICAL
        elif threshold_decimal >= BUDGET_WARNING_THRESHOLD_PERCENT:
            severity = Severity.WARNING
        else:
            severity = Severity.INFO
    else:
        severity = (
            Severity.WARNING
            if threshold_decimal >= BUDGET_WARNING_THRESHOLD_PERCENT
            else Severity.INFO
        )

    details: dict[str, Any] = {
        "budget_name": budget_name,
        "budget_type": budget_type,
        "notification_type": notification_type,
        "threshold": threshold,
        "budget_limit": budget_limit,
        "actual_spend": actual_spend,
        "forecasted_spend": forecasted_spend,
        "occurred_at_source": occurred_at_source,
    }

    threshold_display = _format_decimal(threshold_decimal)
    title = f"AWS Budget {notification_type} at {threshold_display}%: {budget_name}"
    summary_parts = [
        f"AWS Budget '{budget_name}' {notification_type} threshold {threshold_display}%"
    ]
    if budget_limit is not None:
        limit_display = _format_money(budget_limit)
        if limit_display:
            summary_parts.append(f"limit {limit_display}")
    if actual_spend is not None:
        actual_display = _format_money(actual_spend)
        summary_parts.append(
            f"actual spend {actual_display}" if actual_display else "actual spend not reported"
        )
    if forecasted_spend is not None:
        forecast_display = _format_money(forecasted_spend)
        summary_parts.append(
            f"forecasted spend {forecast_display}"
            if forecast_display
            else "forecasted spend not reported"
        )

    return NormalizedEvent(
        event_type=EVENT_BUDGET_THRESHOLD,
        source="aws.budgets",
        detail_type="AWS Budgets Notification",
        account_id=account_id,
        region=None,
        occurred_at=occurred_at,
        severity=severity,
        title=_truncate(title, 120),
        summary=_truncate("; ".join(summary_parts) + ".", 300),
        dedupe_key=_dedupe_key(
            EVENT_BUDGET_THRESHOLD,
            {
                "account_id": account_id,
                "sns_message_id": sns_message_id,
                "budget_name": budget_name,
                "notification_type": notification_type,
                "threshold": threshold_display,
                "budget_limit": budget_limit,
                "actual_spend": actual_spend,
                "forecasted_spend": forecasted_spend,
                "source_timestamp": format_utc(source_timestamp)
                if source_timestamp is not None
                else None,
            },
        ),
        event_id=sns_message_id,
        resource=ResourceRef(
            resource_id=budget_name,
            name=budget_name,
            resource_type="aws-budget",
        ),
        details=details,
    )


def normalize_sns_notification(
    envelope: Mapping[str, Any],
    *,
    received_at: datetime | None = None,
) -> NormalizedEvent:
    """Unwrap an SNS notification envelope and normalize its message payload."""
    if not isinstance(envelope, Mapping):
        raise EventValidationError("SNS notification envelope must be a JSON object")
    message = envelope.get("Message")
    if isinstance(message, str):
        inner = _parse_json_object(message)
    elif isinstance(message, Mapping):
        inner = dict(message)
    else:
        raise EventValidationError("SNS notification is missing a valid 'Message'")

    message_id = _optional_str(envelope, "MessageId")
    timestamp = _optional_timestamp(envelope, "Timestamp")

    if _is_sns_envelope(inner):
        return normalize_sns_notification(inner, received_at=received_at)
    if _looks_like_budget_payload(inner):
        return _normalize_budget_object(
            inner,
            received_at=received_at,
            sns_message_id=message_id,
            sns_timestamp=timestamp,
        )
    raise UnsupportedEventError("Unsupported SNS notification message payload")


def normalize_budget_notification(
    payload: RawPayload,
    *,
    received_at: datetime | None = None,
) -> NormalizedEvent:
    """Normalize an AWS Budgets SNS notification (raw JSON or decoded object)."""
    data = _parse_json_object(payload)
    if _is_sns_envelope(data):
        return normalize_sns_notification(data, received_at=received_at)
    if not _looks_like_budget_payload(data):
        raise UnsupportedEventError("Payload is not an AWS Budgets notification")
    return _normalize_budget_object(
        data,
        received_at=received_at,
        sns_message_id=None,
        sns_timestamp=None,
    )


def normalize_payload(
    payload: RawPayload,
    *,
    anomaly_critical_impact_usd: Decimal = DEFAULT_ANOMALY_CRITICAL_IMPACT_USD,
    now: datetime | None = None,
) -> NormalizedEvent:
    """Normalize any supported raw payload (EventBridge, SNS or Budgets JSON).

    Args:
        payload: JSON string/bytes or decoded mapping.
        anomaly_critical_impact_usd: Impact threshold for CRITICAL cost anomalies.
        now: Injected clock used when a Budgets notification has no timestamp.

    Raises:
        EventValidationError: for malformed or incomplete payloads.
        UnsupportedEventError: for unsupported event types.
    """
    data = _parse_json_object(payload)
    if _is_sns_envelope(data):
        return normalize_sns_notification(data, received_at=now)
    if "source" in data and "detail-type" in data and "detail" in data:
        return normalize_eventbridge_event(
            data, anomaly_critical_impact_usd=anomaly_critical_impact_usd
        )
    if _looks_like_budget_payload(data):
        return normalize_budget_notification(data, received_at=now)
    raise UnsupportedEventError(
        "Unsupported payload: expected an EventBridge event, SNS notification "
        "or AWS Budgets notification"
    )


# ---------------------------------------------------------------------------
# Severity classification helpers and Alert construction
# ---------------------------------------------------------------------------


def classify_asg_instance_refresh_severity(event_type: str) -> Severity:
    """Return the severity for an instance refresh event type."""
    for mapped_type, severity, _label in _INSTANCE_REFRESH_EVENTS.values():
        if mapped_type == event_type:
            return severity
    raise UnsupportedEventError(f"Unsupported instance refresh event type: {event_type!r}")


def classify_anomaly_severity(
    total_impact_usd: int | float | str | Decimal | None,
    *,
    critical_threshold_usd: Decimal = DEFAULT_ANOMALY_CRITICAL_IMPACT_USD,
) -> Severity:
    """Classify a cost anomaly as CRITICAL at/above the threshold, else WARNING."""
    impact = _decimal_from_number(total_impact_usd)
    if impact is not None and impact >= critical_threshold_usd:
        return Severity.CRITICAL
    return Severity.WARNING


def build_alert(
    event: NormalizedEvent,
    *,
    alert_id: str | None = None,
    tags: Mapping[str, str] | None = None,
    enrichment_status: EnrichmentStatus = EnrichmentStatus.SKIPPED,
    links: Sequence[str] = (),
    schema_version: str = ALERT_SCHEMA_VERSION,
) -> Alert:
    """Build an :class:`Alert` from a normalized event and enrichment results."""
    merged_links: list[str] = [link for link in links if isinstance(link, str) and link]
    details = copy.deepcopy(dict(event.details))
    anomaly_details_link = details.get("anomaly_details_link")
    if (
        isinstance(anomaly_details_link, str)
        and anomaly_details_link
        and anomaly_details_link not in merged_links
    ):
        merged_links.append(anomaly_details_link)

    safe_tags: dict[str, str] = {}
    if tags is not None:
        for key, value in tags.items():
            if isinstance(key, str) and isinstance(value, str):
                safe_tags[key] = value

    return Alert(
        schema_version=schema_version,
        alert_id=alert_id or str(uuid.uuid4()),
        dedupe_key=event.dedupe_key,
        event_type=event.event_type,
        source=event.source,
        severity=event.severity,
        title=event.title,
        summary=event.summary,
        occurred_at=event.occurred_at,
        account_id=event.account_id,
        region=event.region,
        resource=event.resource,
        details=details,
        tags=safe_tags,
        enrichment_status=enrichment_status,
        links=tuple(merged_links),
    )
