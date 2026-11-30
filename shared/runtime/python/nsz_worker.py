"""One request per isolated worker; stdout is protocol v1, diagnostics go to stderr."""
import contextlib
import json
import multiprocessing
import os
import signal
import tempfile
import shutil
from pathlib import Path
import sys

PROTOCOL = 1


class WorkerError(ValueError):
    """Only locally-authored, key-free messages may cross the worker protocol."""
    pass


def emit(event, **fields):
    print(json.dumps({"protocol": PROTOCOL, "event": event, **fields}), flush=True, file=sys.__stdout__)


class Status(dict):
    def __setitem__(self, key, value):
        super().__setitem__(key, value)
        # NSZ reports [processed, speed, total].
        if isinstance(value, (list, tuple)) and len(value) >= 3:
            emit("progress", value=min(1.0, max(0.0, value[0] / max(value[2], 1))))


def decompressed_size(source):
    """Conservative workspace preflight from NCZ section headers, without decompressing data."""
    from nsz.Fs import Nsp
    container = Nsp.Nsp()
    container.open(str(source), "rb")
    try:
        total = container.getFirstFileOffset()
        for entry in container:
            if not str(entry._path).lower().endswith(".ncz"):
                total += entry.size
                continue
            entry.seek(0x4000)
            if entry.read(8) != b"NCZSECTN":
                raise WorkerError("Invalid NCZ section table.")
            count = int.from_bytes(entry.read(8), "little")
            if not 1 <= count <= 4096:
                raise WorkerError("Invalid NCZ section count.")
            end = 0x4000
            for _ in range(count):
                section = entry.read(64)
                if len(section) != 64:
                    raise WorkerError("Truncated NCZ section table.")
                offset = int.from_bytes(section[:8], "little")
                length = int.from_bytes(section[8:16], "little")
                end = max(end, offset + length)
            total += end
        return total
    finally:
        container.close()


def compression_options(request):
    """Validated compression settings. Anything missing or out of range falls back to safe values."""
    raw = request.get("options") or {}
    def bounded(name, default, low, high):
        value = raw.get(name, default)
        return value if isinstance(value, int) and not isinstance(value, bool) and low <= value <= high else default
    mode = raw.get("mode", "block")
    return {
        "mode": mode if mode in ("block", "solid") else "block",
        "level": bounded("level", 18, 1, 22),
        "block_exponent": bounded("blockExponent", 20, 14, 32),
        "threads": bounded("threads", 0, 0, 64) or max(1, min(os.cpu_count() or 1, 8)),
        "long_distance": raw.get("longDistance") is True,
        "fix_padding": raw.get("fixPadding") is True,
    }


def verify_only(request):
    """Read-only integrity check of one NSP/NSZ. Nothing is written next to the source."""
    source, keys = Path(request["source"]), Path(request["keys"])
    if not keys.is_file() or not keys.stat().st_size:
        raise WorkerError("Import prod.keys before verifying Switch packages.")
    if not source.is_file():
        raise WorkerError("Source is missing.")
    if source.suffix.lower() not in (".nsp", ".nsz"):
        raise WorkerError("Only NSP and NSZ packages can be verified.")
    with tempfile.TemporaryDirectory(prefix=".mimir-verify-") as staging:
        target = source
        if source.suffix != source.suffix.lower():
            # NSZ dispatches on a lowercase extension; verify through a link, leaving the file untouched.
            target = Path(staging) / (source.stem + source.suffix.lower())
            try:
                os.symlink(source, target)
            except OSError:
                raise WorkerError("Rename the file to a lowercase extension (.nsp or .nsz) to verify it.")
        from nsz.nut import Keys
        if not Keys.load(str(keys)):
            raise WorkerError("Unable to load the imported keys.")
        from nsz.Decompressor import verify
        verify(target, False, True, True, None, [Status(), 0], None)


def convert(request):
    if request.get("direction") == "verify":
        return verify_only(request)
    source, output = Path(request["source"]), Path(request["output"])
    keys = Path(request["keys"])
    if not keys.is_file() or not keys.stat().st_size:
        raise WorkerError("Import prod.keys before converting Switch packages.")
    if not source.is_file() or output.exists():
        raise WorkerError("Source is missing or the temporary output already exists.")
    # NSZ's dispatch is case-sensitive. Keep the library source untouched while normalising
    # uppercase extensions inside this job's private workspace.
    if source.suffix != source.suffix.lower():
        staging = output.parent / ".input"
        staging.mkdir()
        normalized = staging / (source.stem + source.suffix.lower())
        try:
            os.link(source, normalized)
        except OSError:
            if shutil.disk_usage(output.parent).free < source.stat().st_size + 64 * 1024 * 1024:
                raise WorkerError("Not enough space to stage this package.")
            shutil.copy2(source, normalized)
        source = normalized
    from nsz.nut import Keys
    if not Keys.load(str(keys)):
        raise WorkerError("Unable to load the imported keys.")
    from nsz.Decompressor import decompress, verify
    status = Status()
    if request["direction"] == "compress":
        options = compression_options(request)
        if options["mode"] == "solid":
            from nsz.SolidCompressor import solidCompress
            solidCompress(source, options["level"], False, options["fix_padding"], options["long_distance"],
                          output.parent, options["threads"], status, 0, None)
        else:
            from nsz.BlockCompressor import blockCompress
            blockCompress(source, options["level"], False, options["fix_padding"], options["long_distance"],
                          options["block_exponent"], output.parent, options["threads"], status, 0)
        generated = output.parent / (source.stem + ".nsz")
        if not generated.is_file():
            raise WorkerError("NSZ did not produce an output package.")
        verify(generated, options["fix_padding"], True, False, None, [status, 0], None)
    elif request["direction"] == "decompress":
        required = decompressed_size(source) + 64 * 1024 * 1024
        if shutil.disk_usage(output.parent).free < required:
            raise WorkerError("Not enough space for the decompressed package.")
        verify(source, False, True, False, None, [status, 0], None)
        decompress(source, str(output.parent), False, [status, 0], None)
        generated = output.parent / (source.stem + ".nsp")
        if not generated.is_file():
            raise WorkerError("NSZ did not produce an output package.")
    else:
        raise WorkerError("Unknown conversion direction.")
    if generated != output:
        generated.rename(output)


def main():
    request = json.loads(sys.stdin.readline())
    if request.get("protocol") != PROTOCOL:
        raise WorkerError("Unsupported worker protocol.")
    # NSZ prints information and warnings; never mix them into protocol messages.
    with open(os.devnull, "w") as quiet, contextlib.redirect_stdout(quiet), contextlib.redirect_stderr(quiet):
        convert(request)
    emit("completed", verified=True)


if __name__ == "__main__":
    multiprocessing.freeze_support()
    def stop(signum, frame):
        for child in multiprocessing.active_children():
            child.terminate()
        for child in multiprocessing.active_children():
            child.join(timeout=0.2)
            if child.is_alive():
                child.kill()
        raise SystemExit(130)
    signal.signal(signal.SIGTERM, stop)
    try:
        main()
    except Exception as error:
        # Deliberately omit exception text: third-party key errors can contain key material.
        emit("error", message=str(error) if isinstance(error, WorkerError) else "Switch conversion failed. Check the package and imported keys.")
        sys.exit(1)
