"""Error hierarchy for AutoScale Notify.

Permanent errors are acknowledged and dropped by queue processors; transient
errors are returned as SQS ``batchItemFailures`` so the message is retried and
eventually moved to the DLQ. Error messages and details must never contain
secrets (webhook URLs, tokens, phone numbers, email addresses or raw events).
"""

from __future__ import annotations

from collections.abc import Mapping
from typing import Any


class AutoScaleNotifyError(Exception):
    """Base class for all AutoScale Notify errors."""

    code: str = "internal_error"

    def __init__(
        self,
        message: str,
        *,
        code: str | None = None,
        details: Mapping[str, Any] | None = None,
    ) -> None:
        """Create an error with a safe message, stable code and optional safe details."""
        super().__init__(message)
        self.message = message
        if code is not None:
            self.code = code
        self.details: dict[str, Any] = dict(details or {})


class PermanentError(AutoScaleNotifyError):
    """An error that will not succeed on retry; message should be acknowledged."""

    code = "permanent_error"


class TransientError(AutoScaleNotifyError):
    """A temporary error; the message should be retried."""

    code = "transient_error"


class ValidationError(PermanentError):
    """Input failed validation."""

    code = "validation_error"


class EventValidationError(ValidationError):
    """An event payload is malformed or missing required fields."""

    code = "event_validation_error"


class UnsupportedEventError(PermanentError):
    """An event type or source is not supported and should be acknowledged/dropped."""

    code = "unsupported_event"


class ConfigurationError(PermanentError):
    """Configuration is missing or invalid."""

    code = "configuration_error"


class ProviderError(AutoScaleNotifyError):
    """A notification provider failed to render or deliver an alert."""

    code = "provider_error"

    def __init__(
        self,
        message: str,
        *,
        provider: str | None = None,
        status_code: int | None = None,
        retryable: bool = False,
        code: str | None = None,
        details: Mapping[str, Any] | None = None,
    ) -> None:
        """Create a provider error without embedding secret values."""
        super().__init__(message, code=code, details=details)
        self.provider = provider
        self.status_code = status_code
        self.retryable = retryable


class EnrichmentError(TransientError):
    """Optional metadata enrichment failed; delivery continues degraded."""

    code = "enrichment_error"
