# Model card: leaf_panels_vN

Copy this file next to each released model and fill in every section. Values marked
`run.json` come from the training run's `run.json`.

## Summary

- **File:** `leaf_panels_vN.tflite`, sha256 `...`, size ... MB
- **Task:** detect panels, balloons, captions and sound effects on a comic page
- **Released:** YYYY-MM-DD, in Leaf version ...
- **Weights license:** Apache-2.0 (pending Bryan's decision between Apache-2.0 and MPL-2.0)

## Lineage

| Item | Value | License |
| --- | --- | --- |
| Architecture | D-FINE-N | Apache-2.0 |
| Model code | Hugging Face `transformers` version ... | Apache-2.0 |
| Starting weights | `ustc-community/dfine-nano-coco` at revision ... (`run.json`) | Apache-2.0 |
| Training code | `training/` at commit ... | MPL-2.0 |
| Exporter | `litert-torch` version ... | Apache-2.0 |

The starting weights were trained by the D-FINE authors on COCO, with a backbone pretrained on
ImageNet. The ImageNet image terms are research-oriented. Using such backbones in commercial
software is common practice; it is disclosed here so the chain is complete.

No Ultralytics code or weights were used.

## Training data

- **Manifest:** `training/manifest/manifest.jsonl` at commit ..., ... pages
- **Validation:** `python -m leaf_training.manifest manifest --dataset-root dataset --strict-files` passed on YYYY-MM-DD

| License basis (`run.json`) | Tier | Pages | Sources |
| --- | --- | --- | --- |
| `us-pd-published-before-1931` | 1 | | |
| `us-pd-not-renewed` | 2 | | |
| `us-pd-no-notice` | 2 | | |
| `cc0-1.0` | 1 | | |
| `cc-by-4.0` | 1 | | |
| `author-free-use-grant` | 1 | | |
| `leaf-synthetic` | 1 | | |

**Credits required by the data** (every distinct `credit_line`):

- ...

**Obligations carried by the data** (from `sources.json` and row `obligations`), and how each was met:

- ...

**Not used:** Manga109, Manga109-s, eBDtheque, PopManga, Pepper&Carrot, purchased comics.
If a later version uses Manga109-s, its terms require that use to be disclosed here.

## Evaluation

Benchmark: ... (name, page count, commit). The benchmark is never trained on.

| Metric | This model | Previous model |
| --- | --- | --- |
| Panel AP50 | | |
| Panel AP75 | | |
| Reading-order accuracy per page | | |
| Balloon recall | | |
| Framing quality | | |
| Time per page on ... (device) | | |

Per-style results (Western color, Golden Age, manga RTL, webcomic, borderless, splash): ...

## Interface

- Input `[1, 640, 640, 3]` float32, RGB in [0, 1], letterboxed with gray 114 padding
- Output `[1, 300, 6]` float32 rows of `[x1, y1, x2, y2, score, class]` in input pixels
- Classes: 0 panel, 1 balloon, 2 caption, 3 sfx
- Export check: largest row mismatch against PyTorch ...

## Known limits

- ...
