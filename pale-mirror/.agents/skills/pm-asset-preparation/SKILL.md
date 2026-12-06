---
name: pm-asset-preparation
description: Prepare existing Pale Mirror raster textures or icons for Minecraft with correct dimensions, alpha, palette and previews. Not an entity-model exporter, geometry-generation workflow or automatic image-generation request.
---

# Prepare assets against their actual renderer

Inspect the target resource path, renderer/model/atlas contract and an existing
native sample before choosing dimensions, alpha and filtering. Preserve source
assets. Use `pm-um sprite --help` for fitting, palette transfer, sheet slicing,
nearest-neighbour previews and tile checks only when that operation is needed.

```bash
/home/rd/.local/bin/pm-um sprite info /absolute/input.png
/home/rd/.local/bin/pm-um sprite preview /absolute/input.png /absolute/preview.png --scale 6
```

Inspect the output at native scale and enlarged. Avoid repeated resizing and
silent alpha loss. Sprite conversion is not proof of Minecraft model/UV/render
compatibility; verify the affected integration when making that claim.

Do not auto-enable fal, purchase API calls or download new models. New image
generation/editing follows host image-tool requirements and the applicable
project visual/automodel rules. This skill adds preparation utilities only.

Reference: Universal Modder `asset-pipeline`, pinned in
`/home/rd/proj/pm-governance/pale-mirror/docs/modding-assistance.md`.
