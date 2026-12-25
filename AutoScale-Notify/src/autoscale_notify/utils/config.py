"""Environment-driven configuration for AutoScale Notify.

Configuration is read from environment variables at call time (never at import
time) and validated into an immutable :class:`Settings` object. No AWS calls
are made here.
"""

from __future__ import annotations

import logging
import os
from collections.abc import Mapping
from dataclasses import dataclass
from decimal import Decimal, InvalidOperation

from autoscale_notify.models.alerts import ALERT_SCHEMA_VERSION, Severity
from autoscale_notify.utils.errors import ConfigurationError

DEFAULT_ENVIRONMENT = "dev"
DEFAULT_REGION = "ap-south-1"
DEFAULT_DEDUPE_TTL_SECONDS = 604_800
DEFAULT_SECRET_CACHE_TTL_SECONDS = 300
DEFAULT_ANOMALY_CRITICAL_IMPACT_USD = Decimal("10")
DEFAULT_SLACK_ALLOWED_HOSTS: tuple[str, ...] = ("hooks.slack.com",)
DEFAULT_TEAMS_ALLOWED_HOST_SUFFIXES: tuple[str, ...] = (
    "logic.azure.com",
    "webhook.office.com",
    "powerplatform.com",
)

_TRUE_VALUES = frozenset({"1", "true", "yes", "on"})
_FALSE_VALUES = frozenset({"0", "false", "no", "off"})


@dataclass(frozen=True, slots=True)
class Settings:
    """Validated runtime settings shared by processors and the dispatcher."""

    environment: str = DEFAULT_ENVIRONMENT
    region: str = DEFAULT_REGION
    log_level: str = "INFO"
    alert_schema_version: str = ALERT_SCHEMA_VERSION

    enable_email: bool = True
    email_min_severity: Severity = Severity.WARNING
    alerts_email_topic_arn: str = ""

    enable_slack: bool = False
    slack_min_severity: Severity = Severity.WARNING
    slack_webhook_param_name: str = ""
    slack_allowed_hosts: tuple[str, ...] = DEFAULT_SLACK_ALLOWED_HOSTS

    enable_teams: bool = False
    teams_min_severity: Severity = Severity.WARNING
    teams_webhook_param_name: str = ""
    teams_allowed_host_suffixes: tuple[str, ...] = DEFAULT_TEAMS_ALLOWED_HOST_SUFFIXES

    enable_sms: bool = False
    sms_min_severity: Severity = Severity.CRITICAL
    sms_recipients_param_name: str = ""

    dispatcher_function_name: str = ""

    enable_idempotency: bool = False
    idempotency_table_name: str = ""
    dedupe_ttl_seconds: int = DEFAULT_DEDUPE_TTL_SECONDS

    secret_cache_ttl_seconds: int = DEFAULT_SECRET_CACHE_TTL_SECONDS
    anomaly_critical_impact_usd: Decimal = DEFAULT_ANOMALY_CRITICAL_IMPACT_USD

    def __post_init__(self) -> None:
        """Validate basic invariants for directly constructed settings."""
        if not isinstance(self.environment, str) or not self.environment.strip():
            raise ConfigurationError("environment must be a non-empty string")
        if not isinstance(self.region, str) or not self.region.strip():
            raise ConfigurationError("region must be a non-empty string")
        _validate_log_level(self.log_level)
        if self.dedupe_ttl_seconds <= 0:
            raise ConfigurationError("dedupe_ttl_seconds must be greater than 0")
        if self.secret_cache_ttl_seconds <= 0:
            raise ConfigurationError("secret_cache_ttl_seconds must be greater than 0")
        if not isinstance(self.anomaly_critical_impact_usd, Decimal):
            raise ConfigurationError("anomaly_critical_impact_usd must be a Decimal")
        if not self.anomaly_critical_impact_usd.is_finite() or (
            self.anomaly_critical_impact_usd < 0
        ):
            raise ConfigurationError("anomaly_critical_impact_usd must be a finite value >= 0")

    def validate_for_processor(self) -> None:
        """Validate settings required by the processor Lambda handlers."""
        if not self.dispatcher_function_name.strip():
            raise ConfigurationError("DISPATCHER_FUNCTION_NAME is required for processor handlers")
        if self.enable_idempotency and not self.idempotency_table_name.strip():
            raise ConfigurationError(
                "IDEMPOTENCY_TABLE_NAME is required when ENABLE_IDEMPOTENCY=true"
            )

    def validate_for_dispatcher(self) -> None:
        """Validate settings required by the dispatcher Lambda handler."""
        if self.enable_email and not self.alerts_email_topic_arn.strip():
            raise ConfigurationError("ALERTS_EMAIL_TOPIC_ARN is required when ENABLE_EMAIL=true")
        if self.enable_slack:
            if not self.slack_webhook_param_name.strip():
                raise ConfigurationError(
                    "SLACK_WEBHOOK_PARAM_NAME is required when slack is enabled"
                )
            if not self.slack_allowed_hosts:
                raise ConfigurationError(
                    "SLACK_ALLOWED_HOSTS must not be empty when slack is enabled"
                )
        if self.enable_teams:
            if not self.teams_webhook_param_name.strip():
                raise ConfigurationError(
                    "TEAMS_WEBHOOK_PARAM_NAME is required when teams is enabled"
                )
            if not self.teams_allowed_host_suffixes:
                raise ConfigurationError(
                    "TEAMS_ALLOWED_HOST_SUFFIXES must not be empty when teams is enabled"
                )
        if self.enable_sms and not self.sms_recipients_param_name.strip():
            raise ConfigurationError("SMS_RECIPIENTS_PARAM_NAME is required when SMS is enabled")

    def secret_param_names(self) -> dict[str, str]:
        """Return enabled secret parameter names keyed by channel."""
        names: dict[str, str] = {}
        if self.enable_slack:
            names["slack"] = self.slack_webhook_param_name
        if self.enable_teams:
            names["teams"] = self.teams_webhook_param_name
        if self.enable_sms:
            names["sms"] = self.sms_recipients_param_name
        return names


