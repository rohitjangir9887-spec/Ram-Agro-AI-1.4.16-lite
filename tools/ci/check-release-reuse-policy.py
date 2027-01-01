#!/usr/bin/env python3
"""Require identical build configuration before reusing a release binary.

Conservative byte comparison deliberately forces a fresh build for changes to
workflow-level settings or the build job, even when source files are unchanged.
Mode selection and startup-only UI checks may change without rebuilding. This
check supplements (never replaces) same-repo/branch/event/ancestor/source gates.
"""
import pathlib
import re
import subprocess
import sys

WORKFLOW = '.github/workflows/stable-arm64-validation.yml'


def build_configuration(text):
    # Reject malformed/ambiguous structures, rather than guessing at job bounds.
    if text.count('\njobs:\n') != 1:
        raise ValueError('expected one jobs mapping')
    header, jobs = text.split('\njobs:\n')
    matches = list(re.finditer(r'^  build:\s*$', jobs, flags=re.M))
    if len(matches) != 1:
        raise ValueError('expected one build job')
    start = matches[0].start()
    next_job = re.search(r'^  [A-Za-z_][A-Za-z0-9_-]*:\s*$', jobs[matches[0].end():], flags=re.M)
    end = matches[0].end() + next_job.start() if next_job else len(jobs)
    return header, jobs[start:end]


def self_test():
    prefix = 'name: Stable\non:\n  workflow_dispatch:\npermissions:\n  contents: read\njobs:\n'
    mode = '  mode:\n    runs-on: ubuntu-24.04\n'
    build = '  build:\n    steps:\n      - run: ./gradlew :app:assembleStableRelease\n'
    startup = '  startup:\n    steps:\n      - run: bash tools/ci/check-release-ui.sh\n'
    old = prefix + mode + build + startup
    expected = build_configuration(old)
    assert build_configuration(prefix + mode.replace('24.04', '22.04') + build + startup + '      - run: echo more-checks\n') == expected
    for changed in [old.replace('assembleStableRelease', 'assembleStableDebug'),
                    old.replace('contents: read', 'contents: write'),
                    old.replace('jobs:\n', 'env:\n  JAVA_TOOL_OPTIONS: -Xmx2g\njobs:\n'),
                    old.replace('    steps:\n      - run: ./gradlew', '    env:\n      FLAG: unsafe\n    steps:\n      - run: ./gradlew')]:
        assert build_configuration(changed) != expected
    for malformed in [old.replace('  build:', '  other:'), old + '\njobs:\n', old + '\n  build:\n']:
        try:
            build_configuration(malformed)
        except ValueError:
            pass
        else:
            raise AssertionError('malformed configuration accepted')
    print('PASS: release reuse permits test-only checks, rejects build/global changes and malformed jobs')


if __name__ == '__main__':
    if sys.argv[1:] == ['--self-test']:
        self_test()
    else:
        if len(sys.argv) != 2 or not re.fullmatch(r'[0-9a-f]{40}', sys.argv[1]):
            raise SystemExit('Expected exact source commit SHA')
        old = subprocess.check_output(['git', 'show', f'{sys.argv[1]}:{WORKFLOW}'], text=True)
        new = pathlib.Path(WORKFLOW).read_text()
        if build_configuration(old) != build_configuration(new):
            raise SystemExit('Release build configuration changed; a fresh build is required')
