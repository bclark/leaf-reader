"""Average precision for box detection, without pycocotools.

AP is the area under the precision-recall curve with precision made monotonic (all-point
interpolation, as in COCO/VOC2010+), computed per class at one IoU threshold and averaged over
the classes that have ground truth.
"""
from __future__ import annotations

import numpy as np


def iou_one_to_many(box: np.ndarray, boxes: np.ndarray) -> np.ndarray:
    """IoU of one xyxy box against an [N,4] array of xyxy boxes."""
    if len(boxes) == 0:
        return np.zeros(0, dtype=np.float64)
    ix = np.clip(np.minimum(box[2], boxes[:, 2]) - np.maximum(box[0], boxes[:, 0]), 0, None)
    iy = np.clip(np.minimum(box[3], boxes[:, 3]) - np.maximum(box[1], boxes[:, 1]), 0, None)
    inter = ix * iy
    union = (box[2] - box[0]) * (box[3] - box[1]) + (boxes[:, 2] - boxes[:, 0]) * (boxes[:, 3] - boxes[:, 1]) - inter
    return np.where(union > 0, inter / np.where(union > 0, union, 1), 0.0)


def class_ap(predictions: list[dict], ground_truth: list[dict], cls: int, iou_threshold: float) -> float | None:
    """AP for one class. Returns None when the class has no ground-truth boxes.

    predictions[i] = {"boxes": [N,4] xyxy, "scores": [N], "labels": [N]} for image i;
    ground_truth[i] = {"boxes": [M,4] xyxy, "labels": [M]} for the same image.
    """
    detections = []  # (score, image index, box)
    gt_boxes, total = {}, 0
    for i, (pred, gt) in enumerate(zip(predictions, ground_truth)):
        g_labels = np.asarray(gt["labels"]).reshape(-1)
        g = np.asarray(gt["boxes"], dtype=np.float64).reshape(-1, 4)[g_labels == cls]
        gt_boxes[i] = g
        total += len(g)
        p_labels = np.asarray(pred["labels"]).reshape(-1)
        p = np.asarray(pred["boxes"], dtype=np.float64).reshape(-1, 4)[p_labels == cls]
        s = np.asarray(pred["scores"], dtype=np.float64).reshape(-1)[p_labels == cls]
        detections.extend((float(score), i, box) for score, box in zip(s, p))
    if total == 0:
        return None
    detections.sort(key=lambda d: -d[0])
    matched = {i: np.zeros(len(g), dtype=bool) for i, g in gt_boxes.items()}
    tp = np.zeros(len(detections))
    for rank, (_score, i, box) in enumerate(detections):
        ious = iou_one_to_many(box, gt_boxes[i])
        ious[matched[i]] = -1.0  # each ground-truth box can be claimed once
        if len(ious) and ious.max() >= iou_threshold:
            matched[i][int(ious.argmax())] = True
            tp[rank] = 1
    cum_tp = np.cumsum(tp)
    recall = np.concatenate(([0.0], cum_tp / total, [1.0]))
    precision = np.concatenate(([1.0], cum_tp / (np.arange(len(detections)) + 1), [0.0]))
    precision = np.maximum.accumulate(precision[::-1])[::-1]
    return float(np.sum(np.diff(recall) * precision[1:]))


def evaluate(predictions: list[dict], ground_truth: list[dict], class_names) -> dict:
    """Returns {"AP50", "AP75", "per_class": {name: {"AP50", "AP75"}}}; classes with no GT are skipped."""
    result = {"per_class": {}}
    for key, threshold in (("AP50", 0.5), ("AP75", 0.75)):
        values = []
        for cls, name in enumerate(class_names):
            ap = class_ap(predictions, ground_truth, cls, threshold)
            if ap is None:
                continue
            result["per_class"].setdefault(name, {})[key] = ap
            values.append(ap)
        result[key] = float(np.mean(values)) if values else 0.0
    return result
