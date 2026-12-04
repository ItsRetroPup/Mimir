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


def safe_member_name(name):
    """A file name from inside a package, or an error. Package contents are untrusted: a name like
    ../../x or /etc/x must never be allowed to leave the folder we are extracting into."""
    if not isinstance(name, str) or not name or name in (".", "..") or "\x00" in name or "/" in name or "\\" in name:
        raise WorkerError("This package contains an unsafe file name, so it was not extracted.")
    return name


def unpack_safely(container, output, emit_progress=None):
    """Copy every file out of an opened package into `output` (which must not exist yet).
    Never overwrites, and never writes outside `output`."""
    output = Path(output)
    if output.exists():
        raise WorkerError("The output folder already exists.")
    members = list(container)
    names = [safe_member_name(member._path) for member in members]
    if len({n.lower() for n in names}) != len(names):
        raise WorkerError("This package contains duplicate file names, so it was not extracted.")
    output.mkdir(parents=True)
    root = output.resolve()
    total = max(sum(member.size for member in members), 1)
    done = 0
    for member, name in zip(members, names):
        destination = (root / name)
        if destination.resolve().parent != root:
            raise WorkerError("This package contains an unsafe file name, so it was not extracted.")
        member.rewind()
        with open(destination, "xb") as handle:
            while True:
                block = member.read(0x100000)
                if not block:
                    break
                handle.write(block)
                done += len(block)
                if emit_progress:
                    emit_progress(min(1.0, done / total))


def extract_only(request):
    source, output = Path(request["source"]), Path(request["output"])
    if not source.is_file():
        raise WorkerError("Source is missing.")
    if source.suffix.lower() not in (".nsp", ".nsz"):
        raise WorkerError("Only NSP and NSZ packages can be extracted.")
    from nsz.Fs import Nsp
    container = Nsp.Nsp()
    container.open(str(source), "rb")
    try:
        unpack_safely(container, output, lambda value: emit("progress", value=value))
    finally:
        container.close()


def create_only(request):
    """Pack plain files into a new NSP at `output`, then re-open it and check the file list."""
    output = Path(request["output"])
    files = request.get("files")
    if not isinstance(files, list) or not 1 <= len(files) <= 256 or not all(isinstance(f, str) for f in files):
        raise WorkerError("Choose between 1 and 256 files to pack.")
    paths = [Path(f) for f in files]
    if not all(p.is_file() for p in paths):
        raise WorkerError("One of the files to pack is missing.")
    names = [p.name for p in paths]
    if len({n.lower() for n in names}) != len(names):
        raise WorkerError("Two files to pack share the same name.")
    if output.exists():
        raise WorkerError("The temporary output already exists.")
    from nsz.Fs import Nsp
    package = Nsp.Nsp()
    package.path = str(output)
    if not package.pack([str(p) for p in paths], request.get("fixPadding") is True, False):
        raise WorkerError("NSP creation failed.")
    check = Nsp.Nsp()
    check.open(str(output), "rb")
    try:
        packed = sorted((m._path, m.size) for m in check)
    finally:
        check.close()
    if packed != sorted((p.name, p.stat().st_size) for p in paths):
        raise WorkerError("The new NSP does not match the files that were packed.")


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
    if request.get("direction") == "extract":
        return extract_only(request)
    if request.get("direction") == "create":
        return create_only(request)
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
    # Packages (NSP/NSZ) and cartridge images (XCI/XCZ) pair up the same way: compress adds the "z", decompress removes it.
    suffix = source.suffix.lower()
    pairs = {"compress": {".nsp": ".nsz", ".xci": ".xcz"}, "decompress": {".nsz": ".nsp", ".xcz": ".xci"}}
    wanted = pairs.get(request["direction"])
    if wanted is None:
        raise WorkerError("Unknown conversion direction.")
    if suffix not in wanted:
        raise WorkerError("This file type can't be converted in this direction.")
    result_suffix = wanted[suffix]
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
        generated = output.parent / (source.stem + result_suffix)
        if not generated.is_file():
            raise WorkerError("NSZ did not produce an output package.")
        verify(generated, options["fix_padding"], True, False, None, [status, 0], None)
    elif request["direction"] == "decompress":
        # NSZ files can be measured exactly; for XCZ be generous (a decompressed cartridge can be several times larger).
        required = (decompressed_size(source) if suffix == ".nsz" else source.stat().st_size * 3) + 64 * 1024 * 1024
        if shutil.disk_usage(output.parent).free < required:
            raise WorkerError("Not enough space for the decompressed package.")
        verify(source, False, True, False, None, [status, 0], None)
        decompress(source, str(output.parent), False, [status, 0], None)
        generated = output.parent / (source.stem + result_suffix)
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
