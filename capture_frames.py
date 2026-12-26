import pathlib
import subprocess
import time

adb = r'C:\Users\chand\AppData\Local\Android\Sdk\platform-tools\adb.exe'
out = pathlib.Path(__file__).parent / 'test-frames'
out.mkdir(exist_ok=True)
for i in range(50):
    data = subprocess.check_output([adb, 'exec-out', 'screencap', '-p'])
    (out / f'frame-{i:03}.png').write_bytes(data)
    time.sleep(0.35)
