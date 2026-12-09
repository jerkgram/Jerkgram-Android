"""Verify the linked ARM64 artifact, not just JNI wrapper compilation.

Usage: python3 tests/upstream_asr/native.py path/to/libtmessages.49.so --nm path/to/llvm-nm
No model download, device execution or recognition quality is tested here.
"""
import argparse
import importlib.util
from pathlib import Path
import re
import struct
import subprocess

ROOT = Path(__file__).resolve().parents[2]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('library', type=Path)
parser.add_argument('--nm', required=True, type=Path)
args = parser.parse_args()

spec = importlib.util.spec_from_file_location('verify_apk', ROOT / 'scripts/verify-apk.py')
verify = importlib.util.module_from_spec(spec)
spec.loader.exec_module(verify)
data = args.library.read_bytes()
verify.check_elf_16k(data, args.library.name)
assert struct.unpack_from('<H', data, 18)[0] == 183, 'Expected AArch64 artifact'
symbols = subprocess.check_output(
    [str(args.nm), '--dynamic', '--defined-only', str(args.library)], text=True)
exported = {line.split()[-1].split('@')[0] for line in symbols.splitlines() if line.strip()}
expected = {'JNI_OnLoad'}
for owner in ('DictationAsr', 'DictationLid'):
    source = (ROOT / f'TMessagesProj/src/main/java/org/telegram/ui/Dictation/{owner}.java').read_text()
    methods = re.findall(r'\bnative\s+[\w\[\]]+\s+(\w+)\s*\(', source)
    assert methods, f'No Java native declarations found in {owner}'
    expected.update(f'Java_org_telegram_ui_Dictation_{owner}_{method}' for method in methods)
missing = sorted(expected - exported)
assert not missing, f'Unresolvable JNI entry points: {missing}'
print(f'PASS linked ARM64 ELF: 16 KiB alignment and {len(expected)} ASR/LID/JNI entry points exported; device execution NOT VERIFIED')
