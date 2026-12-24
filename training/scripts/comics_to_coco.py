#!/usr/bin/env python3
"""Convert the COMICS (Iyyer et al., UMIACS) panel annotations to the COCO labels this pipeline reads.

COMICS panel annotation files are `Annotations/{book}_{page}.txt`, one box per line as
`cls x1 y1 x2 y2` in absolute pixels of `Images/{book}_{page}.jpg`. Every box is a panel.

This script writes labels only. It does not clear any image for training: each image must also
have a row in the license manifest (see training/manifest/README.md), written by whoever verified
that book's public-domain status. Images are copied to `<out>/images/comics/`, and that same
relative path is the `file` the manifest row must use.

Usage:
  python scripts/comics_to_coco.py --src <dir with Images/ and Annotations/> --out dataset [--val-every 10]
"""
import argparse
import glob
import json
import os
import shutil

from PIL import Image

MIN_SIDE_PX = 10          # drop degenerate sliver boxes
MIN_AREA_FRAC = 0.002     # drop boxes smaller than this fraction of the page
CATEGORIES = [{"id": i + 1, "name": n} for i, n in enumerate(("panel", "balloon", "caption", "sfx"))]


def read_boxes(path, width, height):
    boxes = []
    with open(path) as f:
        for raw in f:
            parts = raw.split()
            if len(parts) < 5:
                continue
            x1, y1, x2, y2 = map(float, parts[1:5])
            x1, x2 = sorted((x1, x2))
            y1, y2 = sorted((y1, y2))
            bw, bh = x2 - x1, y2 - y1
            if bw < MIN_SIDE_PX or bh < MIN_SIDE_PX or (bw * bh) / (width * height) < MIN_AREA_FRAC:
                continue
            boxes.append([x1, y1, bw, bh])
    return boxes


def convert(src, out, val_every):
    splits = {name: {"images": [], "annotations": [], "categories": CATEGORIES} for name in ("train", "val")}
    next_ann = 1
    anns = sorted(glob.glob(os.path.join(src, "Annotations", "*.txt")))
    print(f"found {len(anns)} COMICS panel annotation files")
    os.makedirs(os.path.join(out, "images", "comics"), exist_ok=True)
    for i, ann in enumerate(anns):
        stem = os.path.splitext(os.path.basename(ann))[0]
        img_path = os.path.join(src, "Images", stem + ".jpg")
        if not os.path.exists(img_path):
            continue
        try:
            with Image.open(img_path) as im:
                width, height = im.size
        except OSError:
            continue
        boxes = read_boxes(ann, width, height)
        if not boxes:
            continue
        rel = f"images/comics/{stem}.jpg"
        shutil.copy(img_path, os.path.join(out, rel))
        split = splits["val" if i % val_every == 0 else "train"]
        image_id = len(split["images"]) + 1
        split["images"].append({"id": image_id, "file_name": rel, "width": width, "height": height})
        for box in boxes:
            split["annotations"].append({
                "id": next_ann, "image_id": image_id, "category_id": 1, "bbox": box,
                "area": box[2] * box[3], "iscrowd": 0,
            })
            next_ann += 1
    os.makedirs(os.path.join(out, "annotations"), exist_ok=True)
    for name, coco in splits.items():
        with open(os.path.join(out, "annotations", f"{name}.json"), "w") as f:
            json.dump(coco, f)
        print(f"{name}: {len(coco['images'])} pages, {len(coco['annotations'])} panels")


if __name__ == "__main__":
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--src", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--val-every", type=int, default=10, help="every Nth page goes to val")
    a = ap.parse_args()
    convert(a.src, a.out, a.val_every)
