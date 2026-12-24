import copy
import os

import pytest

from leaf_training.manifest import (ManifestError, check_files, image_size, load_manifest, main, sha256_file)

EXAMPLE = os.path.join(os.path.dirname(__file__), "..", "manifest", "example")


def errors_for(write_manifest, rows, **kw):
    with pytest.raises(ManifestError) as caught:
        load_manifest(write_manifest(rows, **kw))
    return "\n".join(caught.value.errors)


def test_example_manifest_is_valid():
    manifest = load_manifest(EXAMPLE)
    assert len(manifest.rows) == 3
    assert main([EXAMPLE]) == 0


def test_unknown_license_basis_is_rejected(write_manifest, example_rows):
    example_rows[0]["license_basis"] = "cc-by-nc-4.0"
    assert "not in policy.json" in errors_for(write_manifest, example_rows)


def test_excluded_source_is_rejected(write_manifest, example_rows, example_sources):
    example_rows[1]["source"] = "pepper_and_carrot"
    example_sources["pepper_and_carrot"] = dict(example_sources["example_author"])
    assert "excluded by policy.json" in errors_for(write_manifest, example_rows, sources=example_sources)


def test_source_must_be_declared(write_manifest, example_rows):
    example_rows[0]["source"] = "somewhere_else"
    assert "no entry in sources.json" in errors_for(write_manifest, example_rows)


def test_non_renewal_needs_a_renewal_check(write_manifest, example_rows):
    example_rows[0]["evidence"][0]["type"] = "note"
    assert "needs evidence of type 'renewal-check'" in errors_for(write_manifest, example_rows)


def test_evidence_is_required(write_manifest, example_rows):
    example_rows[0]["evidence"] = []
    assert "evidence must be a non-empty list" in errors_for(write_manifest, example_rows)


def test_tier_must_match_basis(write_manifest, example_rows):
    example_rows[0]["tier"] = 1
    assert "tier must be 2" in errors_for(write_manifest, example_rows)


def test_cc_by_needs_credit_line_and_creators(write_manifest, example_rows):
    example_rows[1]["credit_line"] = None
    example_rows[1]["creators"] = []
    errors = errors_for(write_manifest, example_rows)
    assert "requires a credit_line" in errors and "requires creators" in errors


def test_real_pages_need_urls_but_synthetic_pages_do_not(write_manifest, example_rows):
    example_rows[0]["download_url"] = None
    errors = errors_for(write_manifest, example_rows)
    assert "manifest.jsonl:1: download_url" in errors
    assert "manifest.jsonl:3" not in errors


def test_synthetic_components_must_be_cleared(write_manifest, example_rows):
    example_rows[2]["components"][0]["license_basis"] = "unknown"
    assert "components[0]: license_basis" in errors_for(write_manifest, example_rows)
    example_rows[2]["components"] = []
    assert "must list their art in components" in errors_for(write_manifest, example_rows)


def test_duplicates_are_rejected(write_manifest, example_rows):
    twin = copy.deepcopy(example_rows[0])
    twin["page_id"] += "-again"
    twin["file"] = "images/other.jpg"
    assert "duplicate sha256" in errors_for(write_manifest, example_rows + [twin])


def test_unsafe_paths_and_bad_hashes_are_rejected(write_manifest, example_rows):
    example_rows[0]["file"] = "../outside.jpg"
    example_rows[1]["sha256"] = "ABC"
    errors = errors_for(write_manifest, example_rows)
    assert "relative path" in errors and "64 lowercase hex" in errors


def test_broken_json_line_is_reported_with_its_line(write_manifest, example_rows):
    folder = write_manifest(example_rows)
    with open(os.path.join(folder, "manifest.jsonl"), "a") as f:
        f.write("{not json\n")
    with pytest.raises(ManifestError) as caught:
        load_manifest(folder)
    assert "manifest.jsonl:4: not valid JSON" in caught.value.errors[0]


