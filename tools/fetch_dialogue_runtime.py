"""Fetch the pinned, official ONNX Runtime Android AAR and verify the bytes."""
import hashlib
from pathlib import Path
from urllib.request import urlopen

VERSION = '1.22.0'
NAME = f'onnxruntime-android-{VERSION}.aar'
URL = f'https://repo.maven.apache.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/{VERSION}/{NAME}'
SHA256 = '04a4617a9c797cf49225595e45b5546081cb34c86ac817581141577d3b7dbfe2'


def main():
    destination = Path(__file__).resolve().parents[1] / 'app' / 'libs' / NAME
    destination.parent.mkdir(parents=True, exist_ok=True)
    temp = destination.with_suffix('.part')
    try:
        with urlopen(URL, timeout=30) as response, temp.open('wb') as out:
            digest = hashlib.sha256()
            count = 0
            while block := response.read(1 << 20):
                count += len(block)
                if count > 32 * (1 << 20):
                    raise IOError('Unexpected runtime size')
                digest.update(block)
                out.write(block)
        if digest.hexdigest() != SHA256:
            raise IOError('Unexpected runtime digest')
        temp.replace(destination)
    finally:
        temp.unlink(missing_ok=True)
    print(destination)


if __name__ == '__main__':
    main()
