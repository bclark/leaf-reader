"""Export a trained Leaf D-FINE checkpoint to a LiteRT (.tflite) model.

Uses litert-torch (Apache-2.0), Google's PyTorch to LiteRT converter. The exported graph keeps the
app's existing tensor contract so the platform runtimes do not change:

  input   [1, 640, 640, 3] float32, RGB in [0, 1], letterboxed with gray 114 padding
  output  [1, N, 6]        float32 rows of [x1, y1, x2, y2, score, class] in input pixels

One row per decoder query (N = 300 for D-FINE-N); the class is the query's best class and no
NMS is needed. Classes: 0 panel, 1 balloon, 2 caption, 3 sfx.

Usage (from training/):
  python -m leaf_training.export_litert --weights runs/leaf_panels/best --out leaf_panels_v1.tflite
"""
from __future__ import annotations

import argparse
import contextlib
import sys

from .classes import INPUT_SIZE


def make_sigmoid_gelu():
    import math

    import torch

    class SigmoidGelu(torch.nn.Module):
        """GELU in its tanh form, written with a sigmoid: 0.5*(1+tanh(z)) == sigmoid(2z)."""

        def forward(self, x):
            return x * torch.sigmoid(2.0 * math.sqrt(2.0 / math.pi) * (x + 0.044715 * x * x * x))

    return SigmoidGelu()


def replace_exact_gelu(model) -> int:
    """Swaps GELU modules for an equivalent the converter accepts, in place. Returns the count.

    litert-torch 0.10 lowers both erf and tanh to a fused multiply-add op that its StableHLO
    serializer rejects, so GELU cannot be converted as written. The sigmoid form used here differs
    from exact GELU by less than 1e-3, and the caller verifies the exported model against the
    unmodified PyTorch model, so any real drift fails the export.
    """
    import torch

    replaced = 0
    for parent in list(model.modules()):
        for name, child in list(parent.named_children()):
            if type(child).__name__ == "GELUActivation" or isinstance(child, torch.nn.GELU):
                setattr(parent, name, make_sigmoid_gelu())
                replaced += 1
    return replaced


def freeze_position_embeddings(model, sample_nchw) -> int:
    """Replaces the encoder's sine position embeddings with the constants they produce at 640x640.

    The embeddings depend only on the feature-map size, which is fixed at export, and computing
    them in the graph needs a float64 power op that LiteRT does not have. Returns the count.
    """
    import torch

    class Constant(torch.nn.Module):
        def __init__(self, value):
            super().__init__()
            self.register_buffer("value", value)

        def forward(self, *args, **kwargs):
            return self.value

    targets = [(parent, name, child) for parent in model.modules() for name, child in parent.named_children()
               if type(child).__name__.endswith("SinePositionEmbedding")]
    captured, hooks = {}, []
    for _parent, _name, child in targets:
        hooks.append(child.register_forward_hook(lambda mod, _in, out: captured.__setitem__(id(mod), out.detach())))
    with torch.no_grad():
        model(pixel_values=sample_nchw)
    for hook in hooks:
        hook.remove()
    for parent, name, child in targets:
        setattr(parent, name, Constant(captured[id(child)]))
    return len(targets)


@contextlib.contextmanager
def native_topk():
    """Routes torch.topk to LiteRT's built-in TOPK_V2 while the model is being converted.

    By default litert-torch 0.10 lowers top-k to a StableHLO sort op that the LiteRT runtime
    cannot execute. D-FINE uses top-k twice (query selection and the box-quality head), both
    along the last dimension, which is the only form TOPK_V2 supports.
    """
    import torch
    from litert_torch.backend.experimental.torch_tfl import _ops  # noqa: F401  registers torch.ops.tfl.*

    original = torch.topk, torch.Tensor.topk
    inside = []  # the custom op itself calls torch.topk; let that inner call through

    def topk(input, k, dim=-1, largest=True, sorted=True):
        if inside:
            return original[0](input, k, dim=dim, largest=largest, sorted=sorted)
        if not largest or dim not in (-1, input.dim() - 1):
            raise NotImplementedError("export supports only largest top-k along the last dimension")
        inside.append(True)
        try:
            values, indices = torch.ops.tfl.topk_v2(input, k)
        finally:
            inside.pop()
        return values, indices.to(torch.int64)

    torch.topk, torch.Tensor.topk = topk, topk
    try:
        yield
    finally:
        torch.topk, torch.Tensor.topk = original