def test_skipped_rows_need_a_reason(write_manifest, example_rows):
    errors = errors_for(write_manifest, example_rows, skipped=[{"source": "example_archive", "checked_at": "2026-12-08"}])
    assert "skipped.jsonl:1: reason is required" in errors


def _dataset(tmp_path, write_manifest, example_rows):
    from PIL import Image

    root = tmp_path / "dataset"
    rows = []
    for i, row in enumerate(example_rows):
        path = root / row["file"]
        path.parent.mkdir(parents=True, exist_ok=True)
        Image.new("RGB", (60 + i, 90), (i * 40, 10, 10)).save(path)
        rows.append({**row, "sha256": sha256_file(str(path)), "width": 60 + i, "height": 90})
    return str(root), rows, load_manifest(write_manifest(rows))


def test_files_on_disk_must_match(tmp_path, write_manifest, example_rows):
    from PIL import Image

    root, rows, manifest = _dataset(tmp_path, write_manifest, example_rows)
    assert check_files(manifest, root, strict=True) == []
    assert image_size(os.path.join(root, rows[0]["file"])) == (60, 90)

    Image.new("RGB", (60, 90), (1, 2, 3)).save(os.path.join(root, rows[0]["file"]))
    os.remove(os.path.join(root, rows[1]["file"]))
    Image.new("RGB", (5, 5)).save(os.path.join(root, "images", "stray.png"))
    errors = "\n".join(check_files(manifest, root, strict=True))
    assert "sha256 does not match" in errors
    assert "file is missing" in errors
    assert "images/stray.png: image is under images/ but not in the manifest" in errors
    assert check_files(manifest, root, files=["images/stray.png"]) == ["images/stray.png: not in the manifest"]


def test_size_mismatch_is_reported(tmp_path, write_manifest, example_rows):
    root, rows, _ = _dataset(tmp_path, write_manifest, example_rows)
    rows[0]["width"] = 999
    manifest = load_manifest(write_manifest(rows))
    assert "manifest says 999x90" in check_files(manifest, root)[0]


def test_strict_check_ignores_review_material_outside_images(tmp_path, write_manifest, example_rows):
    from PIL import Image

    root, _rows, manifest = _dataset(tmp_path, write_manifest, example_rows)
    for folder in ("cache", "raw", "quarantine"):
        os.makedirs(os.path.join(root, folder))
        Image.new("RGB", (5, 5)).save(os.path.join(root, folder, "sheet.png"))
    assert check_files(manifest, root, strict=True) == []


def test_error_report_summarises_problems_by_kind(write_manifest, example_rows):
    for row in example_rows:
        row["sha256"] = "bad"
    example_rows[0]["source"] = "nowhere"
    with pytest.raises(ManifestError) as caught:
        load_manifest(write_manifest(example_rows))
    report = str(caught.value)
    assert "By kind:" in report
    assert "     3  sha256 must be N lowercase hex characters" in report
    assert "     1  source '...' has no entry in sources.json" in report


def test_weak_item_urls_warn_but_do_not_fail(write_manifest, example_rows, capsys):
    example_rows[0]["item_url"] = example_rows[0]["download_url"]
    example_rows[1]["item_url"] = "https://example.org/"
    folder = write_manifest(example_rows)
    warnings = load_manifest(folder).warnings
    assert len(warnings) == 2
    assert "manifest.jsonl:1: item_url is the same as download_url" in warnings[0]
    assert "manifest.jsonl:2: item_url is a bare site root" in warnings[1]
    assert main([folder]) == 0
    assert "2 warning(s), not failures" in capsys.readouterr().err


def test_extra_evidence_types_are_accepted(write_manifest, example_rows):
    for kind in ("rights-statement", "copyright-notice-as-printed", "indicia"):
        example_rows[0]["evidence"].append({"type": kind, "quote": "as printed", "checked_at": "2026-12-08T00:00:00Z"})
    manifest = load_manifest(write_manifest(example_rows))
    assert len(manifest.rows[0]["evidence"]) == 4 and manifest.warnings == []
