"""Dataset loading for the Leaf panel detector.

Labels are COCO JSON (`images`, `annotations`, `categories`); `images[].file_name` is the same
dataset-relative path as the manifest's `file`. Every image a split uses must pass the license
manifest gate (`gate_split`) before training starts.

Preprocessing mirrors the app: letterbox into a 640x640 square with gray (114) padding, RGB
scaled to [0, 1], no mean/std normalization.
"""
from __future__ import annotations

import json
import os
import random

from .classes import CLASS_INDEX, INPUT_SIZE, PAD_VALUE
from .manifest import Manifest, ManifestError, check_files

MIN_BOX_SIDE = 2.0  # pixels in the 640 canvas; smaller boxes are dropped


def load_coco(path: str) -> list[dict]:
    """Reads a COCO file into `[{file, width, height, boxes: [[x1,y1,x2,y2]...], labels: [int]}]`.

    Categories are matched by name against `classes.CLASSES`; an unknown name is an error so a
    mislabeled export cannot silently train as the wrong class.
    """
    with open(path, encoding="utf-8") as f:
        coco = json.load(f)
    cat_to_class = {}
    for cat in coco.get("categories", []):
        if cat["name"] not in CLASS_INDEX:
            raise ValueError(f"{path}: unknown category {cat['name']!r}; expected one of {list(CLASS_INDEX)}")
        cat_to_class[cat["id"]] = CLASS_INDEX[cat["name"]]
    samples = {}
    for img in coco["images"]:
        samples[img["id"]] = {
            "file": img["file_name"], "width": int(img["width"]), "height": int(img["height"]),
            "boxes": [], "labels": [],
        }
    for ann in coco.get("annotations", []):
        if ann.get("iscrowd"):
            continue
        sample = samples[ann["image_id"]]
        x, y, w, h = map(float, ann["bbox"])
        if w <= 0 or h <= 0:
            continue
        sample["boxes"].append([x, y, x + w, y + h])
        sample["labels"].append(cat_to_class[ann["category_id"]])
    return list(samples.values())


def gate_split(samples: list[dict], manifest: Manifest, dataset_root: str) -> None:
    """Raises ManifestError unless every image in the split is in the manifest and unchanged."""
    errors = check_files(manifest, dataset_root, files=[s["file"] for s in samples])
    if errors:
        raise ManifestError(errors)


def letterbox_geometry(width: int, height: int, size: int = INPUT_SIZE) -> tuple[float, int, int, int, int]:
    """Same arithmetic as the shared Kotlin `Letterbox.fit`: (scale, padX, padY, newW, newH)."""
    scale = min(size / width, size / height)
    new_w = max(1, int(width * scale))
    new_h = max(1, int(height * scale))
    return scale, (size - new_w) // 2, (size - new_h) // 2, new_w, new_h


def place_boxes(boxes, labels, sx: float, sy: float, dx: float, dy: float, size: int = INPUT_SIZE):
    """Maps pixel xyxy boxes through x*sx+dx, y*sy+dy, clips to the canvas, drops slivers.

    Returns (normalized cxcywh boxes, labels).
    """
    out_boxes, out_labels = [], []
    for (x1, y1, x2, y2), label in zip(boxes, labels):
        x1, x2 = sorted((x1 * sx + dx, x2 * sx + dx))
        y1, y2 = sorted((y1 * sy + dy, y2 * sy + dy))
        x1, y1 = max(0.0, x1), max(0.0, y1)
        x2, y2 = min(float(size), x2), min(float(size), y2)
        if x2 - x1 < MIN_BOX_SIDE or y2 - y1 < MIN_BOX_SIDE:
            continue
        out_boxes.append([(x1 + x2) / 2 / size, (y1 + y2) / 2 / size, (x2 - x1) / size, (y2 - y1) / size])
        out_labels.append(label)
    return out_boxes, out_labels


class PanelDataset:
    """Map-style dataset yielding (float tensor [3,640,640] in [0,1], {"class_labels", "boxes"})."""

    def __init__(self, samples: list[dict], dataset_root: str, augment: bool = False,
                 hflip: float = 0.5, grayscale: float = 0.2, min_scale: float = 0.6, seed: int = 0):
        self.samples = samples
        self.root = dataset_root
        self.augment = augment
        self.hflip = hflip
        self.grayscale = grayscale
        self.min_scale = min_scale
        self.rng = random.Random(seed)

    def __len__(self) -> int:
        return len(self.samples)

    def __getitem__(self, index: int):
        import numpy as np
        import torch
        from PIL import Image, ImageEnhance, ImageOps

        sample = self.samples[index]
        rng = self.rng
        with Image.open(os.path.join(self.root, sample["file"])) as im:
            im = im.convert("RGB")
        width, height = im.size
        boxes = [list(b) for b in sample["boxes"]]
        # Labels are in the pixel space the COCO file declares; follow the real file if it differs.
        if (width, height) != (sample["width"], sample["height"]):
            fx, fy = width / sample["width"], height / sample["height"]
            boxes = [[b[0] * fx, b[1] * fy, b[2] * fx, b[3] * fy] for b in boxes]

        if self.augment:
            if rng.random() < self.hflip:
                im = ImageOps.mirror(im)
                boxes = [[width - b[2], b[1], width - b[0], b[3]] for b in boxes]
            if rng.random() < self.grayscale:
                im = ImageOps.grayscale(im).convert("RGB")
            else:
                im = ImageEnhance.Color(im).enhance(rng.uniform(0.3, 1.7))
            im = ImageEnhance.Brightness(im).enhance(rng.uniform(0.7, 1.3))
            im = ImageEnhance.Contrast(im).enhance(rng.uniform(0.7, 1.3))

        scale, pad_x, pad_y, new_w, new_h = letterbox_geometry(width, height)
        if self.augment:
            # Shrink and shift the page inside the canvas: scale and translation jitter.
            shrink = rng.uniform(self.min_scale, 1.0)
            new_w, new_h = max(1, int(new_w * shrink)), max(1, int(new_h * shrink))
            scale *= shrink
            pad_x = rng.randint(0, INPUT_SIZE - new_w)
            pad_y = rng.randint(0, INPUT_SIZE - new_h)

        canvas = Image.new("RGB", (INPUT_SIZE, INPUT_SIZE), (PAD_VALUE,) * 3)
        canvas.paste(im.resize((new_w, new_h), Image.BILINEAR), (pad_x, pad_y))
        pixels = torch.from_numpy(np.asarray(canvas, dtype=np.float32) / 255.0).permute(2, 0, 1).contiguous()

        out_boxes, out_labels = place_boxes(boxes, sample["labels"], new_w / width, new_h / height, pad_x, pad_y)
        target = {
            "class_labels": torch.tensor(out_labels, dtype=torch.long),
            "boxes": torch.tensor(out_boxes, dtype=torch.float32).reshape(-1, 4),
        }
        return pixels, target


def collate(batch):
    import torch

    return torch.stack([pixels for pixels, _ in batch]), [target for _, target in batch]
