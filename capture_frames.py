import pathlib
import os
import shutil
import subprocess
import time

adb = os.environ.get('ADB') or shutil.which('adb')
if not adb:
    raise SystemExit('Add adb to PATH or set the ADB environment variable.')
out = pathlib.Path(__file__).parent / 'test-frames'
out.mkdir(exist_ok=True)
for i in range(50):
    data = subprocess.check_output([adb, 'exec-out', 'screencap', '-p'])
    (out / f'frame-{i:03}.png').write_bytes(data)
    time.sleep(0.35)
