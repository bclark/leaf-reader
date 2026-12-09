"""Per-image license manifest for the Leaf Panels training set.

Every image the detector is trained or validated on must have a row in `manifest.jsonl` whose
`license_basis` is allowed by `policy.json`. The format is documented in
`training/manifest/README.md`; this module is the reference validator and the gate that
`leaf_training.train` calls before it reads a single pixel.

Standard library only, so the check runs anywhere (CI, a laptop without PyTorch).

Usage:
  python -m leaf_training.manifest <manifest dir> [--dataset-root DIR] [--strict-files]
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import struct
import sys
from dataclasses import dataclass, field
from datetime import datetime
from urllib.parse import urlsplit

DEFAULT_POLICY = os.path.join(os.path.dirname(__file__), "..", "manifest", "policy.json")
IMAGE_EXTENSIONS = (".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp", ".tif", ".tiff")
SYNTHETIC_BASIS = "leaf-synthetic"
STRICT_FOLDER = "images"  # the only folder --strict-files walks for unlisted images

_SHA256 = re.compile(r"^[0-9a-f]{64}$")
_REQUIRED_STRINGS = ("page_id", "file", "sha256", "source", "license_basis", "retrieved_at")
_SKIPPED_REQUIRED = ("source", "reason", "checked_at")


class ManifestError(Exception):
    """Raised when a manifest does not pass validation. `errors` lists every problem found."""

    def __init__(self, errors: list[str]):
        self.errors = errors
        shown = "\n  ".join(errors[:50])
        more = f"\n  ... and {len(errors) - 50} more" if len(errors) > 50 else ""
        kinds = "\n  ".join(f"{count:>6}  {kind}" for kind, count in summarize(errors))
        super().__init__(f"{len(errors)} manifest problem(s):\n  {shown}{more}\nBy kind:\n  {kinds}")


def summarize(messages: list[str]) -> list[tuple[str, int]]:
    """Groups messages by kind (location, numbers and quoted values removed), most common first."""
    counts: dict[str, int] = {}
    for message in messages:
        kind = message.split(": ", 1)[-1]
        kind = re.sub(r"'[^']*'", "'...'", kind)
        kind = re.sub(r"\b\d+\b", "N", kind)
        counts[kind] = counts.get(kind, 0) + 1
    return sorted(counts.items(), key=lambda item: (-item[1], item[0]))


@dataclass
class Manifest:
    rows: list[dict]
    sources: dict
    policy: dict
    by_file: dict[str, dict] = field(default_factory=dict)
    warnings: list[str] = field(default_factory=list)

    def __post_init__(self):
        self.by_file = {row["file"]: row for row in self.rows}


def sha256_file(path: str) -> str:
    digest = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def load_policy(path: str | None = None) -> dict:
    with open(path or DEFAULT_POLICY, encoding="utf-8") as f:
        return json.load(f)


def _is_url(value) -> bool:
    return isinstance(value, str) and value.startswith(("https://", "http://"))


def _is_timestamp(value) -> bool:
    if not isinstance(value, str) or not value:
        return False
    try:
        datetime.fromisoformat(value.replace("Z", "+00:00"))
        return True
    except ValueError:
        return False


def _safe_relative(path: str) -> bool:
    if not path or os.path.isabs(path) or "\\" in path:
        return False
    return ".." not in path.split("/")


def _read_jsonl(path: str, errors: list[str]) -> list[tuple[int, dict]]:
    out = []
    with open(path, encoding="utf-8") as f:
        for lineno, line in enumerate(f, 1):
            if not line.strip():
                continue
            try:
                obj = json.loads(line)
            except json.JSONDecodeError as e:
                errors.append(f"{os.path.basename(path)}:{lineno}: not valid JSON ({e.msg})")
                continue
            if not isinstance(obj, dict):
                errors.append(f"{os.path.basename(path)}:{lineno}: each line must be a JSON object")
                continue
            out.append((lineno, obj))
    return out


def _check_evidence(evidence, where: str, errors: list[str]) -> set[str]:
    """Validates an evidence list and returns the set of evidence types present."""
    types: set[str] = set()
    if not isinstance(evidence, list) or not evidence:
        errors.append(f"{where}: evidence must be a non-empty list")
        return types
    for i, item in enumerate(evidence):
        if not isinstance(item, dict):
            errors.append(f"{where}: evidence[{i}] must be an object")
            continue
        if not isinstance(item.get("type"), str) or not item["type"]:
            errors.append(f"{where}: evidence[{i}].type is required")
        else:
            types.add(item["type"])
        if not _is_url(item.get("url")) and not item.get("quote"):
            errors.append(f"{where}: evidence[{i}] needs a url or a quote")
        if not _is_timestamp(item.get("checked_at")):
            errors.append(f"{where}: evidence[{i}].checked_at must be an ISO 8601 timestamp")
    return types


def _check_basis(obj: dict, where: str, policy: dict, errors: list[str], synthetic_ok: bool) -> dict | None:
    """Checks license_basis against the policy and the rules that follow from it."""
    bases = policy["license_bases"]
    basis = obj.get("license_basis")
    rule = bases.get(basis) if isinstance(basis, str) else None
    if rule is None:
        errors.append(f"{where}: license_basis {basis!r} is not in policy.json")
        return None
    if basis == SYNTHETIC_BASIS and not synthetic_ok:
        errors.append(f"{where}: a component cannot itself be {SYNTHETIC_BASIS}")
    if rule.get("requires_credit") and not obj.get("credit_line"):
        errors.append(f"{where}: license_basis {basis} requires a credit_line")
    return rule


def _url_warnings(row: dict, where: str) -> list[str]:
    """Things that pass validation but usually mean item_url does not point at the book."""
    item, download = row.get("item_url"), row.get("download_url")
    if not _is_url(item):
        return []
    if item == download:
        return [f"{where}: item_url is the same as download_url; it should be the book or issue page"]
    parts = urlsplit(item)
    if parts.path in ("", "/") and not parts.query:
        return [f"{where}: item_url is a bare site root; it should be the book or issue page"]
    return []


def _check_row(row: dict, where: str, policy: dict, sources: dict, errors: list[str]) -> None:
    for key in _REQUIRED_STRINGS:
        if not isinstance(row.get(key), str) or not row[key]:
            errors.append(f"{where}: {key} is required")
    if isinstance(row.get("file"), str) and not _safe_relative(row["file"]):
        errors.append(f"{where}: file must be a relative path with forward slashes and no '..'")
    if isinstance(row.get("sha256"), str) and not _SHA256.match(row["sha256"]):
        errors.append(f"{where}: sha256 must be 64 lowercase hex characters")
    for key in ("width", "height"):
        if not isinstance(row.get(key), int) or isinstance(row.get(key), bool) or row[key] <= 0:
            errors.append(f"{where}: {key} must be a positive integer")
    if row.get("retrieved_at") and not _is_timestamp(row["retrieved_at"]):
        errors.append(f"{where}: retrieved_at must be an ISO 8601 timestamp")

    source = row.get("source")
    if source in policy.get("excluded_sources", []):
        errors.append(f"{where}: source {source!r} is excluded by policy.json")
    elif isinstance(source, str) and source and source not in sources:
        errors.append(f"{where}: source {source!r} has no entry in sources.json")

    rule = _check_basis(row, where, policy, errors, synthetic_ok=True)
    if rule is None:
        return
    if row.get("tier") != rule["tier"]:
        errors.append(f"{where}: tier must be {rule['tier']} for license_basis {row['license_basis']}")
    if rule.get("requires_urls"):
        for key in ("item_url", "download_url"):
            if not _is_url(row.get(key)):
                errors.append(f"{where}: {key} must be an http(s) URL")
    if rule.get("requires_credit") and not row.get("creators"):
        errors.append(f"{where}: license_basis {row['license_basis']} requires creators")
    if "obligations" in row and not isinstance(row["obligations"], list):
        errors.append(f"{where}: obligations must be a list")

    types = _check_evidence(row.get("evidence"), where, errors)
    for needed in rule.get("required_evidence", []):
        if needed not in types:
            errors.append(f"{where}: license_basis {row['license_basis']} needs evidence of type {needed!r}")

    if row["license_basis"] == SYNTHETIC_BASIS:
        components = row.get("components")
        if not isinstance(components, list) or not components:
            errors.append(f"{where}: {SYNTHETIC_BASIS} rows must list their art in components")
            return
        for i, comp in enumerate(components):
            cwhere = f"{where}: components[{i}]"
            if not isinstance(comp, dict):
                errors.append(f"{cwhere} must be an object")
                continue
            if not isinstance(comp.get("sha256"), str) or not _SHA256.match(comp["sha256"]):
                errors.append(f"{cwhere}.sha256 must be 64 lowercase hex characters")
            if not _is_url(comp.get("download_url")):
                errors.append(f"{cwhere}.download_url must be an http(s) URL")
            _check_basis(comp, cwhere, policy, errors, synthetic_ok=False)


def _check_sources(sources, errors: list[str]) -> dict:
    if not isinstance(sources, dict):
        errors.append("sources.json: must be an object keyed by source id")
        return {}
    for sid, entry in sources.items():
        where = f"sources.json: {sid}"
        if not isinstance(entry, dict):
            errors.append(f"{where}: must be an object")
            continue
        if not entry.get("name"):
            errors.append(f"{where}: name is required")
        if not _is_url(entry.get("terms_url")) and not entry.get("terms_note"):
            errors.append(f"{where}: terms_url (or terms_note when there is no page) is required")
        if not _is_timestamp(entry.get("terms_read_at")):
            errors.append(f"{where}: terms_read_at must be an ISO 8601 timestamp")
        if not isinstance(entry.get("obligations", []), list):
            errors.append(f"{where}: obligations must be a list")
    return sources


def image_size(path: str) -> tuple[int, int] | None:
    """Reads width and height of a PNG or JPEG without third-party libraries; None if unknown."""
    with open(path, "rb") as f:
        head = f.read(32)
        if head[:8] == b"\x89PNG\r\n\x1a\n":
            return struct.unpack(">II", head[16:24])
        if head[:2] != b"\xff\xd8":
            return None
        f.seek(2)
        while True:
            marker = f.read(2)
            if len(marker) < 2 or marker[0] != 0xFF:
                return None
            code = marker[1]
            if code in (0xD8, 0x01) or 0xD0 <= code <= 0xD7:
                continue
            raw = f.read(2)
            if len(raw) < 2:
                return None
            length = struct.unpack(">H", raw)[0]
            if 0xC0 <= code <= 0xCF and code not in (0xC4, 0xC8, 0xCC):
                data = f.read(5)
                if len(data) < 5:
                    return None
                height, width = struct.unpack(">HH", data[1:5])
                return width, height
            f.seek(length - 2, os.SEEK_CUR)


def check_files(manifest: Manifest, dataset_root: str, files: list[str] | None = None,
                strict: bool = False) -> list[str]:
    """Checks that listed images exist under dataset_root and match sha256, width and height.

    `files` limits the check to those manifest paths. With `strict`, any image file under
    `<dataset_root>/images/` that has no manifest row is also an error. Only `images/` is walked,
    so review material (thumbnails, contact sheets, quarantined pages) can sit beside it.
    """
    errors: list[str] = []
    for rel in (files if files is not None else list(manifest.by_file)):
        row = manifest.by_file.get(rel)
        if row is None:
            errors.append(f"{rel}: not in the manifest")
            continue
        path = os.path.join(dataset_root, rel)
        if not os.path.isfile(path):
            errors.append(f"{rel}: file is missing under {dataset_root}")
            continue
        if sha256_file(path) != row["sha256"]:
            errors.append(f"{rel}: sha256 does not match the manifest")
            continue
        size = image_size(path)
        if size is not None and tuple(size) != (row["width"], row["height"]):
            errors.append(f"{rel}: is {size[0]}x{size[1]}, manifest says {row['width']}x{row['height']}")
    if strict:
        for base, _dirs, names in os.walk(os.path.join(dataset_root, STRICT_FOLDER)):
            for name in names:
                if not name.lower().endswith(IMAGE_EXTENSIONS):
                    continue
                rel = os.path.relpath(os.path.join(base, name), dataset_root).replace(os.sep, "/")
                if rel not in manifest.by_file:
                    errors.append(f"{rel}: image is under {STRICT_FOLDER}/ but not in the manifest")
    return errors


def load_manifest(manifest_dir: str, policy_path: str | None = None) -> Manifest:
    """Loads and validates `manifest.jsonl`, `sources.json` and (if present) `skipped.jsonl`.

    Raises ManifestError listing every problem. File contents on disk are checked separately
    by `check_files`.
    """
    errors: list[str] = []
    policy = load_policy(policy_path)

    manifest_path = os.path.join(manifest_dir, "manifest.jsonl")
    sources_path = os.path.join(manifest_dir, "sources.json")
    for required in (manifest_path, sources_path):
        if not os.path.isfile(required):
            errors.append(f"{required}: file is missing")
    if errors:
        raise ManifestError(errors)

    try:
        with open(sources_path, encoding="utf-8") as f:
            sources = _check_sources(json.load(f), errors)
    except json.JSONDecodeError as e:
        errors.append(f"sources.json: not valid JSON ({e.msg})")
        sources = {}

    rows: list[dict] = []
    warnings: list[str] = []
    seen: dict[str, dict[str, int]] = {"page_id": {}, "file": {}, "sha256": {}}
    for lineno, row in _read_jsonl(manifest_path, errors):
        where = f"manifest.jsonl:{lineno}"
        _check_row(row, where, policy, sources, errors)
        warnings.extend(_url_warnings(row, where))
        for key, index in seen.items():
            value = row.get(key)
            if not isinstance(value, str):
                continue
            if value in index:
                errors.append(f"{where}: duplicate {key} (first seen on line {index[value]})")
            else:
                index[value] = lineno
        rows.append(row)

    skipped_path = os.path.join(manifest_dir, "skipped.jsonl")
    if os.path.isfile(skipped_path):
        for lineno, row in _read_jsonl(skipped_path, errors):
            where = f"skipped.jsonl:{lineno}"
            for key in _SKIPPED_REQUIRED:
                if not isinstance(row.get(key), str) or not row[key]:
                    errors.append(f"{where}: {key} is required")

    if errors:
        raise ManifestError(errors)
    return Manifest(rows=rows, sources=sources, policy=policy, warnings=warnings)


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="Validate a Leaf Panels license manifest.")
    ap.add_argument("manifest_dir", help="folder holding manifest.jsonl and sources.json")
    ap.add_argument("--dataset-root", help="also check each image's presence, sha256 and size")
    ap.add_argument("--strict-files", action="store_true",
                    help="with --dataset-root: fail on any image file under images/ that has no manifest row")
    ap.add_argument("--policy", help="alternative policy.json (default: training/manifest/policy.json)")
    a = ap.parse_args(argv)

    try:
        manifest = load_manifest(a.manifest_dir, a.policy)
        if a.dataset_root:
            errors = check_files(manifest, a.dataset_root, strict=a.strict_files)
            if errors:
                raise ManifestError(errors)
    except ManifestError as e:
        print(e, file=sys.stderr)
        return 1

    if manifest.warnings:
        print(f"{len(manifest.warnings)} warning(s), not failures:", file=sys.stderr)
        for kind, count in summarize(manifest.warnings):
            print(f"  {count:>6}  {kind}", file=sys.stderr)
        for warning in manifest.warnings[:20]:
            print(f"  {warning}", file=sys.stderr)

    by_basis: dict[str, int] = {}
    for row in manifest.rows:
        by_basis[row["license_basis"]] = by_basis.get(row["license_basis"], 0) + 1
    print(f"OK: {len(manifest.rows)} page(s) from {len({r['source'] for r in manifest.rows})} source(s)")
    for basis, count in sorted(by_basis.items()):
        print(f"  {basis}: {count}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
