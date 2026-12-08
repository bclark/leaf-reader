"""Fine-tune D-FINE-N (Apache-2.0) into the Leaf panel detector.

The model code is Hugging Face `transformers`' D-FINE implementation and the starting weights are
the COCO checkpoint published by the D-FINE authors, both Apache-2.0. No Ultralytics code or
weights are involved anywhere in this pipeline.

Training refuses to start unless every image in both splits has a row in the license manifest
with an allowed license basis and a matching sha256 (see training/manifest/README.md).

Usage (from training/):
  python -m leaf_training.train --dataset dataset --manifest manifest \
      [--epochs 60] [--batch 8] [--device auto] [--out runs/leaf_panels]

The dataset folder holds the images plus annotations/train.json and annotations/val.json (COCO).
"""
from __future__ import annotations

import argparse
import json
import math
import os
import random
import sys
import time

from .classes import CLASSES, INPUT_SIZE
from .data import PanelDataset, collate, gate_split, load_coco
from .manifest import ManifestError, load_manifest
from .metrics import evaluate

BASE_MODEL = "ustc-community/dfine-nano-coco"
# Pinned so a changed upstream file can never slip into a release build of the weights.
BASE_REVISION = "066438d3d8f0da137a37b38fdf3368fd4afceced"
MAX_DETECTIONS = 300


def pick_device(requested: str) -> str:
    import torch

    if requested != "auto":
        return requested
    if torch.cuda.is_available():
        return "cuda"
    if getattr(torch.backends, "mps", None) is not None and torch.backends.mps.is_available():
        return "mps"
    return "cpu"


def build_model(base: str, revision: str | None, config_path: str | None):
    """Loads pretrained D-FINE with a fresh 4-class head, or a random model from a config file."""
    from transformers import DFineConfig, DFineForObjectDetection

    labels = {"id2label": dict(enumerate(CLASSES)), "label2id": {n: i for i, n in enumerate(CLASSES)}}
    if config_path:
        with open(config_path, encoding="utf-8") as f:
            config = DFineConfig(**{**json.load(f), **labels, "num_labels": len(CLASSES)})
        return DFineForObjectDetection(config)
    return DFineForObjectDetection.from_pretrained(
        base, revision=revision, num_labels=len(CLASSES), ignore_mismatched_sizes=True, **labels,
    )


def cxcywh_to_xyxy(boxes):
    cx, cy, w, h = boxes.unbind(-1)
    import torch

    return torch.stack([cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2], dim=-1)


def decode(logits, pred_boxes, max_detections: int = MAX_DETECTIONS):
    """Top detections over all (query, class) pairs, as D-FINE's own post-processing does.

    Returns one {"boxes" xyxy normalized, "scores", "labels"} dict of numpy arrays per image.
    """
    scores = logits.sigmoid()
    num_classes = scores.shape[-1]
    flat = scores.flatten(1)
    top_scores, top_index = flat.topk(min(max_detections, flat.shape[1]), dim=1)
    labels = top_index % num_classes
    queries = top_index // num_classes
    boxes = cxcywh_to_xyxy(pred_boxes).gather(1, queries.unsqueeze(-1).expand(-1, -1, 4))
    return [
        {"boxes": b.cpu().numpy(), "scores": s.cpu().numpy(), "labels": l.cpu().numpy()}
        for b, s, l in zip(boxes, top_scores, labels)
    ]