def _validate_log_level(value: str) -> str:
    if not isinstance(value, str):
        raise ConfigurationError("LOG_LEVEL must be a string")
    normalized = value.strip().upper()
    level_value = logging.getLevelNamesMapping().get(normalized)
    if isinstance(level_value, bool) or not isinstance(level_value, int):
        raise ConfigurationError("LOG_LEVEL must be a valid logging level name")
    return normalized


def _parse_bool(env: Mapping[str, str], name: str, default: bool) -> bool:
    raw = env.get(name)
    if raw is None or not raw.strip():
        return default
    lowered = raw.strip().lower()
    if lowered in _TRUE_VALUES:
        return True
    if lowered in _FALSE_VALUES:
        return False
    raise ConfigurationError(f"{name} must be a boolean (true/false)")


def _parse_severity(env: Mapping[str, str], name: str, default: Severity) -> Severity:
    raw = env.get(name)
    if raw is None or not raw.strip():
        return default
    try:
        return Severity.parse(raw)
    except ValueError as exc:
        raise ConfigurationError(f"{name} must be one of INFO, WARNING, CRITICAL") from exc


def _parse_positive_int(env: Mapping[str, str], name: str, default: int) -> int:
    raw = env.get(name)
    if raw is None or not raw.strip():
        return default
    try:
        value = int(raw.strip())
    except ValueError as exc:
        raise ConfigurationError(f"{name} must be a positive integer") from exc
    if value <= 0:
        raise ConfigurationError(f"{name} must be a positive integer")
    return value


def _parse_non_negative_decimal(env: Mapping[str, str], name: str, default: Decimal) -> Decimal:
    raw = env.get(name)
    if raw is None or not raw.strip():
        return default
    try:
        value = Decimal(raw.strip())
    except InvalidOperation as exc:
        raise ConfigurationError(f"{name} must be a number >= 0") from exc
    if not value.is_finite() or value < 0:
        raise ConfigurationError(f"{name} must be a finite number >= 0")
    return value


def _parse_hosts(env: Mapping[str, str], name: str, default: tuple[str, ...]) -> tuple[str, ...]:
    raw = env.get(name)
    if raw is None:
        return default
    items = tuple(item.strip().lower() for item in raw.split(",") if item.strip())
    if not items:
        raise ConfigurationError(f"{name} must contain at least one host or suffix")
    for item in items:
        if "://" in item or "/" in item or ":" in item:
            raise ConfigurationError(f"{name} entries must be bare hosts or suffixes")
    return items


