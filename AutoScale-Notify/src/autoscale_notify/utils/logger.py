"""Structured JSON logging with defense-in-depth redaction.

Callers must still avoid logging secrets, webhook URLs, tokens, phone numbers,
email addresses, message bodies or full raw events. This module adds a second
layer of protection by redacting sensitive keys and common secret patterns.
"""

from __future__ import annotations

import json
import logging
import re
import sys
from collections.abc import Mapping
from datetime import UTC, datetime
from typing import Any, TextIO

from autoscale_notify.utils.errors import AutoScaleNotifyError

LOGGER_NAMESPACE = "autoscale_notify"
_HANDLER_MARKER = "_autoscale_notify_json_handler"
_MAX_DEPTH = 6
_MAX_ITEMS = 50
_RESERVED_FIELDS = frozenset({"timestamp", "level", "logger", "event", "traceback"})

_SENSITIVE_SUBSTRINGS = (
    "webhook",
    "token",
    "secret",
    "password",
    "passwd",
    "authorization",
    "cookie",
    "phone",
    "email",
    "body",
    "url",
    "uri",
    "endpoint",
    "recipient",
    "raw",
    "payload",
    "header",
    "signature",
    "credential",
    "sms",
)
_SENSITIVE_EXACT = frozenset({"message", "msg"})

_URL_PATTERN = re.compile(r"https?://[^\s\"'<>]+", re.IGNORECASE)
_EMAIL_PATTERN = re.compile(r"\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b")
_PHONE_PATTERN = re.compile(r"(?<!\w)(?:\+\d{8,15}|\d{3}[-.\s]\d{3}[-.\s]\d{4})(?!\w)")


def redact_text(text: str) -> str:
    """Redact URLs, email addresses and phone-number-like strings from text."""
    redacted = _URL_PATTERN.sub("[REDACTED_URL]", text)
    redacted = _EMAIL_PATTERN.sub("[REDACTED_EMAIL]", redacted)
    return _PHONE_PATTERN.sub("[REDACTED_PHONE]", redacted)


def _is_sensitive_key(key: str) -> bool:
    lowered = key.strip().lower()
    if lowered in _SENSITIVE_EXACT:
        return True
    return any(part in lowered for part in _SENSITIVE_SUBSTRINGS)


def redact_value(value: Any, *, _depth: int = 0, _seen: set[int] | None = None) -> Any:
    """Recursively return a JSON-safe, redacted copy of a log value."""
    if _depth > _MAX_DEPTH:
        return "[TRUNCATED]"
    if value is None or isinstance(value, bool | int | float):
        return value
    if isinstance(value, str):
        return redact_text(value)
    if isinstance(value, bytes | bytearray):
        return "[BINARY]"
    if isinstance(value, datetime):
        return value.astimezone(UTC).isoformat().replace("+00:00", "Z")

    if _seen is None:
        _seen = set()
    value_id = id(value)
    if value_id in _seen:
        return "[CIRCULAR]"

    if isinstance(value, Mapping):
        _seen.add(value_id)
        try:
            result: dict[str, Any] = {}
            for index, (key, item) in enumerate(value.items()):
                if index >= _MAX_ITEMS:
                    result["_truncated"] = True
                    break
                key_text = str(key)
                if _is_sensitive_key(key_text):
                    result[key_text] = "[REDACTED]"
                else:
                    result[key_text] = redact_value(item, _depth=_depth + 1, _seen=_seen)
            return result
        finally:
            _seen.discard(value_id)

    if isinstance(value, list | tuple | set | frozenset):
        _seen.add(value_id)
        try:
            items = list(value)
            redacted_items = [
                redact_value(item, _depth=_depth + 1, _seen=_seen) for item in items[:_MAX_ITEMS]
            ]
            if len(items) > _MAX_ITEMS:
                redacted_items.append("[TRUNCATED]")
            return redacted_items
        finally:
            _seen.discard(value_id)

    return redact_text(str(value))


