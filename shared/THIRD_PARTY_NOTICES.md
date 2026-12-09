# Third-party notices

Mimir code is MIT licensed; see LICENSE. Reused Android Mimir code is by RetroPup and retains its MIT license. Backend components are separate executables or Python packages, distributed under their own terms.

| Component | License | Source / revision |
| --- | --- | --- |
| CHDMan / MAME | GPL-2.0-or-later | https://github.com/mamedev/mame · ecf0add29f06ba131994dca5b88c3a0edf6c2ad8 |
| DolphinTool | GPL-2.0-or-later | https://github.com/dolphin-emu/dolphin · 73de7b8d3e59d4bef685f582d305b65bdb85a707 |
| Azahar CLI | GPL-2.0-or-later | https://github.com/azahar-emu/azahar · e11f3da49346a45c400001ea424de298649618c8 plus docs/upstream/azahar-compression-cli.patch and docs/azahar-desktop-cli.patch |
| NSZ 5.0.0 | MIT | https://github.com/nicoboss/nsz |
| CPython | PSF-2.0 and bundled component licenses | https://github.com/astral-sh/python-build-standalone · runtime/backends.lock.json |
| pycryptodome 3.21.0 | BSD/public-domain component terms | https://github.com/Legrandin/pycryptodome |
| python-zstandard 0.23.0 | BSD-3-Clause | https://github.com/indygreg/python-zstandard |
| Apache Commons Compress 1.27.1 | Apache-2.0 | https://commons.apache.org/proper/commons-compress/ |
| XZ for Java 1.10 | 0BSD | https://tukaani.org/xz/java.html |
| Rubik | SIL OFL-1.1 | Imported font and license from Android Mimir |
| Kotlin / Compose / coroutines / serialization | Apache-2.0, with component notices | https://github.com/JetBrains/compose-multiplatform |

License text resources copied from Android are in `desktop/src/main/resources/licenses`. The runtime builder retains Python's distribution files and records resolved Python dependencies, including enlighten, blessed, prefixed, wcwidth, jinxed, and conditional Windows dependencies. Preserve their package metadata and license files in release bundles.

The native build script writes corresponding-source archives, including checked-out submodules, the Azahar patch, and build instructions. Publish these beside every release containing GPL executables. Archive any additional patches or dependency build inputs used to make a release. The signing/packaging script refuses a stable release candidate without source archives; it does not publish anything automatically.
