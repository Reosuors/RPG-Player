#!/usr/bin/env python3
"""Prepare the app-owned Ren'Py 8.6.2 desktop runner from exact official archives. No APK build."""
import argparse
import hashlib
from pathlib import Path, PurePosixPath
import shutil
import tarfile
import tempfile
import urllib.request
import zipfile

BASE='https://github.com/renpy/renpy/releases/download/8.6.2.26112614/'
SDK='renpy-8.6.2-sdk.tar.bz2'
WEB='renpy-8.6.2-web.zip'
PINS={SDK:'7a687929dc1db3672c92f2f2d950629ea0651dd72677d2e2fd1b59bfdbec7406',
      WEB:'b626dcc2aea42a0056c515bab73ea02a8aa020682310a3508baa23fe6e5da322'}
WEB_FILES=('index.html','renpy-pre.js','renpy.js','renpy.wasm','renpy.data','web-presplash.jpg')
ROOT=Path(__file__).resolve().parents[1]


def digest(path):
    h=hashlib.sha256()
    with path.open('rb') as src:
        for chunk in iter(lambda:src.read(1024*1024),b''):
            h.update(chunk)
    return h.hexdigest()


def verified(name, supplied, tmp):
    if supplied is None:
        supplied=tmp/name
        with urllib.request.urlopen(BASE+name, timeout=60) as response, supplied.open('wb') as dest:
            shutil.copyfileobj(response,dest)
    if digest(supplied)!=PINS[name]:
        raise SystemExit(f'Official SHA-256 mismatch: {name}')
    return supplied


def members(sdk):
    # Read the published SDK layout, never unpack paths to the operating system.
    with tarfile.open(sdk,'r:bz2') as archive:
        root='renpy-8.6.2-sdk/'
        for entry in archive:
            if not entry.isfile() or not entry.name.startswith(root):
                continue
            name=entry.name[len(root):]
            if name in ('renpy.py','LICENSE.txt'):
                yield ('main.py' if name=='renpy.py' else name),archive.extractfile(entry).read()
                continue
            if not name.startswith('renpy/') or name.endswith('.py'):
                continue
            # Same Python 3.12 bytecode location rule as the official Web distributor.
            if '/__pycache__/' in name:
                if not name.endswith('.cpython-312.pyc'):
                    continue
                name=name.replace('/__pycache__/','/').removesuffix('.cpython-312.pyc')+'.pyc'
            path=PurePosixPath(name)
            if any(p in ('','.','..') for p in path.parts) or '\\' in name or entry.size>8*1024*1024:
                raise SystemExit('Unexpected trusted SDK member')
            yield name,archive.extractfile(entry).read()


def build(sdk, web, output):
    output.mkdir(parents=True,exist_ok=True)
    (output/'verified.sha256').unlink(missing_ok=True)
    with zipfile.ZipFile(web) as files:
        for name in WEB_FILES:
            data=files.read('web/'+name)
            if name=='index.html':
                start=data.index(b'      if (navigator.serviceWorker)')
                next_script=data.index(b'  </script>',start)
                data=data[:start]+data[next_script:]
            (output/name).write_bytes(data)
    sources={}
    for name,data in members(sdk):
        if name in sources:
            raise SystemExit(f'Duplicate runner member: {name}')
        sources[name]=data
    licenses=sources.pop('LICENSE.txt')
    if not {'main.py','renpy/__init__.pyc','renpy/bootstrap.pyc'}<=set(sources):
        raise SystemExit('Official SDK is missing the expected runner members')
    sources['renpy/LICENSE.txt']=licenses
    with zipfile.ZipFile(output/'bootstrap.zip','w') as bootstrap:
        for name,data in sorted(sources.items()):
            bootstrap.writestr(zipfile.ZipInfo(name),data,compress_type=zipfile.ZIP_DEFLATED,compresslevel=7)
    (output/'UPSTREAM-LICENSE.txt').write_bytes(licenses)
    spec=[]
    for name in (*WEB_FILES,'bootstrap.zip'):
        p=output/name;spec.append(f'{digest(p)} {p.stat().st_size} {name}\n')
    (output/'verified.sha256').write_text(''.join(spec),encoding='ascii')


def main():
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--sdk',type=Path);ap.add_argument('--web',type=Path)
    ap.add_argument('--output',type=Path,default=ROOT/'app/src/main/assets/renpy-desktop-runtime')
    args=ap.parse_args()
    with tempfile.TemporaryDirectory() as tmp:
        stage=Path(tmp)
        sdk=verified(SDK,args.sdk,stage);web=verified(WEB,args.web,stage)
        build(sdk,web,args.output)
    print('Prepared and verified Ren’Py 8.6.2 runtime and upstream license:',args.output)


if __name__=='__main__':
    main()
