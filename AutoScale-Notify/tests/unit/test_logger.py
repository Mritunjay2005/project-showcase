"""Tests for structured JSON logging and redaction."""

from __future__ import annotations

import io
import json
import logging
from datetime import UTC, datetime

import pytest

from autoscale_notify.utils.errors import EventValidationError
from autoscale_notify.utils.logger import (
    JsonFormatter,
    configure_logging,
    get_logger,
    log_error,
    log_event,
    log_exception,
    log_info,
    log_warning,
    redact_text,
    redact_value,
)


def _read_lines(stream: io.StringIO) -> list[dict[str, object]]:
    return [json.loads(line) for line in stream.getvalue().splitlines() if line.strip()]


def test_redact_text_removes_urls_emails_and_phones() -> None:
    text = (
        "see https://hooks.slack.com/services/T000/B000/XXXXXX "
        "mail ops@example.com call +919876543210 or 555-123-4567 account 123456789012"
    )
    redacted = redact_text(text)
    assert "https://" not in redacted
    assert "hooks.slack.com" not in redacted
    assert "ops@example.com" not in redacted
    assert "+919876543210" not in redacted
    assert "555-123-4567" not in redacted
    assert "[REDACTED_URL]" in redacted
    assert "[REDACTED_EMAIL]" in redacted
    assert "[REDACTED_PHONE]" in redacted
    assert "123456789012" in redacted


def test_redact_value_handles_nested_and_special_values() -> None:
    now = datetime(2026, 12, 23, 10, 15, 30, tzinfo=UTC)
    value = {
        "safe": "ok",
        "webhook_url": "https://hooks.slack.com/services/SECRET",
        "nested": {"phone_number": "+919876543210", "note": "email a@b.co"},
        "items": [{"token": "abc"}, b"bytes", now],
        "bytearray": bytearray(b"x"),
        "count": 3,
        "flag": True,
        "empty": None,
    }
    redacted = redact_value(value)
    assert redacted["safe"] == "ok"
    assert redacted["webhook_url"] == "[REDACTED]"
    assert redacted["nested"]["phone_number"] == "[REDACTED]"
    assert redacted["nested"]["note"] == "email [REDACTED_EMAIL]"
    assert redacted["items"] == [{"token": "[REDACTED]"}, "[BINARY]", "2026-12-23T10:15:30Z"]
    assert redacted["bytearray"] == "[BINARY]"
    assert redacted["count"] == 3
    assert redacted["flag"] is True
    assert redacted["empty"] is None
    # Original input must not be mutated.
    assert value["webhook_url"].startswith("https://")


def test_redact_value_limits_depth_size_and_cycles() -> None:
    nested: object = "value"
    for _ in range(10):
        nested = {"next": nested}
    truncated = redact_value(nested)
    assert "[TRUNCATED]" in json.dumps(truncated)
    assert isinstance(truncated, dict)
    assert truncated["next"]["next"]["next"]["next"]["next"]["next"]["next"] == "[TRUNCATED]"

    big_list = list(range(100))
    redacted_list = redact_value(big_list)
    assert len(redacted_list) == 51
    assert redacted_list[-1] == "[TRUNCATED]"

    big_dict = {f"key{i}": i for i in range(100)}
    redacted_dict = redact_value(big_dict)
    assert redacted_dict["_truncated"] is True
    assert len(redacted_dict) == 51

    cyclic: list[object] = []
    cyclic.append(cyclic)
    assert redact_value(cyclic) == ["[CIRCULAR]"]

    cyclic_dict: dict[str, object] = {}
    cyclic_dict["self"] = cyclic_dict
    assert redact_value(cyclic_dict) == {"self": "[CIRCULAR]"}

    class Custom:
        def __str__(self) -> str:
            return "contact https://example.test/hook"

    assert redact_value(Custom()) == "contact [REDACTED_URL]"