def load_settings(environ: Mapping[str, str] | None = None) -> Settings:
    """Load and validate settings from environment variables.

    Args:
        environ: Mapping to read from (defaults to ``os.environ``).

    Raises:
        ConfigurationError: if any value is missing/invalid or out of range.
    """
    env = os.environ if environ is None else environ
    environment_raw = env.get("ENVIRONMENT")
    if environment_raw is not None and not environment_raw.strip():
        raise ConfigurationError("ENVIRONMENT must be a non-empty string")
    environment = (environment_raw or DEFAULT_ENVIRONMENT).strip()
    region_raw = env.get("AWS_REGION")
    if region_raw is not None and not region_raw.strip():
        raise ConfigurationError("AWS_REGION must be a non-empty string")
    region = (region_raw or DEFAULT_REGION).strip()
    log_level_raw = env.get("LOG_LEVEL")
    log_level = _validate_log_level(
        log_level_raw if log_level_raw and log_level_raw.strip() else "INFO"
    )

    base_param_prefix = f"/autoscale-notify/{environment}"
    slack_param = env.get("SLACK_WEBHOOK_PARAM_NAME") or f"{base_param_prefix}/slack-webhook-url"
    teams_param = env.get("TEAMS_WEBHOOK_PARAM_NAME") or f"{base_param_prefix}/teams-webhook-url"
    sms_param = env.get("SMS_RECIPIENTS_PARAM_NAME") or f"{base_param_prefix}/sms-recipients"

    return Settings(
        environment=environment,
        region=region,
        log_level=log_level,
        alert_schema_version=ALERT_SCHEMA_VERSION,
        enable_email=_parse_bool(env, "ENABLE_EMAIL", True),
        email_min_severity=_parse_severity(env, "EMAIL_MIN_SEVERITY", Severity.WARNING),
        alerts_email_topic_arn=(env.get("ALERTS_EMAIL_TOPIC_ARN") or "").strip(),
        enable_slack=_parse_bool(env, "ENABLE_SLACK", False),
        slack_min_severity=_parse_severity(env, "SLACK_MIN_SEVERITY", Severity.WARNING),
        slack_webhook_param_name=slack_param.strip(),
        slack_allowed_hosts=_parse_hosts(env, "SLACK_ALLOWED_HOSTS", DEFAULT_SLACK_ALLOWED_HOSTS),
        enable_teams=_parse_bool(env, "ENABLE_TEAMS", False),
        teams_min_severity=_parse_severity(env, "TEAMS_MIN_SEVERITY", Severity.WARNING),
        teams_webhook_param_name=teams_param.strip(),
        teams_allowed_host_suffixes=_parse_hosts(
            env, "TEAMS_ALLOWED_HOST_SUFFIXES", DEFAULT_TEAMS_ALLOWED_HOST_SUFFIXES
        ),
        enable_sms=_parse_bool(env, "ENABLE_SMS", False),
        sms_min_severity=_parse_severity(env, "SMS_MIN_SEVERITY", Severity.CRITICAL),
        sms_recipients_param_name=sms_param.strip(),
        dispatcher_function_name=(env.get("DISPATCHER_FUNCTION_NAME") or "").strip(),
        enable_idempotency=_parse_bool(env, "ENABLE_IDEMPOTENCY", False),
        idempotency_table_name=(env.get("IDEMPOTENCY_TABLE_NAME") or "").strip(),
        dedupe_ttl_seconds=_parse_positive_int(
            env, "DEDUPE_TTL_SECONDS", DEFAULT_DEDUPE_TTL_SECONDS
        ),
        secret_cache_ttl_seconds=_parse_positive_int(
            env, "SECRET_CACHE_TTL_SECONDS", DEFAULT_SECRET_CACHE_TTL_SECONDS
        ),
        anomaly_critical_impact_usd=_parse_non_negative_decimal(
            env, "ANOMALY_CRITICAL_IMPACT_USD", DEFAULT_ANOMALY_CRITICAL_IMPACT_USD
        ),
    )
