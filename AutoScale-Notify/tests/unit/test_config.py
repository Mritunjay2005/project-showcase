"""Tests for environment-driven configuration."""

from __future__ import annotations

from decimal import Decimal

import pytest

from autoscale_notify.models.alerts import Severity
from autoscale_notify.utils.config import (
    DEFAULT_DEDUPE_TTL_SECONDS,
    DEFAULT_SECRET_CACHE_TTL_SECONDS,
    Settings,
    load_settings,
)
from autoscale_notify.utils.errors import ConfigurationError


def test_defaults_when_environment_empty() -> None:
    settings = load_settings({})

    assert settings.environment == "dev"
    assert settings.region == "ap-south-1"
    assert settings.log_level == "INFO"
    assert settings.alert_schema_version == "1.0"
    assert settings.enable_email is True
    assert settings.email_min_severity is Severity.WARNING
    assert settings.alerts_email_topic_arn == ""
    assert settings.enable_slack is False
    assert settings.enable_teams is False
    assert settings.enable_sms is False
    assert settings.slack_min_severity is Severity.WARNING
    assert settings.teams_min_severity is Severity.WARNING
    assert settings.sms_min_severity is Severity.CRITICAL
    assert settings.slack_webhook_param_name == "/autoscale-notify/dev/slack-webhook-url"
    assert settings.teams_webhook_param_name == "/autoscale-notify/dev/teams-webhook-url"
    assert settings.sms_recipients_param_name == "/autoscale-notify/dev/sms-recipients"
    assert settings.slack_allowed_hosts == ("hooks.slack.com",)
    assert "logic.azure.com" in settings.teams_allowed_host_suffixes
    assert settings.dispatcher_function_name == ""
    assert settings.enable_idempotency is False
    assert settings.idempotency_table_name == ""
    assert settings.dedupe_ttl_seconds == DEFAULT_DEDUPE_TTL_SECONDS
    assert settings.secret_cache_ttl_seconds == DEFAULT_SECRET_CACHE_TTL_SECONDS
    assert settings.anomaly_critical_impact_usd == Decimal("10")
    assert settings.secret_param_names() == {}


def test_environment_overrides_and_parsing() -> None:
    env = {
        "ENVIRONMENT": "prod",
        "AWS_REGION": "ap-southeast-1",
        "LOG_LEVEL": "debug",
        "ENABLE_EMAIL": "false",
        "EMAIL_MIN_SEVERITY": "info",
        "ALERTS_EMAIL_TOPIC_ARN": "arn:aws:sns:ap-southeast-1:123456789012:alerts-email",
        "ENABLE_SLACK": "yes",
        "SLACK_MIN_SEVERITY": "critical",
        "SLACK_WEBHOOK_PARAM_NAME": "/custom/slack",
        "SLACK_ALLOWED_HOSTS": " Hooks.Slack.com , example.internal ",
        "ENABLE_TEAMS": "1",
        "TEAMS_MIN_SEVERITY": "warning",
        "TEAMS_WEBHOOK_PARAM_NAME": "/custom/teams",
        "TEAMS_ALLOWED_HOST_SUFFIXES": "Example.COM, logic.azure.com",
        "ENABLE_SMS": "on",
        "SMS_MIN_SEVERITY": "CRITICAL",
        "SMS_RECIPIENTS_PARAM_NAME": "/custom/sms",
        "DISPATCHER_FUNCTION_NAME": "autoscale-notify-prod-dispatcher",
        "ENABLE_IDEMPOTENCY": "TRUE",
        "IDEMPOTENCY_TABLE_NAME": "idempotency-table",
        "DEDUPE_TTL_SECONDS": "3600",
        "SECRET_CACHE_TTL_SECONDS": "60",
        "ANOMALY_CRITICAL_IMPACT_USD": "25.5",
    }
    settings = load_settings(env)

    assert settings.environment == "prod"
    assert settings.region == "ap-southeast-1"
    assert settings.log_level == "DEBUG"
    assert settings.enable_email is False
    assert settings.email_min_severity is Severity.INFO
    assert settings.alerts_email_topic_arn.endswith("alerts-email")
    assert settings.enable_slack is True
    assert settings.slack_min_severity is Severity.CRITICAL
    assert settings.slack_webhook_param_name == "/custom/slack"
    assert settings.slack_allowed_hosts == ("hooks.slack.com", "example.internal")
    assert settings.enable_teams is True
    assert settings.teams_webhook_param_name == "/custom/teams"
    assert settings.teams_allowed_host_suffixes == ("example.com", "logic.azure.com")
    assert settings.enable_sms is True
    assert settings.sms_recipients_param_name == "/custom/sms"
    assert settings.dispatcher_function_name == "autoscale-notify-prod-dispatcher"
    assert settings.enable_idempotency is True
    assert settings.idempotency_table_name == "idempotency-table"
    assert settings.dedupe_ttl_seconds == 3600
    assert settings.secret_cache_ttl_seconds == 60
    assert settings.anomaly_critical_impact_usd == Decimal("25.5")
    assert settings.secret_param_names() == {
        "slack": "/custom/slack",
        "teams": "/custom/teams",
        "sms": "/custom/sms",
    }


