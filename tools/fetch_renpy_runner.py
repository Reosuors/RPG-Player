#!/usr/bin/env python3
"""Prepare the app-owned Ren'Py desktop runner from exact official archives. No APK build."""
import argparse
import hashlib
from pathlib import Path, PurePosixPath
import shutil
import tarfile
import tempfile
import urllib.request
import zipfile

VERSIONS={
    '8.6.2':('8.6.2.26112614','7a687929dc1db3672c92f2f2d950629ea0651dd72677d2e2fd1b59bfdbec7406','b626dcc2aea42a0056c515bab73ea02a8aa020682310a3508baa23fe6e5da322'),
    '8.5.3':('8.5.3.26051504','eb0a9be7f0fb13632fe25ceade9a8bed5a1b4d6b6e83bd19eeeb29e1a1bb4a45','954db897e65f51ea63cb2fb7b203d02be0447f4e22069514020bbe6c6691fdfc'),
}
DEFAULT='8.6.2'
WEB_FILES=('index.html','renpy-pre.js','renpy.js','renpy.wasm','renpy.data','web-presplash.jpg')
ROOT=Path(__file__).resolve().parents[1]


def digest(path):
    h=hashlib.sha256()
    with path.open('rb') as src:
        for chunk in iter(lambda:src.read(1024*1024),b''):
            h.update(chunk)
    return h.hexdigest()


def verified(name, supplied, tmp, tag, pin):
    if supplied is None:
        supplied=tmp/name
        with urllib.request.urlopen(f"https://github.com/renpy/renpy/releases/download/{tag}/{name}",timeout=60) as response, supplied.open('wb') as dest:
            shutil.copyfileobj(response,dest)
    if digest(supplied)!=pin:
        raise SystemExit(f'Official SHA-256 mismatch: {name}')
    return supplied


def members(sdk, version):
    # Read the published SDK layout, never unpack paths to the operating system.
    with tarfile.open(sdk,'r:bz2') as archive:
        root=f'renpy-{version}-sdk/'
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


def build(sdk, web, output, version):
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
    for name,data in members(sdk,version):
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
    ap.add_argument('--version',choices=VERSIONS,default=DEFAULT)
    ap.add_argument('--output',type=Path)
    args=ap.parse_args()
    tag,sdk_pin,web_pin=VERSIONS[args.version]
    combined=(ROOT/'app/src/main/assets/renpy-desktop-runtime').resolve()
    if args.version!=DEFAULT and (args.output is None or args.output.resolve()==combined):
        ap.error('A non-default research runtime requires its own --output directory')
    output=args.output or combined
    with tempfile.TemporaryDirectory() as tmp:
        stage=Path(tmp)
        sdk=verified(f'renpy-{args.version}-sdk.tar.bz2',args.sdk,stage,tag,sdk_pin)
        web=verified(f'renpy-{args.version}-web.zip',args.web,stage,tag,web_pin)
        build(sdk,web,output,args.version)
    print(f'Prepared and verified Ren’Py {args.version} runtime and upstream license:',output)


if __name__=='__main__':
    main()
