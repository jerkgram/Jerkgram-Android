#!/usr/bin/env python3
"""JG: preserve app data and obtain the Android installer's actual failure code."""
import argparse
from pathlib import Path
import re
import shutil
import subprocess
import zipfile

HINTS = {
    'INSTALL_FAILED_UPDATE_INCOMPATIBLE': 'Installed app has a different signing identity. Keep it installed; use an APK signed by its original key.',
    'INSTALL_FAILED_VERSION_DOWNGRADE': 'Installed version is newer. Use a newer build; do not force downgrade.',
    'INSTALL_FAILED_INSUFFICIENT_STORAGE': 'Android reports insufficient storage for installation.',
    'INSTALL_FAILED_NO_MATCHING_ABIS': 'APK native architecture does not match the device.',
    'INSTALL_FAILED_USER_RESTRICTED': 'Installation was denied by user/device policy. Check the message on the phone.',
    'INSTALL_PARSE_FAILED_NO_CERTIFICATES': 'Android could not verify APK certificates. Download the original signed artifact again.',
    'INSTALL_FAILED_INVALID_APK': 'Android rejected APK packaging. Preserve this failure code for investigation.',
    'INSTALL_FAILED_TEST_ONLY': 'This artifact is testOnly. Use the distributed APK, not an IDE test artifact.',
}


def check_apk(path):
    with zipfile.ZipFile(path) as archive:
        names = archive.namelist()
        if 'AndroidManifest.xml' not in names or 'classes.dex' not in names:
            if any(name.lower().endswith('.apk') for name in names):
                raise ValueError('This is the GitHub artifact ZIP. Extract its .apk file first; do not rename the ZIP to .apk.')
            raise ValueError('Not a standalone Android APK.')
        if archive.testzip() is not None:
            raise ValueError('Damaged download: APK ZIP integrity check failed.')


def install_command(adb, serial, apk):
    # No uninstall, -d (downgrade), -t (testOnly bypass), or permission grant.
    return [adb, '-s', serial, 'install', '--no-streaming', '-r', str(apk)]


def failure_code(output):
    match = re.search(r'\b(INSTALL_(?:FAILED|PARSE_FAILED)_[A-Z0-9_]+)\b', output)
    return match.group(1) if match else None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', type=Path)
    parser.add_argument('--serial', help='Select a device only when several are attached')
    args = parser.parse_args()
    apk = args.apk.resolve()
    check_apk(apk)
    adb = shutil.which('adb')
    if not adb:
        raise ValueError('ADB not found. Install Android SDK Platform-Tools and add it to PATH.')
    result = subprocess.run([adb, 'devices'], capture_output=True, text=True, check=True)
    devices = [line.split()[0] for line in result.stdout.splitlines()
               if len(line.split()) == 2 and line.split()[1] == 'device']
    if args.serial:
        if args.serial not in devices:
            raise ValueError('Selected device is not connected/authorized. Check USB debugging on the phone.')
        serial = args.serial
    elif len(devices) == 1:
        serial = devices[0]
    else:
        raise ValueError('Connect and authorize one device, or select it with --serial. No installation attempted.')
    result = subprocess.run(install_command(adb, serial, apk), capture_output=True, text=True)
    output = result.stdout + '\n' + result.stderr
    code = failure_code(output)
    if result.returncode == 0 and re.search(r'^Success\s*$', result.stdout, re.M):
        print('SUCCESS: APK installed. Launch/runtime behavior has not been tested.')
        return 0
    # Print the useful code, not device identifiers or arbitrary logs.
    print('INSTALL RESULT: ' + (code or 'ADB_ERROR_WITHOUT_INSTALL_CODE'))
    print(HINTS.get(code, 'No confirmed cause. Check the ADB connection and the installer message on the phone.'))
    return 1


if __name__ == '__main__':
    try:
        raise SystemExit(main())
    except (ValueError, OSError, zipfile.BadZipFile, subprocess.CalledProcessError) as error:
        raise SystemExit(str(error))