def test_environment_dependent_default_parameter_names() -> None:
    settings = load_settings({"ENVIRONMENT": "prod"})
    assert settings.slack_webhook_param_name == "/autoscale-notify/prod/slack-webhook-url"
    assert settings.teams_webhook_param_name == "/autoscale-notify/prod/teams-webhook-url"
    assert settings.sms_recipients_param_name == "/autoscale-notify/prod/sms-recipients"


@pytest.mark.parametrize("value", ["1", "true", "TRUE", "yes", "on"])
def test_boolean_truthy_values(value: str) -> None:
    assert load_settings({"ENABLE_SLACK": value}).enable_slack is True


@pytest.mark.parametrize("value", ["0", "false", "FALSE", "no", "off"])
def test_boolean_falsy_values(value: str) -> None:
    assert load_settings({"ENABLE_SLACK": value}).enable_slack is False


def test_blank_values_fall_back_to_defaults() -> None:
    settings = load_settings({"LOG_LEVEL": "  ", "ENABLE_SLACK": " ", "DEDUPE_TTL_SECONDS": ""})
    assert settings.log_level == "INFO"
    assert settings.enable_slack is False
    assert settings.dedupe_ttl_seconds == DEFAULT_DEDUPE_TTL_SECONDS


@pytest.mark.parametrize(
    ("env", "expected"),
    [
        ({"LOG_LEVEL": "VERBOSE"}, "LOG_LEVEL"),
        ({"ENABLE_EMAIL": "maybe"}, "ENABLE_EMAIL"),
        ({"EMAIL_MIN_SEVERITY": "FATAL"}, "EMAIL_MIN_SEVERITY"),
        ({"SLACK_MIN_SEVERITY": "2"}, "SLACK_MIN_SEVERITY"),
        ({"ENABLE_IDEMPOTENCY": "yep"}, "ENABLE_IDEMPOTENCY"),
        ({"DEDUPE_TTL_SECONDS": "0"}, "DEDUPE_TTL_SECONDS"),
        ({"DEDUPE_TTL_SECONDS": "abc"}, "DEDUPE_TTL_SECONDS"),
        ({"DEDUPE_TTL_SECONDS": "-5"}, "DEDUPE_TTL_SECONDS"),
        ({"SECRET_CACHE_TTL_SECONDS": "0"}, "SECRET_CACHE_TTL_SECONDS"),
        ({"ANOMALY_CRITICAL_IMPACT_USD": "-1"}, "ANOMALY_CRITICAL_IMPACT_USD"),
        ({"ANOMALY_CRITICAL_IMPACT_USD": "NaN"}, "ANOMALY_CRITICAL_IMPACT_USD"),
        ({"ANOMALY_CRITICAL_IMPACT_USD": "abc"}, "ANOMALY_CRITICAL_IMPACT_USD"),
        ({"SLACK_ALLOWED_HOSTS": ""}, "SLACK_ALLOWED_HOSTS"),
        ({"SLACK_ALLOWED_HOSTS": "https://hooks.slack.com"}, "SLACK_ALLOWED_HOSTS"),
        ({"SLACK_ALLOWED_HOSTS": "hooks.slack.com/path"}, "SLACK_ALLOWED_HOSTS"),
        ({"SLACK_ALLOWED_HOSTS": "hooks.slack.com:443"}, "SLACK_ALLOWED_HOSTS"),
        ({"ENVIRONMENT": " "}, "ENVIRONMENT"),
        ({"AWS_REGION": " "}, "AWS_REGION"),
    ],
)
def test_invalid_environment_values_raise_configuration_error(
    env: dict[str, str], expected: str
) -> None:
    with pytest.raises(ConfigurationError, match=expected):
        load_settings(env)


