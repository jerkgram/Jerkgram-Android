"""Credential-free regression for the legacy private BuildVars compatibility step."""
from pathlib import Path
import runpy
root=Path(__file__).resolve().parents[2]
ns=runpy.run_path(str(root/'scripts/restore-private-config.py'))
upgrade=ns['compatible_build_vars']
legacy=b'package test; public class BuildVars { public static int APP_ID = 0; }\n'
result=upgrade(legacy)
assert b'public static int APP_ID = 0;' in result
assert result.count(b'boolean SUPPORTS_FPNV = false;')==1
assert upgrade(result)==result
configured=b'public class BuildVars { public static final boolean SUPPORTS_FPNV = true; }\n'
assert upgrade(configured)==configured
try:upgrade(b'not a class')
except ValueError:pass
else:raise AssertionError('Malformed config accepted')
print('PASS legacy config: default-off optional carrier capability, idempotence, existing configuration preserved; no real credentials used')

# The private bundle used by Actions #106 still references the pre-13.4 field.
old_access = b'MessagesController.getInstance(UserConfig.selectedAccount).directPaymentsCurrency'
new_access = b'MessagesController.getInstance(UserConfig.selectedAccount).config.directPaymentsCurrency.get()'
for prefix in (b'', b'public static final boolean SUPPORTS_FPNV = true;'):
    source = b'public class BuildVars {' + prefix + b' void check() { for (String cur : ' + old_access + b') {} } }'
    migrated = upgrade(source)
    assert new_access in migrated
    assert old_access not in migrated
    assert upgrade(migrated) == migrated
    if prefix:
        assert prefix in migrated
print('PASS legacy currency access migration with and without existing carrier flag')
