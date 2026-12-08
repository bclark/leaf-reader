import json

import pytest

from leaf_training.data import gate_split, letterbox_geometry, load_coco, place_boxes
from leaf_training.manifest import ManifestError, load_manifest, sha256_file


def test_letterbox_matches_the_shared_kotlin_arithmetic():
    # Letterbox.fit(1988, 3056, 640): scale = 640/3056, newW = int(1988*scale) = 416, padX = 112
    scale, pad_x, pad_y, new_w, new_h = letterbox_geometry(1988, 3056)
    assert (pad_x, pad_y, new_w, new_h) == (112, 0, 416, 640)
    assert scale == pytest.approx(640 / 3056)
    assert letterbox_geometry(3000, 1000)[1:] == (0, 213, 640, 213)


def test_place_boxes_normalizes_clips_and_drops_slivers():
    boxes, labels = place_boxes([[0, 0, 100, 200], [0, 0, 1, 1], [-50, 0, 50, 100]], [0, 1, 2], 0.5, 0.5, 100, 0)
    assert labels == [0, 2]
    assert boxes[0] == pytest.approx([125 / 640, 50 / 640, 50 / 640, 100 / 640])
    assert boxes[1] == pytest.approx([100 / 640, 25 / 640, 50 / 640, 50 / 640])


def _coco(tmp_path, categories):
    path = tmp_path / "labels.json"
    path.write_text(json.dumps({
        "images": [{"id": 7, "file_name": "images/a.png", "width": 100, "height": 200}],
        "annotations": [
            {"id": 1, "image_id": 7, "category_id": 5, "bbox": [10, 20, 30, 40]},
            {"id": 2, "image_id": 7, "category_id": 5, "bbox": [0, 0, 0, 10]},
        ],
        "categories": categories,
    }))
    return str(path)


def test_load_coco_maps_categories_by_name(tmp_path):
    samples = load_coco(_coco(tmp_path, [{"id": 5, "name": "balloon"}]))
    assert samples == [{"file": "images/a.png", "width": 100, "height": 200,
                        "boxes": [[10.0, 20.0, 40.0, 60.0]], "labels": [1]}]


def test_load_coco_rejects_unknown_category(tmp_path):
    with pytest.raises(ValueError, match="unknown category 'text'"):
        load_coco(_coco(tmp_path, [{"id": 5, "name": "text"}]))


def test_gate_rejects_images_missing_from_the_manifest(tmp_path, write_manifest, example_rows):
    from PIL import Image

    root = tmp_path / "dataset"
    (root / "images").mkdir(parents=True)
    Image.new("RGB", (40, 60)).save(root / "images" / "a.png")
    Image.new("RGB", (40, 60), (9, 9, 9)).save(root / "images" / "b.png")
    row = {**example_rows[1], "file": "images/a.png", "sha256": sha256_file(str(root / "images" / "a.png")),
           "width": 40, "height": 60}
    manifest = load_manifest(write_manifest([row]))
    listed = {"file": "images/a.png", "width": 40, "height": 60, "boxes": [], "labels": []}
    gate_split([listed], manifest, str(root))
    with pytest.raises(ManifestError, match="images/b.png: not in the manifest"):
        gate_split([listed, {**listed, "file": "images/b.png"}], manifest, str(root))
