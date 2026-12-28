"""Offline baseline checks for the public checkout."""
import json
import pathlib
import re
import subprocess
import sys

files = subprocess.check_output(['git', 'ls-files', '-z']).decode().split('\0')
errors = []
for name in filter(None, files):
    path = pathlib.Path(name)
    if not path.is_file():
        continue
    if name.endswith('.json'):
        json.loads(path.read_text())
    if name.endswith('.java'):
        source = path.read_text()
        if 'NOSONAR' in source or '@SuppressWarnings' in source:
            errors.append(f'{name}: unreviewed suppression')
        if not source.startswith('// SPDX-License-Identifier: EUPL-1.2\n') or '\t' in source:
            errors.append(f'{name}: check licence and indentation')
    if name.startswith('.github/workflows/'):
        for line in path.read_text().splitlines():
            if 'uses:' in line and not re.search(r'uses: [\w./-]+@[0-9a-f]{40}( |$)', line):
                errors.append(f'{name}: pin actions by commit')
            if name == '.github/workflows/windows.yml' and line == '    runs-on: windows-2025':
                continue
            if 'runs-on:' in line and not re.fullmatch(r'\s*runs-on: (ubuntu-24.04|\$\{\{ matrix.os \}\})', line):
                errors.append(f'{name}: review runner choice')
wrapper = pathlib.Path('gradle/wrapper/gradle-wrapper.properties').read_text()
if not re.search(r'^distributionSha256Sum=[0-9a-f]{64}$', wrapper, re.M):
    errors.append('Missing distribution digest')
if errors:
    sys.exit('\n'.join(errors))