def run_validation(model, loader, device: str) -> dict:
    import torch

    model.eval()
    predictions, ground_truth = [], []
    with torch.no_grad():
        for pixels, targets in loader:
            out = model(pixel_values=pixels.to(device))
            predictions.extend(decode(out.logits.float(), out.pred_boxes.float()))
            for target in targets:
                ground_truth.append({
                    "boxes": cxcywh_to_xyxy(target["boxes"]).numpy(),
                    "labels": target["class_labels"].numpy(),
                })
    return evaluate(predictions, ground_truth, CLASSES)


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--dataset", required=True, help="dataset root (images + annotations/{train,val}.json)")
    ap.add_argument("--manifest", required=True, help="folder with manifest.jsonl and sources.json")
    ap.add_argument("--policy", help="alternative policy.json")
    ap.add_argument("--out", default="runs/leaf_panels")
    ap.add_argument("--base", default=BASE_MODEL, help="pretrained D-FINE checkpoint (hub id or local folder)")
    ap.add_argument("--revision", default=BASE_REVISION, help="hub revision of --base; '' for a local folder")
    ap.add_argument("--config", help="train from random weights using this D-FINE config JSON (smoke tests)")
    ap.add_argument("--epochs", type=int, default=60)
    ap.add_argument("--batch", type=int, default=8)
    ap.add_argument("--lr", type=float, default=2e-4)
    ap.add_argument("--backbone-lr", type=float, default=2e-5, help="lower rate for the pretrained backbone")
    ap.add_argument("--weight-decay", type=float, default=1e-4)
    ap.add_argument("--warmup-steps", type=int, default=300)
    ap.add_argument("--workers", type=int, default=4)
    ap.add_argument("--device", default="auto", help="auto, cuda, mps or cpu")
    ap.add_argument("--seed", type=int, default=0)
    ap.add_argument("--no-augment", action="store_true")
    a = ap.parse_args(argv)

    # License gate first: nothing is decoded or trained on before this passes.
    try:
        manifest = load_manifest(a.manifest, a.policy)
        splits = {
            name: load_coco(os.path.join(a.dataset, "annotations", f"{name}.json"))
            for name in ("train", "val")
        }
        for samples in splits.values():
            gate_split(samples, manifest, a.dataset)
    except ManifestError as e:
        print(f"License manifest gate failed; not training.\n{e}", file=sys.stderr)
        return 2
    overlap = {s["file"] for s in splits["train"]} & {s["file"] for s in splits["val"]}
    if overlap:
        print(f"{len(overlap)} image(s) are in both train and val, e.g. {sorted(overlap)[0]}", file=sys.stderr)
        return 2
    print(f"manifest gate passed: {len(splits['train'])} train and {len(splits['val'])} val images")

    import torch
    from torch.utils.data import DataLoader

    random.seed(a.seed)
    torch.manual_seed(a.seed)
    device = pick_device(a.device)
    model = build_model(a.base, a.revision or None, a.config).to(device)

    train_set = PanelDataset(splits["train"], a.dataset, augment=not a.no_augment, seed=a.seed)
    val_set = PanelDataset(splits["val"], a.dataset, augment=False)
    train_loader = DataLoader(train_set, batch_size=a.batch, shuffle=True, num_workers=a.workers,
                              collate_fn=collate, drop_last=len(train_set) > a.batch)
    val_loader = DataLoader(val_set, batch_size=a.batch, shuffle=False, num_workers=a.workers, collate_fn=collate)

    backbone = [p for n, p in model.named_parameters() if "backbone" in n and p.requires_grad]
    rest = [p for n, p in model.named_parameters() if "backbone" not in n and p.requires_grad]
    optimizer = torch.optim.AdamW(
        [{"params": backbone, "lr": a.backbone_lr}, {"params": rest, "lr": a.lr}], weight_decay=a.weight_decay,
    )
    total_steps = max(1, a.epochs * len(train_loader))
    warmup = min(a.warmup_steps, total_steps // 10)

    def lr_factor(step: int) -> float:
        if step < warmup:
            return (step + 1) / warmup
        return 0.5 * (1 + math.cos(math.pi * (step - warmup) / max(1, total_steps - warmup)))

    scheduler = torch.optim.lr_scheduler.LambdaLR(optimizer, lr_factor)

    os.makedirs(a.out, exist_ok=True)
    run_record = {
        "base_model": None if a.config else a.base,
        "base_revision": None if a.config else (a.revision or None),
        "classes": list(CLASSES), "input_size": INPUT_SIZE, "args": vars(a),
        "train_images": len(train_set), "val_images": len(val_set),
        "license_bases": sorted({manifest.by_file[s["file"]]["license_basis"]
                                 for split in splits.values() for s in split}),
        "sources": sorted({manifest.by_file[s["file"]]["source"] for split in splits.values() for s in split}),
        "history": [],
    }
    best = -1.0
    for epoch in range(a.epochs):
        model.train()
        started, running, steps = time.time(), 0.0, 0
        for pixels, targets in train_loader:
            pixels = pixels.to(device)
            targets = [{k: v.to(device) for k, v in t.items()} for t in targets]
            loss = model(pixel_values=pixels, labels=targets).loss
            if not torch.isfinite(loss):
                print("loss is not finite; stopping", file=sys.stderr)
                return 1
            optimizer.zero_grad()
            loss.backward()
            torch.nn.utils.clip_grad_norm_(model.parameters(), 0.1)
            optimizer.step()
            scheduler.step()
            running += loss.item()
            steps += 1
        metrics = run_validation(model, val_loader, device)
        entry = {"epoch": epoch + 1, "train_loss": running / max(1, steps), **metrics}
        run_record["history"].append(entry)
        print(f"epoch {epoch + 1}/{a.epochs}  loss {entry['train_loss']:.4f}  "
              f"AP50 {metrics['AP50']:.4f}  AP75 {metrics['AP75']:.4f}  ({time.time() - started:.0f}s)")
        model.save_pretrained(os.path.join(a.out, "last"))
        if metrics["AP50"] > best:
            best = metrics["AP50"]
            run_record["best"] = entry
            model.save_pretrained(os.path.join(a.out, "best"))
        with open(os.path.join(a.out, "run.json"), "w", encoding="utf-8") as f:
            json.dump(run_record, f, indent=2)
    print(f"done. best AP50 {best:.4f}; weights in {os.path.join(a.out, 'best')}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
