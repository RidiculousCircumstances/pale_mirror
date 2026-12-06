---
name: pm-package-hygiene
description: Inspect a Pale Mirror distribution staging directory for accidental private files, game binaries or packaging contamination before sharing. Supplements existing release verification; not a build correctness or security certification.
---

# Inspect only the intended distribution

Select the actual staging directory/artifact, not the whole source checkout,
Gradle cache or server world. Inspect its entries and dependency metadata against
the intended loader and Minecraft version. Check for keys, .env files, absolute
host paths, bundled decompiled/reference code and unintended game assets.

Optional advisory scanner:
```bash
/home/rd/.local/bin/pm-um publish check /absolute/distribution-staging
```

Inspect scanner implementation/options before passing sensitive directories.
Do not paste suspected secret values into chat or reports. The scanner is a
heuristic, not exhaustive secret detection or license clearance. Classify each
finding; do not delete files automatically or waive existing release gates.
Native dependency/remapping behavior still needs its relevant verification.

This skill does not authorize upload, release publication, commit, push or
server deployment. Those follow the actual user assignment and project rules.
Upstream pin and limitations:
`/home/rd/proj/pm-governance/pale-mirror/docs/modding-assistance.md`.
Adapted from Universal Modder `publish-mod`.