def test_json_formatter_outputs_structured_redacted_json() -> None:
    stream = io.StringIO()
    configure_logging("INFO", stream)
    logger = get_logger("test")

    log_event(
        logger,
        logging.INFO,
        "alert.processed",
        severity="WARNING",
        webhook_url="https://hooks.slack.com/services/SECRET",
        detail="mail ops@example.com",
        nested={"authorization": "Bearer secret", "ok": "value"},
        message="raw message must be redacted",
        msg="raw msg must be redacted",
        timestamp="should-not-override",
        traceback="should-not-override",
    )

    records = _read_lines(stream)
    assert len(records) == 1
    record = records[0]
    assert record["level"] == "INFO"
    assert record["logger"] == "autoscale_notify.test"
    assert record["event"] == "alert.processed"
    assert record["severity"] == "WARNING"
    assert record["webhook_url"] == "[REDACTED]"
    assert record["detail"] == "mail [REDACTED_EMAIL]"
    assert record["nested"] == {"authorization": "[REDACTED]", "ok": "value"}
    assert record["message"] == "[REDACTED]"
    assert record["msg"] == "[REDACTED]"
    assert record["logger"] == "autoscale_notify.test"
    assert record["timestamp"] != "should-not-override"
    assert "traceback" not in record
    assert "hooks.slack.com" not in stream.getvalue()
    assert "Bearer secret" not in stream.getvalue()
    assert "ops@example.com" not in stream.getvalue()
    assert record["timestamp"].endswith("Z")


def test_convenience_log_helpers_and_level_filtering() -> None:
    stream = io.StringIO()
    configure_logging("WARNING", stream)
    logger = get_logger()

    log_info(logger, "info.event", value=1)
    log_warning(logger, "warning.event", value=2)
    log_error(logger, "error.event", value=3)

    records = _read_lines(stream)
    assert [record["event"] for record in records] == ["warning.event", "error.event"]
    assert [record["level"] for record in records] == ["WARNING", "ERROR"]


def test_configure_logging_replaces_previous_handler_and_rejects_bad_level() -> None:
    first = io.StringIO()
    second = io.StringIO()
    configure_logging("INFO", first)
    configure_logging("DEBUG", second)
    logger = get_logger("replace")
    log_info(logger, "only.second")
    assert first.getvalue() == ""
    assert _read_lines(second)[0]["event"] == "only.second"

    with pytest.raises(ValueError):
        configure_logging("VERBOSE")


def test_get_logger_namespace_rules() -> None:
    assert get_logger().name == "autoscale_notify"
    assert get_logger("autoscale_notify.services").name == "autoscale_notify.services"
    assert get_logger("services").name == "autoscale_notify.services"


def test_log_exception_redacts_message_and_traceback() -> None:
    stream = io.StringIO()
    configure_logging("ERROR", stream)
    logger = get_logger("exception")

    try:
        raise EventValidationError("delivery failed for https://hooks.slack.com/services/SECRET")
    except EventValidationError as error:
        log_exception(logger, "delivery.failed", error, attempt=2)

    output = stream.getvalue()
    assert "hooks.slack.com" not in output
    assert "SECRET" not in output
    record = _read_lines(stream)[0]
    assert record["event"] == "delivery.failed"
    assert record["error_type"] == "EventValidationError"
    assert record["error_code"] == "event_validation_error"
    assert record["attempt"] == 2
    assert "[REDACTED_URL]" in record["error_message"]
    assert "traceback" in record
    assert "[REDACTED_URL]" in record["traceback"]


def test_log_exception_unexpected_error_omits_message() -> None:
    stream = io.StringIO()
    configure_logging("ERROR", stream)
    logger = get_logger("exception")

    try:
        raise RuntimeError("opaque-secret-value")
    except RuntimeError as error:
        log_exception(logger, "unexpected.failure", error, include_traceback=False)

    output = stream.getvalue()
    assert "opaque-secret-value" not in output
    record = _read_lines(stream)[0]
    assert record["error_type"] == "RuntimeError"
    assert record["error_code"] == "unexpected_error"
    assert "error_message" not in record
    assert "traceback" not in record


def test_log_exception_respects_disabled_level() -> None:
    stream = io.StringIO()
    configure_logging("CRITICAL", stream)
    logger = get_logger("exception")
    log_exception(logger, "skipped.event", RuntimeError("x"))
    assert stream.getvalue() == ""


def test_formatter_uses_record_message_when_event_missing() -> None:
    formatter = JsonFormatter()
    record = logging.LogRecord(
        name="autoscale_notify.custom",
        level=logging.INFO,
        pathname=__file__,
        lineno=1,
        msg="plain message contact user@example.com",
        args=(),
        exc_info=None,
    )
    formatted = json.loads(formatter.format(record))
    assert formatted["event"] == "plain message contact [REDACTED_EMAIL]"
    assert formatted["level"] == "INFO"
