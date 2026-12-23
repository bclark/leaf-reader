# Leaf panel-detector training

Trains the panel and balloon detector for Leaf's guided view from a license-clean chain:

- **Model:** D-FINE-N (Apache-2.0), through the D-FINE implementation in Hugging Face
  `transformers` (Apache-2.0), starting from the D-FINE authors' COCO checkpoint (Apache-2.0).
- **Data:** only images recorded in the [license manifest](manifest/README.md). Training refuses
  to start otherwise.
- **Export:** `litert-torch` (Apache-2.0) to a `.tflite` file for the LiteRT runtimes the apps
  already use.

Nothing here uses Ultralytics code or weights (AGPL-3.0). The earlier Ultralytics scripts and
run logs were removed from this folder; they remain in git history at commit `a7762fe`.

## Status

This is Phase 0 of the guided view model plan: the pipeline and the license gate. No Leaf model
has been trained with it yet, and the app still contains the old model, which is excluded from
release builds. What has and has not been verified:

- Verified by the tests in `tests/`: the manifest validator, the training loop end to end on a
  small random D-FINE (including a check that it learns drawn pages to AP50 above 0.9), the license gate refusing unlisted or changed images, the AP metric, and
  LiteRT export of that small model matching PyTorch.
- Not yet verified: fine-tuning from the pretrained D-FINE-N checkpoint, export of the full
  D-FINE-N, speed on a phone, and loading the exported file with the LiteRT 1.4.2 runtime the
  Android app pins. These belong to Phase 1.

## Layout

```
training/
  leaf_training/        manifest gate, dataset, metric, training, export
  manifest/             license manifest format, policy and example
  scripts/              dataset converters
  tests/                run with: python -m pytest tests
  MODEL_CARD_TEMPLATE.md
  requirements.txt      training
  requirements-export.txt   training plus LiteRT export
dataset/                not committed: images/ and annotations/{train,val}.json
```

## Setup

Python 3.11 or newer (tested on 3.13).

```bash
cd training
python -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt            # or requirements-export.txt to also export
python -m pytest tests
```

### Windows with an NVIDIA card

`torch` from PyPI is CPU-only on Windows, so install the CUDA build from PyTorch's own index
(checked on an RTX 5070 with `torch 2.14.1+cu130` and Python 3.13):

```powershell
cd training
python -m venv .venv; .venv\Scripts\Activate.ps1
pip install "torch==2.14.1+cu130" --index-url https://download.pytorch.org/whl/cu130
pip install -r requirements.txt
python -m pytest tests
```

Export does not install on Windows: `litert-torch` depends on `litert-converter`, which has wheels
for Linux and Apple Silicon macOS only. Train on Windows, then run step 4 on Linux, WSL or a Mac
from the saved `best/` folder.

`leaf_training` forces `USE_HUB_KERNELS=NO` on import, overriding any inherited value (including
`YES` or an empty string), so that `transformers` never fetches compiled kernels from Hugging Face
at run time. Besides being outside the dependency list below, that lookup is
rate limited and stalled training for minutes per epoch.

## Dependencies and their licenses

| Package | License | Used for |
| --- | --- | --- |
| `torch` | BSD-3-Clause | Training |
| `transformers` | Apache-2.0 | D-FINE model code |
| `numpy` | BSD-3-Clause | Arrays, metric |
| `pillow` | MIT-CMU (HPND) | Image loading |
| `scipy` | BSD-3-Clause | Hungarian matching in the D-FINE loss |
| `litert-torch` | Apache-2.0 | Export only |
| `pytest` | MIT | Tests only |

The pretrained checkpoint `ustc-community/dfine-nano-coco` is Apache-2.0 and is pinned to
revision `066438d3d8f0da137a37b38fdf3368fd4afceced` in `leaf_training/train.py`. It is downloaded
at training time and is never committed.

Transitive packages installed by the two requirements files were checked on 2026-12-08: all are
Apache-2.0, BSD, MIT, ISC, PSF or MPL-2.0. On Linux, `torch` from PyPI also installs NVIDIA's
proprietary CUDA runtime libraries. They are used only on the training machine and are not part
of Leaf or of the trained model.

## Workflow

### 1. Assemble the dataset and its manifest

Place images under `dataset/images/...`, write a manifest row for each one, and check it:

```bash
python -m leaf_training.manifest manifest --dataset-root dataset --strict-files
```

See [manifest/README.md](manifest/README.md) for the format. Version 1 trains on open data only:
public domain, CC BY, CC0, author grants that allow commercial reuse, and synthetic pages.
Manga109-s is not used. Its terms allow commercial use of trained models with disclosure, and it
would be reconsidered only if the benchmark shows a manga gap.

### 2. Labels

COCO JSON at `dataset/annotations/train.json` and `val.json`, with `images[].file_name` equal to
the manifest `file`. Categories are matched by name:

| Index | Name | Notes |
| --- | --- | --- |
| 0 | `panel` | |
| 1 | `balloon` | Speech and thought balloons |
| 2 | `caption` | Narration boxes |
| 3 | `sfx` | Sound effects |

`scripts/comics_to_coco.py` converts the COMICS panel annotations into this layout. It writes
labels only; those images still need manifest rows.

### 3. Train

```bash
python -m leaf_training.train --dataset dataset --manifest manifest --epochs 60 --batch 8
```

The device is picked automatically (CUDA, then Apple MPS, then CPU). Each epoch reports AP50 and
AP75 on the validation split. Outputs go to `runs/leaf_panels/`: `best/` and `last/` weights and
`run.json`, which records the base checkpoint, settings, metrics and the license bases and
sources of the images used. `run.json` feeds the model card.

Preprocessing matches the app: letterbox into 640x640 with gray (114) padding, RGB in [0, 1].

### 4. Export

```bash
pip install -r requirements-export.txt
python -m leaf_training.export_litert --weights runs/leaf_panels/best --out leaf_panels_v1.tflite
```

The exported model keeps the tensor layout the shared decoder already reads:

- input `[1, 640, 640, 3]` float32
- output `[1, 300, 6]` float32, rows of `[x1, y1, x2, y2, score, class]` in input pixels

There is one row per decoder query and no NMS is needed. The export runs the converted model and
fails if it differs from PyTorch by more than the tolerance. Three adjustments are made to the
graph for the converter, all checked by that comparison: GELU is written with a sigmoid, the sine
position embeddings are stored as constants for the fixed input size, and top-k uses LiteRT's
built-in op.

### 5. Model card

Fill in [MODEL_CARD_TEMPLATE.md](MODEL_CARD_TEMPLATE.md) for every model that leaves this folder.

## Expectations

- Borderless spreads have no panel edge to learn, so the app's whole-page fallback stays.
- Golden Age public-domain art differs from modern color comics. Augmentation (color, grayscale,
  scale and position) helps, and the benchmark should report results per style.
