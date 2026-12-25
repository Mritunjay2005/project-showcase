"""Contract tests for synthetic event fixtures in tests/fixtures/events."""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any

import pytest

from autoscale_notify.models.alerts import Alert, EnrichmentStatus, Severity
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
from autoscale_notify.services.event_normalizer import build_alert, normalize_payload

FIXTURES_DIR = Path(__file__).resolve().parents[1] / "fixtures" / "events"

FIXTURE_EXPECTATIONS: dict[str, tuple[str, Severity]] = {
    "asg_launch_successful.json": (EVENT_ASG_LAUNCH_SUCCESSFUL, Severity.INFO),
    "asg_launch_unsuccessful.json": (EVENT_ASG_LAUNCH_UNSUCCESSFUL, Severity.WARNING),
    "asg_terminate_successful.json": (EVENT_ASG_TERMINATE_SUCCESSFUL, Severity.INFO),
    "asg_terminate_unsuccessful.json": (EVENT_ASG_TERMINATE_UNSUCCESSFUL, Severity.WARNING),
    "asg_lifecycle_launch.json": (EVENT_ASG_LIFECYCLE_LAUNCH, Severity.INFO),
    "asg_lifecycle_terminate.json": (EVENT_ASG_LIFECYCLE_TERMINATE, Severity.INFO),
    "asg_instance_refresh_started.json": (EVENT_ASG_REFRESH_STARTED, Severity.INFO),
    "asg_instance_refresh_checkpoint_reached.json": (
        EVENT_ASG_REFRESH_CHECKPOINT_REACHED,
        Severity.INFO,
    ),
    "asg_instance_refresh_started_baking.json": (
        EVENT_ASG_REFRESH_STARTED_BAKING,
        Severity.INFO,
    ),
    "asg_instance_refresh_succeeded.json": (EVENT_ASG_REFRESH_SUCCEEDED, Severity.INFO),
    "asg_instance_refresh_failed.json": (EVENT_ASG_REFRESH_FAILED, Severity.CRITICAL),
    "asg_instance_refresh_cancelled.json": (EVENT_ASG_REFRESH_CANCELLED, Severity.WARNING),
    "asg_instance_refresh_rollback_started.json": (
        EVENT_ASG_REFRESH_ROLLBACK_STARTED,
        Severity.WARNING,
    ),
    "asg_instance_refresh_rollback_succeeded.json": (
        EVENT_ASG_REFRESH_ROLLBACK_SUCCEEDED,
        Severity.WARNING,
    ),
    "asg_instance_refresh_rollback_failed.json": (
        EVENT_ASG_REFRESH_ROLLBACK_FAILED,
        Severity.CRITICAL,
    ),
    "ec2_state_change_stopped.json": (EVENT_EC2_STATE_CHANGE, Severity.WARNING),
    "ec2_state_change_terminated.json": (EVENT_EC2_STATE_CHANGE, Severity.INFO),
    "cloudtrail_asg_set_desired_capacity.json": (EVENT_ASG_API_CALL, Severity.INFO),
    "cloudwatch_alarm_state_change.json": (EVENT_ALARM_STATE_CHANGE, Severity.CRITICAL),
    "budget_notification_raw.json": (EVENT_BUDGET_THRESHOLD, Severity.WARNING),
    "budget_notification_sns_envelope.json": (EVENT_BUDGET_THRESHOLD, Severity.WARNING),
    "cad_anomaly_detected.json": (EVENT_COST_ANOMALY, Severity.CRITICAL),
    "cad_anomaly_detected_low_impact.json": (EVENT_COST_ANOMALY, Severity.WARNING),
}


def _load(name: str) -> dict[str, Any]:
    loaded = json.loads((FIXTURES_DIR / name).read_text(encoding="utf-8"))
    assert isinstance(loaded, dict)
    return loaded


