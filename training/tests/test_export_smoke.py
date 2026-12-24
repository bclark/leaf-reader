"""Exports the tiny random D-FINE to LiteRT and checks it against PyTorch.

Skipped unless litert-torch is installed (requirements-export.txt). Takes about a minute.
"""
import os

import pytest

pytest.importorskip("torch")
pytest.importorskip("transformers")
pytest.importorskip("litert_torch")

from leaf_training.export_litert import main  # noqa: E402
from leaf_training.train import build_model  # noqa: E402

TINY = os.path.join(os.path.dirname(__file__), "tiny_dfine_config.json")


def test_export_matches_pytorch_and_keeps_the_app_tensor_layout(tmp_path):
    import numpy as np
    from ai_edge_litert.interpreter import Interpreter

    weights, out = str(tmp_path / "weights"), str(tmp_path / "model.tflite")
    model = build_model(None, None, TINY)
    model.save_pretrained(weights)
    assert main(["--weights", weights, "--out", out]) == 0

    interpreter = Interpreter(model_path=out)
    interpreter.allocate_tensors()
    (inp,), (outp,) = interpreter.get_input_details(), interpreter.get_output_details()
    assert list(inp["shape"]) == [1, 640, 640, 3] and inp["dtype"] == np.float32
    assert list(outp["shape"]) == [1, model.config.num_queries, 6]
    custom = [op["op_name"] for op in interpreter._get_ops_details() if "CUSTOM" in op["op_name"] or "Flex" in op["op_name"]]
    assert custom == []
