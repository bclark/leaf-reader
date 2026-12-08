import numpy as np
import pytest

from leaf_training.metrics import class_ap, evaluate

GT = [{"boxes": [[0, 0, 10, 10], [20, 20, 30, 30]], "labels": [0, 0]}]


def pred(boxes, scores, labels=None):
    return [{"boxes": boxes, "scores": scores, "labels": labels or [0] * len(boxes)}]


def test_perfect_predictions_score_one():
    assert class_ap(pred([[0, 0, 10, 10], [20, 20, 30, 30]], [0.9, 0.8]), GT, 0, 0.5) == pytest.approx(1.0)


def test_one_of_two_found_scores_half():
    assert class_ap(pred([[0, 0, 10, 10]], [0.9]), GT, 0, 0.5) == pytest.approx(0.5)


def test_false_positive_ranked_first_lowers_ap():
    # Ranked: miss, hit, hit -> precision 1/2 then 2/3 -> AP = 0.5*(2/3) + 0.5*(2/3)
    ap = class_ap(pred([[50, 50, 60, 60], [0, 0, 10, 10], [20, 20, 30, 30]], [0.9, 0.8, 0.7]), GT, 0, 0.5)
    assert ap == pytest.approx(2 / 3)


def test_duplicate_detection_counts_once():
    # Second box on the same ground truth is a false positive, so recall stays at 0.5.
    assert class_ap(pred([[0, 0, 10, 10], [0, 0, 10, 10]], [0.9, 0.8]), GT, 0, 0.5) == pytest.approx(0.5)


def test_iou_threshold_applies():
    loose = pred([[0, 0, 10, 8]], [0.9])  # IoU 0.8 with the first box
    one_gt = [{"boxes": [[0, 0, 10, 10]], "labels": [0]}]
    assert class_ap(loose, one_gt, 0, 0.75) == pytest.approx(1.0)
    assert class_ap(loose, one_gt, 0, 0.85) == pytest.approx(0.0)


def test_class_without_ground_truth_is_skipped():
    assert class_ap(pred([[0, 0, 1, 1]], [0.5], [1]), GT, 1, 0.5) is None
    result = evaluate(pred([[0, 0, 10, 10], [20, 20, 30, 30]], [0.9, 0.8]), GT, ("panel", "balloon"))
    assert result["AP50"] == pytest.approx(1.0) and list(result["per_class"]) == ["panel"]


def test_empty_predictions_score_zero():
    empty = [{"boxes": np.zeros((0, 4)), "scores": [], "labels": []}]
    assert class_ap(empty, GT, 0, 0.5) == 0.0
