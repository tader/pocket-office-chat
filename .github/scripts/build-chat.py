"""Build the human Chat APK without Core/native sources or a launcher rebuild."""
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
publish = os.environ.get('PUBLISH') == 'true'
version = (root / 'VERSION').read_text().strip()
if not re.fullmatch(r'\d+\.\d+\.\d+(?:-[a-zA-Z0-9.-]+)?', version):
    raise SystemExit('Invalid VERSION')
if publish and os.environ.get('SOURCE_REF') != 'v' + version:
    raise SystemExit('Release tag must match VERSION')
code = os.environ.get('BUILD_CODE', '1')
if not re.fullmatch('[1-9][0-9]*', code) or int(code) > 2100000000:
    raise SystemExit('Invalid version code')
env = os.environ.copy()
with tempfile.TemporaryDirectory(prefix='chat-signing-') as private:
    if publish:
        names = ['ANDROID_KEYSTORE_BASE64', 'ANDROID_KEYSTORE_PASSWORD', 'ANDROID_KEY_ALIAS', 'ANDROID_KEY_PASSWORD']
        if not all(env.get(name) for name in names):
            raise SystemExit('Chat release signing requires the existing Core publisher key and all four signing secrets')
        path = Path(private) / 'publisher.keystore'
        path.write_bytes(base64.b64decode(env['ANDROID_KEYSTORE_BASE64'], validate=True))
        path.chmod(0o600)
        env['POCKET_SIGNING_STORE'] = str(path)
    flavor = 'Release' if publish else 'Debug'
    subprocess.run(['./gradlew', '--no-daemon', '--max-workers=2',
                    '-Pkotlin.compiler.execution.strategy=in-process',
                    '-PpocketVersionName=' + version, '-PpocketVersionCode=' + code,
                    ':chat:testDebugUnitTest', ':agent:testDebugUnitTest',
                    ':network:testDebugUnitTest', ':handoff:testDebugUnitTest',
                    ':chat:lintDebug', ':agent:lintDebug', ':app:lintDebug', ':app:assemble' + flavor],
                   cwd=root / 'android', env=env, check=True)
    apk = root / ('android/app/build/outputs/apk/' + flavor.lower() + '/app-' + flavor.lower() + '.apk')
    if not apk.is_file():
        raise SystemExit('Expected an installable APK')
    if publish:
        sdk = Path(env.get('ANDROID_HOME') or env.get('ANDROID_SDK_ROOT', ''))
        signer = sdk / 'build-tools/36.0.0/apksigner'
        report = subprocess.check_output([str(signer), 'verify', '--print-certs', str(apk)], text=True)
        digests = re.findall(r'Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]+)', report)
        expected = '1e72cab42b58f76797cd3420da12958744fc6ea54f3cbd4894c8ed072913eec4'
        if [digest.lower() for digest in digests] != [expected]:
            raise SystemExit('Chat APK publisher certificate does not match the supported Core publisher')
    dist = root / 'dist'
    dist.mkdir(exist_ok=True)
    name = 'pocket-office-chat-' + version + '-' + flavor.lower() + '.apk'
    shutil.copyfile(apk, dist / name)
    sha = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=root, text=True).strip()
    toolkit = json.loads((root / '.github/components.json').read_text())['pocket-office-toolkit']
    (dist / 'build-manifest.json').write_text(json.dumps({'chat': sha, 'toolkit': toolkit, 'applicationId': 'nl.tader.pocketoffice.chat', 'protocol': 1}, indent=2) + '\n')
    (dist / 'SHA256SUMS').write_text(''.join(hashlib.sha256(p.read_bytes()).hexdigest() + '  ' + p.name + '\n' for p in sorted(dist.iterdir()) if p.is_file() and p.name != 'SHA256SUMS'))
