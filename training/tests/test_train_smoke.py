"""End-to-end check of the manifest gate and the training loop on a tiny random D-FINE.

Uses drawn rectangles, a 0.15M-parameter model and no pretrained weights, so it needs no network
and runs on CPU in well under a minute. Skipped when PyTorch or transformers is not installed.
"""
import json
import os
import random

import pytest

pytest.importorskip("torch")
pytest.importorskip("transformers")

from leaf_training.manifest import sha256_file  # noqa: E402
from leaf_training.train import main  # noqa: E402

TINY = os.path.join(os.path.dirname(__file__), "tiny_dfine_config.json")
CATEGORIES = [{"id": i + 1, "name": n} for i, n in enumerate(("panel", "balloon", "caption", "sfx"))]


def make_dataset(root, write_manifest, example_rows, pages=6, seed=0):
    """Draws pages of black-bordered panels; returns the manifest folder."""
    from PIL import Image, ImageDraw

    rng = random.Random(seed)
    rows = []
    splits = {name: {"images": [], "annotations": [], "categories": CATEGORIES} for name in ("train", "val")}
    for i in range(pages):
        width, height = 300, 440
        im = Image.new("RGB", (width, height), (245, 240, 230))
        draw = ImageDraw.Draw(im)
        cut = rng.randint(160, 280)
        boxes = [[10, 10, width - 20, cut - 20], [10, cut, width - 20, height - cut - 10]]
        for x, y, w, h in boxes:
            draw.rectangle([x, y, x + w, y + h], outline=(0, 0, 0), width=4,
                           fill=tuple(rng.randint(60, 220) for _ in range(3)))
        rel = f"images/drawn/{i:04d}.png"
        path = os.path.join(root, rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        im.save(path)
        rows.append({**example_rows[1], "page_id": f"example_author/drawn/{i:04d}", "file": rel,
                     "sha256": sha256_file(path), "width": width, "height": height, "page_index": i})
        split = splits["val" if i % 3 == 0 else "train"]
        image_id = len(split["images"]) + 1
        split["images"].append({"id": image_id, "file_name": rel, "width": width, "height": height})
        for box in boxes:
            split["annotations"].append({"id": len(split["annotations"]) + 1, "image_id": image_id,
                                         "category_id": 1, "bbox": box})
    os.makedirs(os.path.join(root, "annotations"), exist_ok=True)
    for name, coco in splits.items():
        with open(os.path.join(root, "annotations", f"{name}.json"), "w") as f:
            json.dump(coco, f)
    return write_manifest(rows)


def run(root, manifest_dir, out):
    return main(["--dataset", root, "--manifest", manifest_dir, "--out", out, "--config", TINY,
                 "--epochs", "1", "--batch", "2", "--workers", "0", "--device", "cpu"])


def test_trains_one_epoch_and_records_the_run(tmp_path, write_manifest, example_rows):
    root = str(tmp_path / "dataset")
    manifest_dir = make_dataset(root, write_manifest, example_rows)
    out = str(tmp_path / "run")
    assert run(root, manifest_dir, out) == 0
    assert os.path.isfile(os.path.join(out, "best", "config.json"))
    with open(os.path.join(out, "run.json")) as f:
        record = json.load(f)
    assert record["license_bases"] == ["cc-by-4.0"]
    assert record["classes"] == ["panel", "balloon", "caption", "sfx"]
    assert record["history"][0]["epoch"] == 1 and "AP50" in record["history"][0]


def test_refuses_to_train_on_an_image_that_is_not_in_the_manifest(tmp_path, write_manifest, example_rows, capsys):
    from PIL import Image

    root = str(tmp_path / "dataset")
    manifest_dir = make_dataset(root, write_manifest, example_rows)
    Image.new("RGB", (300, 440)).save(os.path.join(root, "images", "unlisted.png"))
    with open(os.path.join(root, "annotations", "train.json")) as f:
        coco = json.load(f)
    coco["images"].append({"id": 99, "file_name": "images/unlisted.png", "width": 300, "height": 440})
    with open(os.path.join(root, "annotations", "train.json"), "w") as f:
        json.dump(coco, f)
    out = str(tmp_path / "run")
    assert run(root, manifest_dir, out) == 2
    assert "images/unlisted.png: not in the manifest" in capsys.readouterr().err
    assert not os.path.exists(out)


def test_refuses_to_train_when_an_image_changed_after_it_was_cleared(tmp_path, write_manifest, example_rows):
    from PIL import Image

    root = str(tmp_path / "dataset")
    manifest_dir = make_dataset(root, write_manifest, example_rows)
    Image.new("RGB", (300, 440), (1, 1, 1)).save(os.path.join(root, "images", "drawn", "0001.png"))
    assert run(root, manifest_dir, str(tmp_path / "run")) == 2


def test_tiny_model_learns_drawn_panels(tmp_path, write_manifest, example_rows):
    """Overfits four drawn pages. Proves labels, loss, decoding and the AP metric agree."""
    import torch
    from torch.utils.data import DataLoader

    from leaf_training.data import PanelDataset, collate, load_coco
    from leaf_training.train import build_model, run_validation

    root = str(tmp_path / "dataset")
    make_dataset(root, write_manifest, example_rows)
    samples = load_coco(os.path.join(root, "annotations", "train.json"))
    loader = DataLoader(PanelDataset(samples, root, augment=False), batch_size=4, collate_fn=collate)
    pixels, targets = next(iter(loader))

    torch.manual_seed(0)
    model = build_model(None, None, TINY)
    optimizer = torch.optim.AdamW(model.parameters(), lr=1e-3)
    best = 0.0
    for step in range(400):
        model.train()
        loss = model(pixel_values=pixels, labels=targets).loss
        optimizer.zero_grad()
        loss.backward()
        torch.nn.utils.clip_grad_norm_(model.parameters(), 0.1)
        optimizer.step()
        if step % 50 == 49:
            best = max(best, run_validation(model, loader, "cpu")["AP50"])
            if best > 0.9:
                break
    assert best > 0.9
