import copy
import json
import os
import sys

import pytest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

EXAMPLE = os.path.join(os.path.dirname(__file__), "..", "manifest", "example")


@pytest.fixture
def example_rows():
    with open(os.path.join(EXAMPLE, "manifest.jsonl"), encoding="utf-8") as f:
        return [json.loads(line) for line in f if line.strip()]


@pytest.fixture
def example_sources():
    with open(os.path.join(EXAMPLE, "sources.json"), encoding="utf-8") as f:
        return json.load(f)


@pytest.fixture
def write_manifest(tmp_path, example_sources):
    """Writes rows (and optionally sources) into a fresh manifest folder and returns its path."""

    def _write(rows, sources=None, skipped=None):
        folder = tmp_path / "manifest"
        folder.mkdir(exist_ok=True)
        (folder / "manifest.jsonl").write_text("".join(json.dumps(r) + "\n" for r in rows), encoding="utf-8")
        (folder / "sources.json").write_text(json.dumps(copy.deepcopy(sources or example_sources)), encoding="utf-8")
        if skipped is not None:
            (folder / "skipped.jsonl").write_text("".join(json.dumps(r) + "\n" for r in skipped), encoding="utf-8")
        return str(folder)

    return _write
