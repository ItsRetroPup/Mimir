#!/usr/bin/env python3
"""Run JVM tests without Gradle's daemon/lock sockets using already cached Maven jars."""
from pathlib import Path
import os
import subprocess
import sys

root = Path(__file__).resolve().parents[1]
cache = Path(os.environ.get('MIMIR_MAVEN_CACHE', Path.home() / '.gradle/caches/modules-2/files-2.1'))

def jar(group, name, version=None):
    folder = cache / group / name
    if version:
        folder /= version
    found = sorted(p for p in folder.glob('**/*.jar') if not p.name.endswith(('-sources.jar', '-javadoc.jar')))
    if not found:
        raise SystemExit(f'Missing cached dependency: {group}:{name}:{version or "*"}. Run ./gradlew test on a connected host.')
    return str(found[-1])

compiler = [jar('org.jetbrains.kotlin', n, v) for n, v in [
    ('kotlin-compiler-embeddable', '2.2.0'), ('kotlin-stdlib', '2.2.0'),
    ('kotlin-script-runtime', '2.2.0'), ('kotlin-reflect', '1.6.10'), ('kotlin-daemon-embeddable', '2.2.0')]]
compiler += [jar('org.jetbrains.intellij.deps', 'trove4j'), jar('org.jetbrains', 'annotations'), jar('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm', '1.10.2')]
classpath = [jar('org.jetbrains.kotlin', 'kotlin-stdlib', '2.2.0'), jar('org.jetbrains', 'annotations'),
    jar('junit', 'junit', '4.13.2'), jar('org.hamcrest', 'hamcrest-core'),
    jar('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm', '1.10.2'),
    jar('org.jetbrains.kotlinx', 'kotlinx-serialization-json-jvm', '1.9.0'), jar('org.jetbrains.kotlinx', 'kotlinx-serialization-core-jvm', '1.9.0'),
    jar('org.apache.commons', 'commons-compress', '1.27.1'), jar('org.tukaani', 'xz', '1.10'),
    jar('commons-io', 'commons-io', '2.16.1'), jar('commons-codec', 'commons-codec')]
output = root / 'build/cached-tests'
output.mkdir(parents=True, exist_ok=True)
sources = sorted(p for module in ('core', 'desktop') for p in (root / module / 'src').glob('**/*.kt') if p.name != 'Main.kt')
command = ['java', '-Xmx2g', '-cp', os.pathsep.join(compiler), 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
    '-jvm-target', '17', '-no-stdlib', '-no-reflect', '-classpath', os.pathsep.join(classpath),
    '-Xplugin=' + jar('org.jetbrains.kotlin', 'kotlin-serialization-compiler-plugin-embeddable', '2.2.0'),
    '-d', str(output)] + [str(p) for p in sources]
subprocess.run(command, check=True, cwd=root)
tests = ['pup.app.mimir.' + ('desktop.' if '/desktop/' in str(p) else 'domain.') + p.stem for p in sources if '/test/' in str(p) and p.stem.endswith('Test')]
subprocess.run(['java', '-Djava.awt.headless=true', '-cp', os.pathsep.join([str(output)] + classpath), 'org.junit.runner.JUnitCore'] + tests, check=True, cwd=root)
print('Core and desktop service tests passed. Compose UI and installed bundles still require Gradle/platform validation.')
