import json
import os
import subprocess

root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
build = os.path.join(root, 'build', 'fabric')
os.makedirs(build, exist_ok=True)
profile_path = os.path.join(build, 'fabric-profile.json')
if not os.path.exists(profile_path):
    url = 'https://meta.fabricmc.net/v2/versions/loader/26.3/0.20.1/profile/json'
    print('get', url, flush=True)
    subprocess.check_call(['curl.exe', '-L', '--retry', '5', '--retry-all-errors',
                           '--speed-time', '30', '--speed-limit', '2000', '--max-time', '240',
                           '-s', '-o', profile_path, url])
profile = json.load(open(profile_path, encoding='utf-8'))
lib_root = os.path.join(root, 'build', 'fabric', 'libraries')
mod_root = os.path.join(root, 'build', 'fabric', 'mods')
os.makedirs(lib_root, exist_ok=True)
os.makedirs(mod_root, exist_ok=True)


def maven_path(name):
    group, artifact, version = name.split(':')
    return os.path.join(*(group.split('.') + [artifact, version, f'{artifact}-{version}.jar']))


def fetch(url, dst):
    if os.path.exists(dst) and os.path.getsize(dst) > 0:
        print('cached', dst)
        return
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    print('get', url, flush=True)
    rc = subprocess.call(['curl.exe', '-L', '--retry', '5', '--retry-all-errors', '--speed-time', '30',
                          '--speed-limit', '2000', '--max-time', '240', '-s', '-o', dst, url])
    if rc != 0 or not os.path.exists(dst) or os.path.getsize(dst) == 0:
        raise SystemExit(f'download failed: {url}')
    print('  ->', os.path.getsize(dst), 'bytes', flush=True)


for lib in profile['libraries']:
    base = lib.get('url') or 'https://maven.fabricmc.net/'
    rel = maven_path(lib['name'])
    fetch(base + rel.replace('\\', '/'), os.path.join(lib_root, rel))

intermediary = 'net.fabricmc:intermediary:26.3'
fetch('https://maven.fabricmc.net/' + maven_path(intermediary).replace('\\', '/'),
      os.path.join(lib_root, maven_path(intermediary)))

mods = [
    ('https://cdn.modrinth.com/data/P7dR8mSH/versions/lPHkrIVF/fabric-api-0.167.0%2B26.3.jar',
     'fabric-api-0.167.0+26.3.jar'),
    ('https://cdn.modrinth.com/data/AANobbMI/versions/tFcTKXDx/sodium-fabric-0.9.3%2Bmc26.3.jar',
     'sodium-fabric-0.9.3+mc26.3.jar'),
]
for url, name in mods:
    fetch(url, os.path.join(mod_root, name))

print('done')