def build_export_module(model):
    import torch

    class LeafDetector(torch.nn.Module):
        """NHWC image in, [1, N, 6] detections out."""

        def __init__(self, detector):
            super().__init__()
            self.detector = detector
            # Constants as float32 buffers so every tensor in the output concat has one type.
            self.register_buffer("class_index", torch.arange(detector.config.num_labels, dtype=torch.float32))
            self.register_buffer("input_size", torch.tensor(float(INPUT_SIZE), dtype=torch.float32))
            self.register_buffer("one_half", torch.tensor(0.5, dtype=torch.float32))

        def forward(self, image):
            out = self.detector(pixel_values=image.permute(0, 3, 1, 2), return_dict=True)
            probs = out.logits.sigmoid()
            scores = probs.amax(dim=-1, keepdim=True)
            # Best class as a float, without an integer argmax the converter would have to cast.
            classes = ((probs >= scores).to(torch.float32) * self.class_index).amax(dim=-1, keepdim=True)
            centers, sizes = torch.split(out.pred_boxes, 2, dim=-1)
            halves = sizes * self.one_half
            boxes = torch.cat([centers - halves, centers + halves], dim=-1) * self.input_size
            return torch.cat([boxes, scores, classes], dim=-1)

    return LeafDetector(model).eval()


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--weights", required=True, help="folder written by leaf_training.train (best/ or last/)")
    ap.add_argument("--out", default="leaf_panels_v1.tflite")
    ap.add_argument("--tolerance", type=float, default=1e-2,
                    help="largest allowed difference between PyTorch and exported rows (score, or box as a fraction)")
    a = ap.parse_args(argv)

    import numpy as np
    import torch
    from transformers import DFineForObjectDetection

    try:
        import litert_torch
    except ImportError:
        print("litert-torch is not installed; see training/requirements-export.txt", file=sys.stderr)
        return 1

    sample = (torch.rand(1, INPUT_SIZE, INPUT_SIZE, 3, generator=torch.Generator().manual_seed(0)),)
    with torch.no_grad():
        # Reference output from the model exactly as trained.
        expected = build_export_module(DFineForObjectDetection.from_pretrained(a.weights).eval())(*sample).numpy()

    # Fixing the input size makes the anchors and position embeddings constants, which removes
    # shape-dependent ops the converter has no lowering for.
    fixed = [INPUT_SIZE, INPUT_SIZE]
    model = DFineForObjectDetection.from_pretrained(a.weights, anchor_image_size=fixed).eval()
    replace_exact_gelu(model)
    freeze_position_embeddings(model, sample[0].permute(0, 3, 1, 2))
    module = build_export_module(model)

    # The attention layers assert that the feature-map sizes add up to the sequence length. The
    # input size is fixed here, so the assert is always true, and the converter cannot lower it.
    from transformers.models.d_fine import modeling_d_fine

    if hasattr(modeling_d_fine, "torch_compilable_check"):
        modeling_d_fine.torch_compilable_check = lambda *args, **kwargs: None

    with native_topk():
        edge_model = litert_torch.convert(module, sample)
    actual = np.asarray(edge_model(*sample))
    edge_model.export(a.out)

    # Query order may differ where selection scores tie, so match each row to its nearest row.
    if actual.shape != expected.shape:
        print(f"exported output shape {list(actual.shape)} != {list(expected.shape)}", file=sys.stderr)
        return 1
    scale = np.array([INPUT_SIZE] * 4 + [1.0, 1.0], dtype=np.float32)  # compare boxes as fractions
    distance = np.abs(expected[0, :, None, :] / scale - actual[0, None, :, :] / scale).max(axis=-1)
    worst = float(max(distance.min(axis=1).max(), distance.min(axis=0).max()))
    print(f"wrote {a.out}: output {list(actual.shape)}, largest row mismatch {worst:.2e}")
    if worst > a.tolerance:
        print("exported model does not match PyTorch within tolerance; do not ship this file", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
