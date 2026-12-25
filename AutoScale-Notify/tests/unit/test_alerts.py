"""Tests for alert models and timestamp/severity helpers."""

from __future__ import annotations

import json
from datetime import UTC, datetime, timedelta, timezone

import pytest

from autoscale_notify.models.alerts import (
    ALERT_SCHEMA_VERSION,
    Alert,
    EnrichmentStatus,
    ResourceRef,
    Severity,
    format_utc,
    parse_utc,
)
from autoscale_notify.utils.errors import ValidationError


def _sample_alert() -> Alert:
    return Alert(
        schema_version=ALERT_SCHEMA_VERSION,
        alert_id="alert-1",
        dedupe_key="a" * 64,
        event_type="asg.launch.successful",
        source="aws.autoscaling",
        severity=Severity.WARNING,
        title="ASG instance launched",
        summary="Instance launched",
        occurred_at=datetime(2026, 12, 23, 10, 15, 30, tzinfo=UTC),
        account_id="123456789012",
        region="ap-south-1",
        resource=ResourceRef(
            arn="arn:aws:autoscaling:ap-south-1:123456789012:autoScalingGroup:x:autoScalingGroupName/a",
            resource_id="example-asg",
            name="example-asg",
            resource_type="auto-scaling-group",
        ),
        details={"asg_name": "example-asg", "nested": {"items": [1, 2]}},
        tags={"Environment": "prod"},
        enrichment_status=EnrichmentStatus.OK,
        links=("https://console.aws.amazon.com/example",),
    )


def test_severity_order_and_parse() -> None:
    assert Severity.INFO.rank < Severity.WARNING.rank < Severity.CRITICAL.rank
    assert Severity.CRITICAL.meets(Severity.WARNING)
    assert Severity.WARNING.meets(Severity.WARNING)
    assert not Severity.INFO.meets(Severity.WARNING)
    assert Severity.parse("warning") is Severity.WARNING
    assert Severity.parse(Severity.INFO) is Severity.INFO
    with pytest.raises(ValueError):
        Severity.parse("fatal")
    with pytest.raises(ValueError):
        Severity.parse(123)  # type: ignore[arg-type]


def test_parse_and_format_utc() -> None:
    parsed = parse_utc("2026-12-23T10:15:30Z")
    assert parsed == datetime(2026, 12, 23, 10, 15, 30, tzinfo=UTC)
    assert parse_utc("2026-12-23T15:45:30.123+05:30") == datetime(
        2026, 12, 23, 10, 15, 30, 123000, tzinfo=UTC
    )
    assert parse_utc("2026-12-23T10:15:30+00:00") == parsed
    assert parse_utc(parsed) == parsed
    assert format_utc(parsed) == "2026-12-23T10:15:30Z"
    assert format_utc(
        datetime(2026, 12, 23, 15, 45, 30, tzinfo=timezone(timedelta(hours=5, minutes=30)))
    ) == ("2026-12-23T10:15:30Z")


@pytest.mark.parametrize(
    "value",
    ["", "not-a-date", "2026-12-23T10:15:30", "2026-12-23", 123],
)
def test_parse_utc_rejects_invalid_or_naive(value: object) -> None:
    with pytest.raises(ValueError):
        parse_utc(value)  # type: ignore[arg-type]


def test_format_utc_rejects_naive() -> None:
    with pytest.raises(ValueError):
        format_utc(datetime(2026, 12, 23, 10, 15, 30, tzinfo=UTC).replace(tzinfo=None))


def test_resource_ref_roundtrip_and_validation() -> None:
    resource = ResourceRef(
        arn="arn:aws:ec2:ap-south-1:123456789012:instance/i-1",
        resource_id="i-1",
        name="i-1",
        resource_type="ec2-instance",
    )
    assert ResourceRef.from_dict(resource.to_dict()) == resource
    assert ResourceRef.from_dict({}) == ResourceRef()

    with pytest.raises(ValidationError):
        ResourceRef.from_dict("not-a-mapping")  # type: ignore[arg-type]
    with pytest.raises(ValidationError):
        ResourceRef.from_dict({"arn": 123})


def test_alert_to_dict_and_roundtrip() -> None:
    alert = _sample_alert()
    payload = alert.to_dict()

    assert payload["schema_version"] == ALERT_SCHEMA_VERSION
    assert payload["severity"] == "WARNING"
    assert payload["enrichment_status"] == "ok"
    assert payload["occurred_at"] == "2026-12-23T10:15:30Z"
    assert payload["resource"] == alert.resource.to_dict() if alert.resource else None
    assert payload["links"] == ["https://console.aws.amazon.com/example"]
    json.dumps(payload)

    # Mutating the returned dict must not mutate the frozen alert's nested data.
    payload["details"]["nested"]["items"].append(3)
    assert alert.details["nested"]["items"] == [1, 2]

    restored = Alert.from_dict(payload)
    assert restored.severity is Severity.WARNING
    assert restored.enrichment_status is EnrichmentStatus.OK
    assert restored.occurred_at == alert.occurred_at
    assert restored.resource == alert.resource

    assert Alert.from_json(alert.to_json()) == alert
    assert Alert.from_json(alert.to_json().encode("utf-8")) == alert


def test_alert_from_dict_defaults_and_extra_fields() -> None:
    minimal = {
        "schema_version": "1.0",
        "alert_id": "a1",
        "dedupe_key": "k1",
        "event_type": "cost.anomaly",
        "source": "aws.ce",
        "severity": "critical",
        "title": "Title",
        "summary": "Summary",
        "occurred_at": "2026-12-23T10:15:30Z",
        "unknown_future_field": {"anything": True},
    }
    alert = Alert.from_dict(minimal)
    assert alert.severity is Severity.CRITICAL
    assert alert.resource is None
    assert alert.details == {}
    assert alert.tags == {}
    assert alert.enrichment_status is EnrichmentStatus.SKIPPED
    assert alert.links == ()
    assert alert.account_id is None
    assert alert.region is None


@pytest.mark.parametrize(
    ("override", "message"),
    [
        ({"alert_id": ""}, "alert_id"),
        ({"title": 123}, "title"),
        ({"severity": "FATAL"}, "severity"),
        ({"severity": 10}, "severity"),
        ({"occurred_at": "2026-12-23T10:15:30"}, "occurred_at"),
        ({"occurred_at": 123}, "occurred_at"),
        ({"resource": "arn"}, "resource"),
        ({"details": []}, "details"),
        ({"tags": []}, "tags"),
        ({"tags": {"key": 1}}, "tags"),
        ({"enrichment_status": 1}, "enrichment_status"),
        ({"enrichment_status": "unknown"}, "enrichment_status"),
        ({"links": "https://example.test"}, "links"),
        ({"links": [123]}, "links"),
        ({"account_id": 123}, "account_id"),
        ({"region": 123}, "region"),
    ],
)
def test_alert_from_dict_validation_errors(override: dict[str, object], message: str) -> None:
    base = _sample_alert().to_dict()
    base.update(override)
    with pytest.raises(ValidationError, match=message):
        Alert.from_dict(base)


def test_alert_from_dict_rejects_non_object() -> None:
    with pytest.raises(ValidationError):
        Alert.from_dict(["not", "an", "object"])  # type: ignore[arg-type]
    with pytest.raises(ValidationError):
        Alert.from_dict({"alert_id": "a"})


def test_alert_from_json_errors() -> None:
    with pytest.raises(ValidationError):
        Alert.from_json("{not json")
    with pytest.raises(ValidationError):
        Alert.from_json("[]")
    with pytest.raises(ValidationError):
        Alert.from_json(b"\xff\xfe")
