"""Fetch and verify EasyRPG's official 0.8.1.1 Android release, then install the two libraries used by the host."""
import hashlib
import zipfile
from bootstrap import ROOT, TOOLS, download

VERSION = "0.8.1.1"
URL = f"https://easyrpg.org/downloads/player/{VERSION}/easyrpg-player-{VERSION}-android.apk"
SHA256 = "06fae3b0bb39e3efd11c624c16fff343fa192741329444d037a38fbcfa1c2cd6"
ARCHIVE = TOOLS / "easyrpg" / f"official-{VERSION}.apk"
LIBS = {"libSDL2.so": "libeasyrpg_sdl2.so", "libeasyrpg_android.so": "libeasyrpg_android.so"}


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def fetch():
    if not ARCHIVE.is_file() or digest(ARCHIVE) != SHA256:
        download(URL, ARCHIVE)
    if digest(ARCHIVE) != SHA256:
        raise ValueError("EasyRPG Android APK checksum mismatch")
    with zipfile.ZipFile(ARCHIVE) as apk:
        for abi in ("arm64-v8a", "x86"):
            target = ROOT / "app/src/main/jniLibs" / abi
            target.mkdir(parents=True, exist_ok=True)
            for src, dst in LIBS.items():
                # Keep SDL's original ELF SONAME for DT_NEEDED. The Android
                # host loads our uniquely named copy first in its own process.
                (target / dst).write_bytes(apk.read(f"lib/{abi}/{src}"))
    print(f"EasyRPG {VERSION}: verified arm64 and x86 binaries installed")


if __name__ == "__main__":
    fetch()
