"""Stage the pinned upstream Android NFQUEUE binary and its matching Lua files."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import tarfile
import tempfile
from urllib.request import urlopen
from xml.etree import ElementTree


ROOT = Path(__file__).resolve().parents[1]
UPSTREAM = "zapret2-v1.0.8"
RELEASE = "https://github.com/bol-van/zapret2/releases/tag/v1.0.8"
ARCHIVE_URL = "https://github.com/bol-van/zapret2/releases/download/v1.0.8/zapret2-v1.0.8.tar.gz"
ARCHIVE_HASH = "fbd2c39941eea436dce5df4ab51fd19163f31d6b6b49131195400cc552fe77ff"
ABI = {"arm64-v8a": "arm64", "armeabi-v7a": "arm", "x86_64": "x86_64"}


def stage(stream, out):
    if hashlib.file_digest(stream, "sha256").hexdigest() != ARCHIVE_HASH:
        raise SystemExit("Unexpected zapret2 v1.0.8 release archive hash")
    stream.seek(0)
    assets = out / "root-assets"
    shutil.copytree(ROOT / "app/src/main/assets", assets, dirs_exist_ok=True)
    info_path = assets / "BUILD_INFO.json"
    info = json.loads(info_path.read_text(encoding="utf-8"))
    with tarfile.open(fileobj=stream, mode="r:gz") as upstream:
        def member(name):
            with upstream.extractfile(UPSTREAM + "/" + name) as stream:
                return stream.read()

        for abi, arch in ABI.items():
            relative = f"lib/{abi}/libnfqws2_root.so"
            target = out / "stage" / relative
            content = member(f"binaries/android-{arch}/nfqws2")
            target.write_bytes(content)
            info["native_libraries_sha256"][relative] = hashlib.sha256(content).hexdigest()
        for name in ("zapret-lib.lua", "zapret-antidpi.lua"):
            (assets / "root" / name).write_bytes(member("lua/" + name))
        (assets / "root/LICENSE-zapret2.txt").write_bytes(member("docs/LICENSE.txt"))
    manifest = ElementTree.parse(ROOT / "app/src/main/AndroidManifest.xml").getroot()
    android = "{http://schemas.android.com/apk/res/android}"
    info.update(version=manifest.attrib[android + "versionName"],
                version_code=int(manifest.attrib[android + "versionCode"]))
    info["root_mode"] = {
        "base_android_version": "1.1",
        "base_android_version_code": 59,
        "upstream": RELEASE,
        "upstream_release_archive_sha256": ARCHIVE_HASH,
        "family": "IPv4 TCP",
        "strategy_source": "main screen TCP catalogue",
        "strategy_count": info["profile_count"],
        "destination_port_modes": ["single", "range", "all"],
    }
    info_path.write_text(json.dumps(info, indent=2, ensure_ascii=False, sort_keys=True) + "\n", encoding="utf-8")
    # Use the same notices for the two asset names.
    shutil.copyfile(assets / "THIRD_PARTY_NOTICES.md", assets / "THIRD_PARTY_NOTICES.txt")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--archive", type=Path, default=os.environ.get("IGARECK_ROOT_UPSTREAM"))
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.archive is not None:
        with args.archive.open("rb") as archive:
            stage(archive, args.output)
    else:
        with tempfile.TemporaryFile() as archive:
            with urlopen(ARCHIVE_URL, timeout=60) as response:
                shutil.copyfileobj(response, archive)
            archive.seek(0)
            stage(archive, args.output)
