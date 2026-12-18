from pathlib import Path
from urllib.request import urlopen
from io import BytesIO
import hashlib
import tarfile
import sys

root = Path(__file__).resolve().parent

base = (
    "https://github.com/espressif/esp-emulator/"
    "releases/download/v1.5.0/"
)

expected = {}
for line in (root / "WASM_SHA256SUMS.txt").read_text().splitlines():
    digest, name = line.split()
    expected[name] = digest

verify_only = "--verify-download" in sys.argv
pending = set(expected)

if not verify_only:
    for name, digest in expected.items():
        path = root / name
        if path.exists():
            actual = hashlib.sha256(path.read_bytes()).hexdigest()
            if actual != digest:
                raise SystemExit(f"Checksum mismatch: {name}")
            pending.remove(name)
            print("VERIFIED:", name)

for archive in [
    "esp-emu-1.5.0-examples.tar.gz",
    "esp-emu-1.5.0-wasm.tar.gz"
]:
    if not pending:
        break

    with urlopen(base + archive, timeout=60) as response:
        data = response.read()

    with tarfile.open(fileobj=BytesIO(data), mode="r:gz") as tar:
        for member in tar.getmembers():
            name = Path(member.name).name

            if not member.isfile() or name not in pending:
                continue

            content = tar.extractfile(member).read()
            digest = hashlib.sha256(content).hexdigest()

            if digest != expected[name]:
                continue

            if not verify_only:
                (root / name).write_bytes(content)

            pending.remove(name)
            print("VERIFIED:", name)

if pending:
    raise SystemExit("Missing verified components: " + ", ".join(sorted(pending)))

print("WASM PARTS READY")
