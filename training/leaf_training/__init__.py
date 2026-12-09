"""Leaf panel-detector training: license manifest gate, D-FINE training and LiteRT export."""
import os

# transformers can swap some layers for compiled "hub kernels" that it downloads from Hugging Face
# at run time. Leaf does not use them: they are code outside the dependency list in README.md, and
# the lookup runs on every model.train()/model.eval() call, which gets rate limited (HTTP 429) and
# stalls training for minutes per epoch. Must be set before transformers is imported.
os.environ.setdefault("USE_HUB_KERNELS", "NO")