def test_settings_post_init_validation() -> None:
    with pytest.raises(ConfigurationError):
        Settings(environment="")
    with pytest.raises(ConfigurationError):
        Settings(region="")
    with pytest.raises(ConfigurationError):
        Settings(log_level="NOPE")
    with pytest.raises(ConfigurationError):
        Settings(dedupe_ttl_seconds=0)
    with pytest.raises(ConfigurationError):
        Settings(secret_cache_ttl_seconds=-1)
    with pytest.raises(ConfigurationError):
        Settings(anomaly_critical_impact_usd=10)  # type: ignore[arg-type]
    with pytest.raises(ConfigurationError):
        Settings(anomaly_critical_impact_usd=Decimal("-1"))
    with pytest.raises(ConfigurationError):
        Settings(anomaly_critical_impact_usd=Decimal("NaN"))
    with pytest.raises(ConfigurationError):
        Settings(log_level=123)  # type: ignore[arg-type]


def test_validate_for_processor() -> None:
    with pytest.raises(ConfigurationError, match="DISPATCHER_FUNCTION_NAME"):
        load_settings({}).validate_for_processor()

    with pytest.raises(ConfigurationError, match="IDEMPOTENCY_TABLE_NAME"):
        load_settings(
            {
                "DISPATCHER_FUNCTION_NAME": "dispatcher",
                "ENABLE_IDEMPOTENCY": "true",
            }
        ).validate_for_processor()

    settings = load_settings({"DISPATCHER_FUNCTION_NAME": "dispatcher"})
    assert settings.validate_for_processor() is None

    settings_with_dedupe = load_settings(
        {
            "DISPATCHER_FUNCTION_NAME": "dispatcher",
            "ENABLE_IDEMPOTENCY": "true",
            "IDEMPOTENCY_TABLE_NAME": "table",
        }
    )
    assert settings_with_dedupe.validate_for_processor() is None


def test_validate_for_dispatcher() -> None:
    with pytest.raises(ConfigurationError, match="ALERTS_EMAIL_TOPIC_ARN"):
        load_settings({}).validate_for_dispatcher()

    email_disabled = load_settings({"ENABLE_EMAIL": "false"})
    assert email_disabled.validate_for_dispatcher() is None

    valid_email = load_settings({"ALERTS_EMAIL_TOPIC_ARN": "arn:aws:sns:ap-south-1:1:t"})
    assert valid_email.validate_for_dispatcher() is None

    with pytest.raises(ConfigurationError, match="SLACK_WEBHOOK_PARAM_NAME"):
        Settings(
            alerts_email_topic_arn="arn:t",
            enable_slack=True,
            slack_webhook_param_name="",
        ).validate_for_dispatcher()

    with pytest.raises(ConfigurationError, match="SLACK_ALLOWED_HOSTS"):
        Settings(
            alerts_email_topic_arn="arn:t",
            enable_slack=True,
            slack_webhook_param_name="/p",
            slack_allowed_hosts=(),
        ).validate_for_dispatcher()

    with pytest.raises(ConfigurationError, match="TEAMS_WEBHOOK_PARAM_NAME"):
        Settings(
            alerts_email_topic_arn="arn:t",
            enable_teams=True,
            teams_webhook_param_name="",
        ).validate_for_dispatcher()

    with pytest.raises(ConfigurationError, match="TEAMS_ALLOWED_HOST_SUFFIXES"):
        Settings(
            alerts_email_topic_arn="arn:t",
            enable_teams=True,
            teams_webhook_param_name="/p",
            teams_allowed_host_suffixes=(),
        ).validate_for_dispatcher()

    with pytest.raises(ConfigurationError, match="SMS_RECIPIENTS_PARAM_NAME"):
        Settings(
            alerts_email_topic_arn="arn:t",
            enable_sms=True,
            sms_recipients_param_name="",
        ).validate_for_dispatcher()

    valid_all = load_settings(
        {
            "ALERTS_EMAIL_TOPIC_ARN": "arn:t",
            "ENABLE_SLACK": "true",
            "SLACK_WEBHOOK_PARAM_NAME": "/s",
            "ENABLE_TEAMS": "true",
            "TEAMS_WEBHOOK_PARAM_NAME": "/t",
            "ENABLE_SMS": "true",
            "SMS_RECIPIENTS_PARAM_NAME": "/sms",
        }
    )
    assert valid_all.validate_for_dispatcher() is None
    assert valid_all.secret_param_names() == {"slack": "/s", "teams": "/t", "sms": "/sms"}
