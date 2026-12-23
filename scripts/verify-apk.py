#!/usr/bin/env python3
"""Validate the installable artifact; optionally compare an installed baseline APK.
A passing check is not proof of successful installation on a particular device.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import struct
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def metadata(badging):
    package = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']*)'", badging, re.M)
    minimum = re.search(r"^sdkVersion:'(\d+)'", badging, re.M)
    if not package or not minimum:
        raise ValueError('APK manifest metadata is missing or invalid.')
    return dict(package=package[1], versionCode=int(package[2]), versionName=package[3], minSdk=int(minimum[1]))


def check_update(new, old, new_signer, old_signer):
    if new['package'] != old['package']:
        raise ValueError('Update package differs from installed APK.')
    if new_signer != old_signer:
        raise ValueError('Update certificate differs from installed APK; do not uninstall or re-sign.')
    if new['versionCode'] < old['versionCode']:
        raise ValueError(f"Version downgrade: {new['versionCode']} < installed {old['versionCode']}.")


def check_elf_16k(data, name):
    if len(data) < 64 or data[:6] != b'\x7fELF\x02\x01':
        raise ValueError(f'Invalid 64-bit ELF library: {name}')
    offset = struct.unpack_from('<Q', data, 32)[0]
    entry_size, count = struct.unpack_from('<HH', data, 54)
    if entry_size < 56 or count == 0 or offset + entry_size * count > len(data):
        raise ValueError(f'Invalid ELF program headers: {name}')
    loads = 0
    for i in range(count):
        kind, _, file_offset, virtual, _, _, _, alignment = struct.unpack_from('<IIQQQQQQ', data, offset + entry_size * i)
        if kind == 1:  # PT_LOAD
            loads += 1
            if alignment < 16384 or alignment & (alignment - 1) or (virtual - file_offset) % 16384:
                raise ValueError(f'Native library is not 16 KiB aligned: {name}')
    if not loads:
        raise ValueError(f'No ELF load segments: {name}')


def check_distribution_manifest(manifest):
    if re.search(r'android:debuggable[^\n]*=\(type 0x12\)0x(?:ffffffff|1)\b', manifest):
        raise ValueError('Refusing to distribute a debuggable APK.')
    if re.search(r'android:testOnly[^\n]*=\(type 0x12\)0x(?:ffffffff|1)\b', manifest):
        raise ValueError('testOnly APK cannot be installed using the ordinary Android installer.')
    if re.search(r'^\s*A: split(?:\([^)]*\))?=', manifest, re.M):
        raise ValueError('Split APK cannot be distributed as a standalone update.')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('architecture', nargs='?', default='arm64-v8a', choices=['arm64-v8a', 'universal'])
    parser.add_argument('--apk', type=Path)
    parser.add_argument('--installed-apk', type=Path, help='Previously installed APK, for signature/version comparison')
    args = parser.parse_args()
    candidates = [args.apk] if args.apk else list((ROOT / 'dist').glob('*.apk'))
    if len(candidates) != 1 or not candidates[0].is_file():
        raise ValueError('Specify --apk or leave exactly one APK in dist/.')
    apk = candidates[0].resolve()
    sdk = Path(os.environ.get('ANDROID_HOME', os.environ.get('ANDROID_SDK_ROOT', str(Path.home() / 'android-sdk'))))
    tools = sdk / 'build-tools/36.0.0'

    def run(tool, *arguments):
        return subprocess.check_output([str(tools / tool), *map(str, arguments)], text=True, stderr=subprocess.STDOUT)

    def inspect(path):
        certificates = run('apksigner', 'verify', '--print-certs', path)
        signers = re.findall(r'Signer #\d+ certificate SHA-256 digest: ([a-f0-9]+)', certificates)
        if len(signers) != 1:
            raise ValueError('Expected one verified signing certificate.')
        return metadata(run('aapt', 'dump', 'badging', path)), signers[0]

    info, signer = inspect(apk)
    expected = (ROOT / '.github/signing-certificate.sha256').read_text().strip()
    if signer != expected:
        raise ValueError('Signing identity differs from the original working APK.')
    if info['package'] != 'com.jerkgram.android':
        raise ValueError('Unexpected APK application ID.')
    properties = (ROOT / 'gradle.properties').read_text()
    base_code = re.search(r'^APP_VERSION_CODE=(\d+)\s*$', properties, re.M)
    if not base_code:
        raise ValueError('Missing source APP_VERSION_CODE.')
    # TelegramBuildAppPlugin assigns the afat flavor digit 9 for both distributed ABIs.
    expected_code = int(base_code[1]) * 10 + 9
    if info['versionCode'] != expected_code:
        raise ValueError(f"APK version {info['versionCode']} differs from source version {expected_code}.")
    manifest = run('aapt', 'dump', 'xmltree', apk, 'AndroidManifest.xml')
    check_distribution_manifest(manifest)
    run('zipalign', '-c', '-P', '16', '4', apk)
    expected_abis = {'arm64-v8a'} if args.architecture == 'arm64-v8a' else {'armeabi-v7a', 'arm64-v8a', 'x86', 'x86_64'}
    with zipfile.ZipFile(apk) as archive:
        corrupt = archive.testzip()
        if corrupt:
            raise ValueError(f'Corrupt APK ZIP entry: {corrupt}')
        names = archive.namelist()
        if len(names) != len(set(names)):
            raise ValueError('Duplicate APK ZIP entries.')
        abis = {name.split('/')[1] for name in names if name.startswith('lib/') and name.endswith('/libtmessages.49.so')}
        if abis != expected_abis:
            raise ValueError(f'Unexpected native architectures: {sorted(abis)}')
        for name in names:
            if name.endswith('.so') and name.startswith(('lib/arm64-v8a/', 'lib/x86_64/')):
                check_elf_16k(archive.read(name), name)
    if args.installed_apk:
        old, old_signer = inspect(args.installed_apk)
        check_update(info, old, signer, old_signer)
    digest = hashlib.sha256()
    with apk.open('rb') as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b''):
            digest.update(chunk)
    info.update(sha256=digest.hexdigest(), bytes=apk.stat().st_size, certificateSha256=signer,
                abis=sorted(abis), baselineCompared=bool(args.installed_apk),
                deviceInstallationTested=False)
    apk.with_suffix('.install-info.json').write_text(json.dumps(info, indent=2) + '\n')
    print('APK verified: original signing certificate, com.jerkgram.android, native ABIs ' + ', '.join(sorted(abis)))
    print(json.dumps(info, indent=2))


if __name__ == '__main__':
    try:
        main()
    except (ValueError, OSError, zipfile.BadZipFile, subprocess.CalledProcessError) as error:
        raise SystemExit(f'APK verification failed: {error}')
