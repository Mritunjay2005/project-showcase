"""Shared pytest fixtures and integration-test deselection.

Integration tests are deselected unless ``RUN_AWS_INTEGRATION_TESTS=1`` is set.
Even when set, they still require explicit owner approval before running.
"""

from __future__ import annotations

import json
import os
from pathlib import Path
from typing import Any

import pytest

FIXTURES_DIR = Path(__file__).resolve().parent / "fixtures" / "events"


def pytest_collection_modifyitems(config: pytest.Config, items: list[pytest.Item]) -> None:
    """Deselect integration tests unless the opt-in environment flag is set."""
    if os.environ.get("RUN_AWS_INTEGRATION_TESTS") == "1":
        return
    selected: list[pytest.Item] = []
    deselected: list[pytest.Item] = []
    for item in items:
        if "integration" in item.keywords:
            deselected.append(item)
        else:
            selected.append(item)
    if deselected:
        config.hook.pytest_deselected(items=deselected)
        items[:] = selected


def load_event_fixture(name: str) -> dict[str, Any]:
    """Load a JSON event fixture from ``tests/fixtures/events``."""
    path = FIXTURES_DIR / name
    loaded = json.loads(path.read_text(encoding="utf-8"))
    assert isinstance(loaded, dict)
    return loaded


@pytest.fixture
def event_fixture() -> Any:
    """Return a callable that loads a named JSON event fixture."""
    return load_event_fixture
