"""Alert models shared by processors and the dispatcher."""

from __future__ import annotations

import copy
import json
from collections.abc import Mapping, Sequence
from dataclasses import dataclass, field
from datetime import UTC, datetime
from enum import StrEnum
from typing import Any

from autoscale_notify.utils.errors import ValidationError

ALERT_SCHEMA_VERSION = "1.0"


class Severity(StrEnum):
    """Alert severity ordered from least to most severe."""

    INFO = "INFO"
    WARNING = "WARNING"
    CRITICAL = "CRITICAL"

    @property
    def rank(self) -> int:
        """Return a numeric rank for threshold comparisons."""
        return _SEVERITY_RANK[self]

    def meets(self, minimum: Severity) -> bool:
        """Return True when this severity is at least ``minimum``."""
        return self.rank >= minimum.rank

    @classmethod
    def parse(cls, value: str | Severity) -> Severity:
        """Parse a severity name case-insensitively."""
        if isinstance(value, cls):
            return value
        if not isinstance(value, str):
            raise ValueError(f"Invalid severity: {value!r}")
        try:
            return cls(value.strip().upper())
        except ValueError as exc:
            raise ValueError(f"Invalid severity: {value!r}") from exc


_SEVERITY_RANK: dict[Severity, int] = {
    Severity.INFO: 10,
    Severity.WARNING: 20,
    Severity.CRITICAL: 30,
}


class EnrichmentStatus(StrEnum):
    """Outcome of best-effort metadata enrichment."""

    OK = "ok"
    PARTIAL = "partial"
    DEGRADED = "degraded"
    SKIPPED = "skipped"


def parse_utc(value: str | datetime) -> datetime:
    """Parse an ISO-8601 timestamp and return a timezone-aware UTC datetime.

    Raises:
        ValueError: if the value is not a valid timezone-aware timestamp.
    """
    if isinstance(value, datetime):
        parsed = value
    elif isinstance(value, str):
        text = value.strip()
        if not text:
            raise ValueError("Timestamp must not be empty")
        if text.endswith(("Z", "z")):
            text = f"{text[:-1]}+00:00"
        parsed = datetime.fromisoformat(text)
    else:
        raise ValueError(f"Unsupported timestamp type: {type(value).__name__}")
    if parsed.tzinfo is None or parsed.utcoffset() is None:
        raise ValueError("Timestamp must include a timezone offset")
    return parsed.astimezone(UTC)


def format_utc(value: datetime) -> str:
    """Format a timezone-aware datetime as an ISO-8601 UTC string ending in ``Z``."""
    if value.tzinfo is None or value.utcoffset() is None:
        raise ValueError("Timestamp must include a timezone offset")
    return value.astimezone(UTC).isoformat().replace("+00:00", "Z")


@dataclass(frozen=True, slots=True)
class ResourceRef:
    """Identity of the AWS resource an alert is about."""

    arn: str | None = None
    resource_id: str | None = None
    name: str | None = None
    resource_type: str | None = None

    def to_dict(self) -> dict[str, str | None]:
        """Return a JSON-serializable representation."""
        return {
            "arn": self.arn,
            "resource_id": self.resource_id,
            "name": self.name,
            "resource_type": self.resource_type,
        }

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> ResourceRef:
        """Build a resource reference from decoded JSON, validating field types."""
        if not isinstance(data, Mapping):
            raise ValidationError("Resource must be an object")
        fields: dict[str, str | None] = {}
        for key in ("arn", "resource_id", "name", "resource_type"):
            value = data.get(key)
            if value is not None and not isinstance(value, str):
                raise ValidationError(f"Resource field {key!r} must be a string or null")
            fields[key] = value
        return cls(**fields)