def test_every_fixture_file_is_in_the_expectation_map() -> None:
    fixture_files = {path.name for path in FIXTURES_DIR.glob("*.json")}
    assert fixture_files == set(FIXTURE_EXPECTATIONS)


@pytest.mark.parametrize(
    ("name", "expected"),
    list(FIXTURE_EXPECTATIONS.items()),
    ids=list(FIXTURE_EXPECTATIONS),
)
def test_fixture_normalizes_to_expected_event_and_alert(
    name: str, expected: tuple[str, Severity]
) -> None:
    expected_event_type, expected_severity = expected
    raw = _load(name)

    event = normalize_payload(raw)
    assert event.event_type == expected_event_type
    assert event.severity is expected_severity
    assert event.title
    assert event.summary
    assert len(event.dedupe_key) == 64
    assert event.occurred_at.tzinfo is not None

    alert = build_alert(event, alert_id=f"alert-{name}", enrichment_status=EnrichmentStatus.OK)
    assert alert.event_type == expected_event_type
    assert alert.severity is expected_severity
    payload = alert.to_json()
    round_tripped = Alert.from_json(payload)
    assert round_tripped == alert


@pytest.mark.parametrize("name", list(FIXTURE_EXPECTATIONS))
def test_fixture_is_synthetic_and_free_of_real_secrets(name: str) -> None:
    text = (FIXTURES_DIR / name).read_text(encoding="utf-8")
    assert "AKIA" not in text
    assert "hooks.slack.com" not in text
    assert "webhook.office.com" not in text
    assert "@" not in text or "arn:aws:" in text
    assert "123456789012" in text


def test_eventbridge_fixtures_have_standard_envelope() -> None:
    for name in FIXTURE_EXPECTATIONS:
        raw = _load(name)
        if name.startswith("budget_"):
            assert "Type" in raw or "budgetName" in raw
            continue
        assert raw["version"] == "0"
        assert isinstance(raw["id"], str)
        assert isinstance(raw["source"], str)
        assert isinstance(raw["detail-type"], str)
        assert isinstance(raw["detail"], dict)
        assert raw["account"] == "123456789012"
        assert isinstance(raw["resources"], list)


def test_budget_fixtures_keep_unsupported_spend_fields_optional() -> None:
    raw = _load("budget_notification_raw.json")
    required = {"awsAccountId", "budgetName", "budgetLimit", "notificationType", "threshold"}
    assert required.issubset(raw)

    envelope = _load("budget_notification_sns_envelope.json")
    assert envelope["Type"] == "Notification"
    assert envelope["MessageId"]
    assert isinstance(envelope["Message"], str)
    message = json.loads(envelope["Message"])
    assert message["budgetName"] == raw["budgetName"]

    event = normalize_payload(envelope)
    assert event.details["occurred_at_source"] == "sns_envelope"


def test_lifecycle_fixtures_prove_token_and_metadata_are_not_leaked() -> None:
    for name in ("asg_lifecycle_launch.json", "asg_lifecycle_terminate.json"):
        raw = _load(name)
        assert "LifecycleActionToken" in raw["detail"]
        assert "NotificationMetadata" in raw["detail"]
        event = normalize_payload(raw)
        alert = build_alert(event, alert_id="a")
        serialized = alert.to_json()
        assert "lifecycle-token-must-not-be-rendered" not in serialized
        assert "sensitive-metadata-must-not-be-rendered" not in serialized


def test_cloudtrail_fixture_strips_noisy_request_fields() -> None:
    raw = _load("cloudtrail_asg_set_desired_capacity.json")
    event = normalize_payload(raw)
    serialized = json.dumps(dict(event.details))
    assert "sourceIPAddress" not in serialized
    assert "responseElements" not in serialized
    assert "userAgent" not in serialized
    assert event.details["request_parameters"] == {
        "autoScalingGroupName": "example-asg",
        "desiredCapacity": 4,
        "honorCooldown": False,
    }
