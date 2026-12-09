# Verification status

## Validated on macOS Apple Silicon

On 2026-11-29:

- Normal Gradle compilation of the complete Compose app and desktop services passed using the pinned Kotlin/Compose versions.
- **97 JVM tests passed, with zero failures or skips**, using the bundled CHDMan, DolphinTool, and Azahar executables. Coverage includes synthetic ISO → CHD verification, GameCube ISO → RVZ → ISO byte comparison, decrypted 3DS → ZCCI → CCI byte comparison, synthetic Redump → XISO content verification, and corruption detection.
- Archive, patch, organiser, queue, cancellation, filesystem conflict, shared-track, runtime integrity, history recovery, and version-comparison tests passed.
- **8 Python tests passed**, covering worker protocol, bounded progress, key-log suppression, strict imported-key handling, NCZ expansion preflight, and manifest generation.
- The bundled Python runtime passes an NSP → NSZ → NSP synthetic PFS0 smoke test. This fixture contains no NCA game data and uses a test-only key-loader mock; it does not validate encrypted NCA handling or real key loading.
- Pinned CHDMan, DolphinTool, and Azahar source builds succeeded. Native executable dependencies were inspected; the macOS ARM64 tools use only system frameworks/libraries. Standalone Python and pinned packages were assembled and checked.
- A self-contained macOS app image was built and launched. The unsigned preview DMG passed disk-image checksum verification. Its runtime startup, integrity manifest, Python worker smoke test, and desktop native-converter tests also passed from the mounted read-only image. Corresponding-source archives and SHA-256 checksums accompany the preview.

Visual review is still pending: Computer Use reports that access to Mimir is not approved, including after the user reported enabling it. No screenshot or interactive UI review is claimed.

## Required before a stable release

Run `.github/workflows/ci.yml` and the converter-runtime workflow on Windows x64, Linux x64, and Intel Mac runners. Those targets have not been validated from this Apple Silicon host.

For each installed package:

1. Launch on a clean machine without Java, Python, or converters on PATH. Check all backends start and their integrity manifests match.
2. Test keyboard-only navigation, focus visibility, both themes, scaling, long Unicode paths, large file lists, and Steam Deck Desktop Mode at 1280 × 800.
3. Exercise representative real-world disc descriptors and images in addition to the synthetic fixtures. Confirm format compatibility and deletion behaviour.
4. Privately test both Switch directions with entitled content and imported keys, including incorrect keys, encrypted NCA verification, and cancellation during multiprocessing. Do not commit those fixtures or keys.
5. Interrupt processes, disconnect removable drives, exhaust output space, change inputs after preview, and introduce conflicts. Confirm originals and valid outputs survive.
6. Stop/restart during conversion and organisation. Check interrupted history and organiser recovery journals; no job may restart automatically.
7. Produce and verify the Windows MSI signature and macOS signing/notarization/stapling using release credentials. Validate matching update links and publish corresponding-source artifacts with each release.

RVZ/ZCCI round-trip verification needs space for the compressed output plus an uncompressed image. NSZ preview shows a lower bound; the worker checks NCZ section extents before decompression. Disk-write failures preserve originals and remove temporary output.

No signed or notarized release has been produced, and no GitHub release has been published.