@dataclass(frozen=True, slots=True)
class Alert:
    """Provider-independent alert passed from processors to the dispatcher."""

    schema_version: str
    alert_id: str
    dedupe_key: str
    event_type: str
    source: str
    severity: Severity
    title: str
    summary: str
    occurred_at: datetime
    account_id: str | None = None
    region: str | None = None
    resource: ResourceRef | None = None
    details: Mapping[str, Any] = field(default_factory=dict)
    tags: Mapping[str, str] = field(default_factory=dict)
    enrichment_status: EnrichmentStatus = EnrichmentStatus.SKIPPED
    links: tuple[str, ...] = ()

    def to_dict(self) -> dict[str, Any]:
        """Return a JSON-serializable dictionary with a stable shape."""
        return {
            "schema_version": self.schema_version,
            "alert_id": self.alert_id,
            "dedupe_key": self.dedupe_key,
            "event_type": self.event_type,
            "source": self.source,
            "severity": self.severity.value,
            "title": self.title,
            "summary": self.summary,
            "occurred_at": format_utc(self.occurred_at),
            "account_id": self.account_id,
            "region": self.region,
            "resource": self.resource.to_dict() if self.resource is not None else None,
            "details": copy.deepcopy(dict(self.details)),
            "tags": copy.deepcopy(dict(self.tags)),
            "enrichment_status": self.enrichment_status.value,
            "links": list(self.links),
        }

    def to_json(self) -> str:
        """Serialize the alert to canonical JSON (sorted keys, compact separators)."""
        return json.dumps(self.to_dict(), sort_keys=True, separators=(",", ":"))

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> Alert:
        """Build and validate an alert from decoded JSON (tolerant of extra keys)."""
        if not isinstance(data, Mapping):
            raise ValidationError("Alert payload must be a JSON object")

        def require_str(key: str) -> str:
            value = data.get(key)
            if not isinstance(value, str) or not value:
                raise ValidationError(f"Alert field {key!r} must be a non-empty string")
            return value

        def optional_str(key: str) -> str | None:
            value = data.get(key)
            if value is not None and not isinstance(value, str):
                raise ValidationError(f"Alert field {key!r} must be a string or null")
            return value

        severity_raw = data.get("severity")
        if not isinstance(severity_raw, str):
            raise ValidationError("Alert field 'severity' must be a string")
        try:
            severity = Severity.parse(severity_raw)
        except ValueError as exc:
            raise ValidationError(str(exc)) from exc

        occurred_raw = data.get("occurred_at")
        if not isinstance(occurred_raw, str):
            raise ValidationError("Alert field 'occurred_at' must be an ISO-8601 string")
        try:
            occurred_at = parse_utc(occurred_raw)
        except ValueError as exc:
            raise ValidationError(f"Invalid occurred_at: {exc}") from exc

        resource_raw = data.get("resource")
        resource: ResourceRef | None
        if resource_raw is None:
            resource = None
        elif isinstance(resource_raw, Mapping):
            resource = ResourceRef.from_dict(resource_raw)
        else:
            raise ValidationError("Alert field 'resource' must be an object or null")

        details_raw = data.get("details", {})
        if not isinstance(details_raw, Mapping):
            raise ValidationError("Alert field 'details' must be an object")
        details = copy.deepcopy(dict(details_raw))

        tags_raw = data.get("tags", {})
        if not isinstance(tags_raw, Mapping):
            raise ValidationError("Alert field 'tags' must be an object")
        tags: dict[str, str] = {}
        for key, value in tags_raw.items():
            if not isinstance(key, str) or not isinstance(value, str):
                raise ValidationError("Alert tags must map strings to strings")
            tags[key] = value

        enrichment_raw = data.get("enrichment_status", EnrichmentStatus.SKIPPED.value)
        if not isinstance(enrichment_raw, str):
            raise ValidationError("Alert field 'enrichment_status' must be a string")
        try:
            enrichment_status = EnrichmentStatus(enrichment_raw)
        except ValueError as exc:
            raise ValidationError(f"Invalid enrichment_status: {enrichment_raw!r}") from exc

        links_raw = data.get("links", ())
        if isinstance(links_raw, str) or not isinstance(links_raw, Sequence):
            raise ValidationError("Alert field 'links' must be a list of strings")
        links: list[str] = []
        for link in links_raw:
            if not isinstance(link, str):
                raise ValidationError("Alert links must be strings")
            links.append(link)

        return cls(
            schema_version=require_str("schema_version"),
            alert_id=require_str("alert_id"),
            dedupe_key=require_str("dedupe_key"),
            event_type=require_str("event_type"),
            source=require_str("source"),
            severity=severity,
            title=require_str("title"),
            summary=require_str("summary"),
            occurred_at=occurred_at,
            account_id=optional_str("account_id"),
            region=optional_str("region"),
            resource=resource,
            details=details,
            tags=tags,
            enrichment_status=enrichment_status,
            links=tuple(links),
        )

    @classmethod
    def from_json(cls, payload: str | bytes) -> Alert:
        """Decode and validate an alert from a JSON string or bytes."""
        try:
            decoded = json.loads(payload)
        except (json.JSONDecodeError, UnicodeDecodeError, TypeError) as exc:
            raise ValidationError("Alert payload is not valid JSON") from exc
        if not isinstance(decoded, Mapping):
            raise ValidationError("Alert payload must be a JSON object")
        return cls.from_dict(decoded)
