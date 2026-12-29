"""Build the offline Russian engine from fixed upstream revisions (Python 3.10+)."""
import argparse
import io
import os
from pathlib import Path
import shutil
import subprocess as sp
import zipfile

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'app/build/generated/voice'
CACHE = Path(os.environ.get('WHOCALLS_CACHE', Path.home() / '.cache/whocalls')).resolve()
# Original, unmodified model files. Use the 24 kHz variant only.
REVISIONS = {
    'RHVoice': '6929324d2f0486dc889aebe4e0a630d9ea30b143',
    'Russian': '3483d43d9365a668789712f0842ae726d9a2c0c5',
    'elena-rus': '111ea945b03a995b4029c760c996bd35535dfca0',
    'aleksandr-rus': '33c35a2a96dfd000b8ce69a4cc8adc125627e0bd',
}
SOURCE_DIRS = ('core', 'include', 'hts_engine', 'third-party/utf8', 'third-party/rapidxml', 'lib')

def upstream(name):
    rev = REVISIONS[name]
    offline = ROOT / 'upstream' / (name + '-' + rev + '.zip')
    if offline.is_file():
        return zipfile.ZipFile(offline)
    path = CACHE / name
    if not (path / '.git').exists():
        sp.run(['git', 'init', '-q', str(path)], check=True)
    git = ['git', '-C', str(path)]
    if sp.run(git + ['cat-file', '-e', rev], stderr=sp.DEVNULL).returncode:
        sp.run(git + ['fetch', '-q', '--depth=1', 'https://github.com/RHVoice/' + name + '.git', rev], check=True)
    return zipfile.ZipFile(io.BytesIO(sp.check_output(git + ['archive', '--format=zip', rev])))

def update(path, data):
    if not path.is_file() or path.read_bytes() != data:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)

def writezip(z, name, data):
    entry = zipfile.ZipInfo(name)
    entry.compress_type = zipfile.ZIP_DEFLATED
    z.writestr(entry, data)

def prepare():
    native = CACHE / 'native-1.18.5'
    with upstream('RHVoice') as engine:
        def lines(name, count):
            return b'\n'.join(engine.read(name).splitlines()[:count])
        notices = b'\n\n'.join([
            b'WhoCalls - GPL version 3\nhttps://github.com/DUXANATOR/who-calls-android',
            b'RHVoice 1.18.5 - Olga Yakovleva and contributors\nhttps://github.com/RHVoice/RHVoice'
            b'\nRussian language, Elena and Aleksandr (24 kHz)',
            lines('src/hts_engine/HTS_engine.c', 62),
            lines('src/third-party/utf8/utf8.h', 25),
            b'RapidXML - Copyright (C) 2006, 2009 Marcin Kalicinski',
            engine.read('src/third-party/rapidxml/license.txt'),
            (ROOT / 'LICENSE').read_bytes(),
        ])
        for name in engine.namelist():
            if name.endswith('/') or not any(name.startswith('src/' + folder + '/') for folder in SOURCE_DIRS):
                continue
            data = engine.read(name)
            if name == 'src/core/voice.cpp':
                # Local change: avoid shipping Boost just for normalization of ASCII IDs.
                original = b'id=boost::replace_all_copy(boost::to_lower_copy(name.get(), std::locale::classic()), "-", "_");'
                if original not in data:
                    raise RuntimeError('Unexpected RHVoice source')
                data = data.replace(b'#include "boost/algorithm/string.hpp"', b'// WhoCalls: use the C++ standard library below.')
                data = data.replace(original, b"""id=name.get();
      for(char& c : id)
        c=(c=='-') ? '_' : std::tolower(c, std::locale::classic());""")
            update(native / name, data)
    for filename in ['CMakeLists.txt', 'voice.cpp']:
        update(native / filename, (ROOT / 'app/src/main/cpp' / filename).read_bytes())
    assets = OUT / 'assets'
    assets.mkdir(parents=True, exist_ok=True)
    update(assets / 'LICENSE.txt', notices)
    with zipfile.ZipFile(assets / 'speech.zip', 'w') as z:
        for repo, folder in [('Russian', 'languages/Russian'), ('elena-rus', 'voices/elena'),
                             ('aleksandr-rus', 'voices/aleksandr')]:
            with upstream(repo) as model:
                for name in sorted(model.namelist()):
                    if name.endswith('/') or name.startswith(('.', '16000/')):
                        continue
                    writezip(z, folder + '/' + name, model.read(name))
    return native

def build(args):
    targets = args.abis.split(',')
    if not targets or set(targets) - {'arm64-v8a', 'x86_64', 'armeabi-v7a', 'x86'}:
        raise ValueError('Unknown Android ABI')
    src = prepare()
    sdk = Path(args.sdk)
    ndk = sdk / 'ndk' / args.ndk
    tools = sdk / 'cmake/3.22.1/bin'
    suffix = '.exe' if os.name == 'nt' else ''
    cmake = str(tools / ('cmake' + suffix))
    ninja = str(tools / ('ninja' + suffix))
    for arch in targets:
        out = CACHE / ('out-1.18.5-' + arch)
        sp.run([cmake, '-S', str(src), '-B', str(out), '-G', 'Ninja',
                '-DCMAKE_MAKE_PROGRAM=' + ninja,
                '-DCMAKE_TOOLCHAIN_FILE=' + str(ndk / 'build/cmake/android.toolchain.cmake'),
                '-DANDROID_PLATFORM=android-31', '-DANDROID_ABI=' + arch,
                '-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON', '-DCMAKE_BUILD_TYPE=Release'], check=True)
        sp.run([cmake, '--build', str(out), '--parallel', os.getenv('WHOCALLS_JOBS', '3')], check=True)
        update(OUT / 'jni' / arch / 'libwhocalls.so', (out / 'libwhocalls.so').read_bytes())
    for directory in (OUT / 'jni').iterdir():
        if directory.is_dir() and directory.name not in targets:
            shutil.rmtree(directory)

if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--sdk', required=True)
    parser.add_argument('--ndk', required=True)
    parser.add_argument('--abis', required=True)
    build(parser.parse_args())
