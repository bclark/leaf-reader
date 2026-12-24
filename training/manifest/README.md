# Leaf Panels license manifest

Every image the panel detector is trained or validated on must have a row in this manifest.
The manifest is the evidence, per image, of where the image came from and why Leaf may train a
model on it and ship that model commercially. `leaf_training.train` refuses to start if any image
is missing from the manifest, has a license basis that `policy.json` does not allow, or no longer
matches its recorded hash.

Images are never committed. Only the manifest files in this folder are.

## Files

| File | Contents |
| --- | --- |
| `manifest.jsonl` | One JSON object per line, one line per page image that is in the set. |
| `sources.json` | One entry per source: its terms page, when the terms were read, standing obligations. |
| `skipped.jsonl` | One line per book, issue or page that was considered and left out, with the reason. Optional, but nothing should be dropped silently. |
| `policy.json` | The allowed license bases and the excluded sources. Changing it changes what may be trained on, so it is reviewed like code. |
| `example/` | A small fictional manifest that passes validation. Copy its shape, not its contents. |

`manifest.jsonl`, `sources.json` and `skipped.jsonl` are added by the dataset work; this folder
ships only the policy, this document and the example.

## `manifest.jsonl` fields

Required unless marked optional. Unknown extra fields are allowed and preserved.

| Field | Type | Meaning |
| --- | --- | --- |
| `page_id` | string | Stable id, unique in the file: `<source>/<book-slug>/<page index, 4 digits>`. |
| `file` | string | Image path relative to the dataset root, forward slashes, unique. COCO label files refer to the image by this same path. |
| `sha256` | string | SHA-256 of the image file as stored, 64 lowercase hex characters, unique. |
| `width`, `height` | integer | Pixels. |
| `source` | string | Key of an entry in `sources.json`. |
| `item_url` | string | Page for the book or issue on the source site. `null` only for synthetic pages. |
| `download_url` | string | Exact URL the file came from. `null` only for synthetic pages. |
| `retrieved_at` | string | ISO 8601 UTC timestamp of the download (or of generation). |
| `license_basis` | string | A key of `license_bases` in `policy.json`. See below. |
| `tier` | integer | `1` or `2`; must equal the tier `policy.json` gives the basis. |
| `evidence` | list | At least one `{type, url, quote, checked_at}`. `type` and `checked_at` are required, and so is at least one of `url` and `quote`. Each basis requires a particular `type`. |
| `credit_line` | string or null | Text that must accompany use. Required for `cc-by-4.0` and `author-free-use-grant`. |
| `creators` | list of strings | Credited artists and writers. Required (non-empty) for `cc-by-4.0` and `author-free-use-grant`. |
| `obligations` | list of strings | Other terms that follow this page, for example a usage report. Optional. |
| `title`, `issue`, `publisher`, `pub_date` | string or null | Bibliographic facts as printed in the indicia or given by the source. Optional. |
| `page_index` | integer | 0-based position in the book. Optional. |
| `notes` | string | Anything a reviewer should know. Optional. |
| `components` | list | Synthetic pages only: one `{sha256, download_url, license_basis, credit_line}` per piece of source art. |

## License bases

| `license_basis` | Tier | Evidence `type` required | Meaning |
| --- | --- | --- | --- |
| `us-pd-published-before-1931` | 1 | `publication-date` | Published in the US in 1930 or earlier. |
| `us-pd-not-renewed` | 2 | `renewal-check` | Published in the US 1931 to 1963 with notice, copyright not renewed. The evidence names the renewal list searched, the search term and the result (the quoted entry, or "no entry"). |
| `us-pd-no-notice` | 2 | `notice-check` | Published in the US before 1978 without a copyright notice. |
| `cc0-1.0` | 1 | `license-statement` | CC0 dedication by the rights holder. |
| `cc-by-4.0` | 1 | `license-statement` | CC BY 4.0 with no added restriction on machine-learning use. |
| `author-free-use-grant` | 1 | `license-statement` | The author's own published terms allow free reuse including commercial use. Quote the terms in evidence; list their conditions in `obligations`. |
| `leaf-synthetic` | 1 | `generator` | Composed by the Leaf synthetic generator. Every piece of art is listed in `components` with its own allowed basis. |

Tier 1 holds worldwide or by explicit grant. Tier 2 is a United States public-domain basis only;
keeping the tier on each row lets a later release train on tier 1 alone if that is ever needed.

Anything else, including non-commercial or no-derivatives licenses, "copyright not evaluated"
scans, and research-only datasets, has no basis here and cannot be added to the manifest.
`policy.json` also lists sources that are excluded outright even if a row claims a basis.

## `sources.json`

An object keyed by source id:

```json
{
  "dcm": {
    "name": "Digital Comic Museum",
    "terms_url": "https://...",
    "terms_read_at": "2026-12-08T00:00:00Z",
    "obligations": []
  }
}
```

`terms_note` may replace `terms_url` for a source with no terms page (the synthetic generator).

## `skipped.jsonl` fields

`source`, `reason` and `checked_at` are required. `item_url`, `title`, `issue` and `evidence`
(same shape as above) are recommended.

## Labels

Box labels are separate from the license record. They are COCO JSON files at
`<dataset root>/annotations/train.json` and `val.json`, where each `images[].file_name` equals a
manifest `file`. Category names are `panel`, `balloon`, `caption` and `sfx`.

## Checking a manifest

From `training/`, with only Python installed:

```bash
python -m leaf_training.manifest manifest                 # format and policy
python -m leaf_training.manifest manifest --dataset-root dataset --strict-files
```

The second form also checks that each image exists, matches its `sha256`, `width` and `height`,
and that no image file sits under `<dataset root>/images/` without a row. Only `images/` is
walked, so review material such as thumbnails, contact sheets and quarantined pages can live in
other folders beside it. Keep every image that is meant for training under `images/`.

A failing run lists the first 50 problems and then a count per kind of problem. Some things pass
but print a warning: an `item_url` that equals the `download_url`, or that is a bare site root.

Evidence may carry more entries than the required type, with any `type` names you find useful
(for example `rights-statement` or `indicia`). They are kept as written.
