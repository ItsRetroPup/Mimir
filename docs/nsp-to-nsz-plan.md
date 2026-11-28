# Plan: NSP to NSZ conversion (issue #13)

Status: researched 2026-11-26, not started. Revisit before building.

## Summary

Add an "NSP to NSZ" converter that writes **block-compressed** NSZ using the NSZ Python
library Mimir already bundles (nsz 5.0.0, MIT, run through Chaquopy for the NSZ to NSP
tool). No new dependency and no code from Eden is needed. The main risk is that NSZ's
compressor uses `multiprocessing`, which probably doesn't work in Chaquopy on Android.
A thread-based shim should fix that.

## What Eden PR #4552 is (and isn't)

<https://git.eden-emu.dev/eden-emu/eden/pulls/4552>, "[core] Support block-compressed NSZ
and XCZ", merged 2026-10-26.

- **Read support only.** Eden can boot and install `.nsz`/`.xcz` files. The PR has no compressor.
- **Only block NSZ (`nsz -B`, "NCZBLOCK") is playable.** Solid NSZ is hidden from the game
  list and only decoded on the install-to-NAND path. **So Mimir must write block NSZ.**
- **Do not copy its code.** It is C++, tied to Eden's VFS, crypto and loader, and licensed
  GPL-3.0-or-later. Mimir is MIT.
- It supports block size exponents from 14 to 32. NSZ's default (20, 1 MiB) is inside that range.

## The compressor we already ship

nsz 5.0.0 (`BlockCompressor.py`):

```python
blockCompress(filePath, compressionLevel, keep, fixPadding, useLongDistanceMode,
              blockSizeExponent, outputDir, threads, statusReport=None, id=0)
# .nsp -> blockCompressNsp(...), .xci -> blockCompressXci(...)
```

- It writes `<outputDir>/<stem>.nsz`. It needs `prod.keys`, loaded the same way
  `_load_keys` in `app/src/main/python/mimir_nsz.py` already does.
- It reports progress through `statusReport[id] = [read, written, total, "Compressing"]`.
  That's the same shape `_ProgressStatus` in `mimir_nsz.py` already handles, so progress
  and cancellation come for free.
- **It swallows errors.** On any exception except `Keys.MissingKeyError` it prints, deletes
  the output and *returns normally*. The adapter must check that the `.nsz` exists (and is
  non-empty) afterwards.
- With `keep=False` (the CLI default), delta fragments (`Type.Content.DATA`) are dropped.
  That matches what `nsz -B` does by default.
- XCI to XCZ works through the same call (`blockCompressXci`) if we want it later.

## Risk: multiprocessing on Android

`blockCompressContainer` always creates `multiprocessing.Manager()` and starts `threads`
worker `Process`es running `compressBlockTask`, fed by `manager.Queue`. With `threads=0`
nothing consumes the queue, so that doesn't avoid it. Starting processes is generally not
supported in Chaquopy / Android Python, so expect it to fail as-is (**unverified, test first**).

Planned fix in `mimir_nsz.py`, without patching the library: before calling it, replace
`nsz.BlockCompressor.Process` with `threading.Thread` and `nsz.BlockCompressor.Manager`
with a small in-process stand-in providing `list()`, `Queue(n)` (`queue.Queue`),
`Value("i", v)` and `Lock()` (`threading.Lock`). That's about 40 lines. zstandard releases
the GIL while compressing, so threads still use several cores. Also check
`ThreadSafeCounterManager.Counter`, which nsz selects on Android; it takes the manager, so
the stand-in covers it.

## Implementation outline

1. **Spike first:** add the shim and a `compress_nsp(source_path, output_path, keys_path, callback)`
   function to `mimir_nsz.py`, then compress one real NSP on the Thor. Confirm the output
   boots in Eden, and time it at a few compression levels.
2. **Converter:** add `ConverterTool.NspNsz` in `domain/RomModels.kt`
   (`sourceExtensions = setOf("nsp")`, output `.nsz`, backend `EmbeddedPython`). Route it in
   `data/NativeConverterRunner.kt` next to `convertNsz`, and reuse the `prod.keys` check
   and `NszConversionCallback`.
3. **Home and Stats:** add a save block in the Space savers slot (it has one empty cell). It
   counts in Stats, since `UsageStats.kt` only excludes `NszNsp`.
4. **Strings:** tool name, description and goal in all 11 locales. Mention that `prod.keys`
   is required and that output is block NSZ for Eden and other emulators.
5. **Licences:** nothing new. Update the NSZ line in `THIRD_PARTY_NOTICES.md` to say it is
   used for compression too.
6. **Tests:** planner tests, as for the other converters.

## Open questions

- **Compression level.** NSZ's default is 18, which may be far too slow on a handheld.
  Choose from the spike timings, and maybe offer a fast/small choice.
- **Delete the original NSP after success,** like CHDMan's option, or always keep it?
- **XCI to XCZ** in the same tool, or later?
- **Verifying output.** NSZ has a verify mode (`--quick-verify`). Is it worth the extra
  time per game?