class JsonFormatter(logging.Formatter):
    """Render log records as single-line JSON objects with redacted fields."""

    def format(self, record: logging.LogRecord) -> str:
        """Format a log record as JSON."""
        event = getattr(record, "event", None)
        if not isinstance(event, str) or not event:
            event = record.getMessage()

        fields = getattr(record, "fields", None)
        safe_fields: dict[str, Any] = {}
        if isinstance(fields, Mapping):
            for key, value in fields.items():
                key_text = str(key)
                if key_text in _RESERVED_FIELDS:
                    continue
                if _is_sensitive_key(key_text):
                    safe_fields[key_text] = "[REDACTED]"
                else:
                    safe_fields[key_text] = redact_value(value)

        payload: dict[str, Any] = {
            "timestamp": datetime.fromtimestamp(record.created, tz=UTC)
            .isoformat()
            .replace("+00:00", "Z"),
            "level": record.levelname,
            "logger": record.name,
            "event": redact_text(event),
            **safe_fields,
        }

        if record.exc_info and record.exc_info[0] is not None:
            traceback_text = self.formatException(record.exc_info)
            payload["traceback"] = redact_text(traceback_text)

        return json.dumps(payload, ensure_ascii=False, separators=(",", ":"), default=str)


def configure_logging(level: str = "INFO", stream: TextIO | None = None) -> logging.Logger:
    """Configure the ``autoscale_notify`` logger namespace to emit JSON logs.

    Args:
        level: Logging level name such as ``INFO`` or ``DEBUG``.
        stream: Optional output stream (defaults to ``sys.stdout``).

    Raises:
        ValueError: if ``level`` is not a valid logging level name.
    """
    normalized = level.strip().upper()
    level_value = logging.getLevelNamesMapping().get(normalized)
    if isinstance(level_value, bool) or level_value is None:
        raise ValueError(f"Invalid log level: {level!r}")

    logger = logging.getLogger(LOGGER_NAMESPACE)
    for existing in list(logger.handlers):
        if getattr(existing, _HANDLER_MARKER, False):
            logger.removeHandler(existing)

    handler = logging.StreamHandler(stream if stream is not None else sys.stdout)
    setattr(handler, _HANDLER_MARKER, True)
    handler.setFormatter(JsonFormatter())
    logger.addHandler(handler)
    logger.setLevel(level_value)
    logger.propagate = False
    return logger


def get_logger(name: str | None = None) -> logging.Logger:
    """Return a logger inside the configured ``autoscale_notify`` namespace."""
    root = logging.getLogger(LOGGER_NAMESPACE)
    has_json_handler = any(getattr(h, _HANDLER_MARKER, False) for h in root.handlers)
    if not has_json_handler:
        configure_logging()
    if not name:
        return root
    if name == LOGGER_NAMESPACE or name.startswith(f"{LOGGER_NAMESPACE}."):
        return logging.getLogger(name)
    return logging.getLogger(f"{LOGGER_NAMESPACE}.{name}")


def log_event(logger: logging.Logger, level: int, event: str, **fields: Any) -> None:
    """Emit a structured log event with optional redacted fields."""
    if not logger.isEnabledFor(level):
        return
    logger.log(level, event, extra={"event": event, "fields": fields})


def log_info(logger: logging.Logger, event: str, **fields: Any) -> None:
    """Emit an INFO structured log event."""
    log_event(logger, logging.INFO, event, **fields)


def log_warning(logger: logging.Logger, event: str, **fields: Any) -> None:
    """Emit a WARNING structured log event."""
    log_event(logger, logging.WARNING, event, **fields)


def log_error(logger: logging.Logger, event: str, **fields: Any) -> None:
    """Emit an ERROR structured log event."""
    log_event(logger, logging.ERROR, event, **fields)


def log_exception(
    logger: logging.Logger,
    event: str,
    error: BaseException,
    *,
    include_traceback: bool = True,
    **fields: Any,
) -> None:
    """Log an exception with safe metadata and redacted traceback."""
    error_code = error.code if isinstance(error, AutoScaleNotifyError) else "unexpected_error"
    safe_fields = dict(fields)
    safe_fields.setdefault("error_type", type(error).__name__)
    safe_fields.setdefault("error_code", error_code)
    if isinstance(error, AutoScaleNotifyError):
        safe_fields.setdefault("error_message", error.message)
    if not logger.isEnabledFor(logging.ERROR):
        return
    logger.error(
        event,
        exc_info=include_traceback,
        extra={"event": event, "fields": safe_fields},
    )
