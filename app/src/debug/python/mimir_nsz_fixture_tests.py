"""Synthetic, unencrypted container tests. Contains no game data or console keys."""
from pathlib import Path
import mimir_nsz as adapter


class Callback:
    def __init__(self, cancelled=False):
        self.cancelled = cancelled
        self.progress = []

    def isCancellationRequested(self):
        return self.cancelled

    def onProgress(self, value):
        assert 0 <= value <= 1
        self.progress.append(value)


def run(directory):
    from nsz.Fs import Xci, Hfs0
    folder = Path(directory)
    folder.mkdir(parents=True, exist_ok=True)
    header = bytearray(0x200)
    header[0x100:0x104] = b"HEAD"
    header[0x130:0x138] = (0xf000).to_bytes(8, "little")
    seed = folder / "header.xci"
    seed.write_bytes(header)
    source = folder / "fixture.xci"
    payload = b"Mimir synthetic fixture\n" * 4096
    with Xci.XciStream(str(source), originalXciPath=seed) as writer:
        writer.hfs0.written = False
        target = writer.hfs0.add("secure", 0)
        with Hfs0.Hfs0Stream(target, writer.f) as partition:
            partition.add("fixture.txt", len(payload)).write(payload)
        size = (partition.actualSize + 0x1ff) & ~0x1ff
        writer.hfs0.resize("secure", size)
        writer.hfs0.addpos += size
    old_load = adapter._load_keys
    adapter._load_keys = lambda _: None  # Synthetic files contain no encrypted NCA.
    try:
        compressed = folder / "fixture.xcz"
        adapter.compress_xci(str(source), str(compressed), "", Callback())
        assert compressed.is_file()
        estimate = adapter.estimate_output_size(str(compressed), "")
        assert estimate >= len(payload)
        restored = folder / "restored"
        restored.mkdir(exist_ok=True)
        output = restored / "restored.xci"
        adapter.decompress_nsz(str(compressed), str(output), "", Callback())
        reader = Xci.Xci()
        reader.open(str(output), "rb")
        try:
            secure = next(p for p in reader.hfs0 if p._path == "secure")
            content = next(p for p in secure if p._path == "fixture.txt")
            content.seek(0)
            assert content.read() == payload
        finally:
            reader.close()
        cancelled = folder / "cancelled.xcz"
        try:
            adapter.compress_xci(str(source), str(cancelled), "", Callback(True))
            raise AssertionError("Cancellation was ignored")
        except adapter._Cancelled:
            assert not cancelled.exists()
        corrupt = folder / "corrupt.xcz"
        corrupt.write_bytes(b"invalid")
        try:
            adapter.estimate_output_size(str(corrupt), "")
            raise AssertionError("Corrupt container was accepted")
        except (ValueError, TypeError, IndexError, OSError, AttributeError):
            pass
        from concurrent.futures import ThreadPoolExecutor
        from zstandard import ZstdCompressor, ZstdDecompressor
        blocks = [bytes([i]) * (1024 + i) for i in range(9)]
        with ThreadPoolExecutor(max_workers=2) as pool:
            compressed_blocks = adapter._compress_batch(pool, [ZstdCompressor(), ZstdCompressor()], blocks)
        for original, packed in zip(blocks, compressed_blocks):
            assert (ZstdDecompressor().decompress(packed) if len(packed) < len(original) else packed) == original
        return "XCZ synthetic round-trip, cancellation, threaded blocks and invalid input passed"
    finally:
        adapter._load_keys = old_load
