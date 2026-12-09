# Source provenance

Android upstream: https://github.com/ItsRetroPup/Mimir

Imported from local checkout commit `39617c1a9fb9321671d74c4c21552466af7e2b9c` (MIT). The Android checkout was read only and remains unchanged by this work.

`core/src/main/kotlin/pup/app/mimir/domain` contains the reused ROM models, path handling, scanner, change planner, archive/native/CHD planners, frontend presets, system aliases, patch algorithms, ZIP utilities, 3DS inspection, XDVDFS conversion, and usage totals. Matching domain tests were copied into `core/src/test`.

Desktop changes to this baseline:

- XISO exposes a layout-independent digest of directory metadata and game file contents, and validates filename bounds.
- Patch allocation and zipped-ROM reads enforce memory limits; ZIP inspection supports cancellation and decompression limits.
- Desktop adapters provide non-destructive XISO destinations instead of using Android's in-place replacement policy. Imported Android model/planner compatibility types remain in the core but do not control desktop execution.

The launcher artwork and Rubik font came from Android app resources. The original font license is included. Platform icon files wrap/export the existing artwork; no replacement logo was generated.

The Azahar CLI patch and Android build references in `docs/upstream` are copied unchanged for provenance. The supplementary `docs/azahar-desktop-cli.patch` links the standalone CLI against macOS CoreFoundation/Foundation and Objective-C. Desktop builds use `scripts/build-native.py`; Android ARM64 executables are never used on desktop.

Native backend revisions are recorded in `runtime/backends.lock.json`. NSZ uses its upstream desktop API through a new protocol worker, preserving Android's compression settings. No ROMs, keys, or proprietary content were copied.
