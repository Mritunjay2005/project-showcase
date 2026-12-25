"""Tests for the error hierarchy."""

from __future__ import annotations

import pytest

from autoscale_notify.utils.errors import (
    AutoScaleNotifyError,
    ConfigurationError,
    EnrichmentError,
    EventValidationError,
    PermanentError,
    ProviderError,
    TransientError,
    UnsupportedEventError,
    ValidationError,
)


def test_error_hierarchy() -> None:
    assert issubclass(PermanentError, AutoScaleNotifyError)
    assert issubclass(TransientError, AutoScaleNotifyError)
    assert issubclass(ValidationError, PermanentError)
    assert issubclass(EventValidationError, ValidationError)
    assert issubclass(UnsupportedEventError, PermanentError)
    assert issubclass(ConfigurationError, PermanentError)
    assert issubclass(EnrichmentError, TransientError)


def test_base_error_defaults_and_details_copy() -> None:
    details = {"field": "detail.alarmName"}
    error = AutoScaleNotifyError("safe message", code="custom_code", details=details)
    details["field"] = "mutated"

    assert error.message == "safe message"
    assert str(error) == "safe message"
    assert error.code == "custom_code"
    assert error.details == {"field": "detail.alarmName"}


def test_base_error_default_code() -> None:
    assert AutoScaleNotifyError("x").code == "internal_error"
    assert EventValidationError("x").code == "event_validation_error"
    assert UnsupportedEventError("x").code == "unsupported_event"
    assert ConfigurationError("x").code == "configuration_error"


def test_provider_error_fields() -> None:
    error = ProviderError(
        "slack delivery failed",
        provider="slack",
        status_code=429,
        retryable=True,
        details={"attempt": 1},
    )
    assert isinstance(error, AutoScaleNotifyError)
    assert error.provider == "slack"
    assert error.status_code == 429
    assert error.retryable is True
    assert error.code == "provider_error"
    assert error.details == {"attempt": 1}


def test_provider_error_defaults_and_code_override() -> None:
    error = ProviderError("failed", code="teams_http_error")
    assert error.provider is None
    assert error.status_code is None
    assert error.retryable is False
    assert error.code == "teams_http_error"


@pytest.mark.parametrize(
    "error",
    [
        PermanentError("p"),
        TransientError("t"),
        ValidationError("v"),
        EnrichmentError("e"),
    ],
)
def test_subclasses_accept_message(error: AutoScaleNotifyError) -> None:
    assert str(error)
    assert isinstance(error.code, str)
