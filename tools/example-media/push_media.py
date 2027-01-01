"""The example media on a device: made by make_example_media.py, pushed under /sdcard/Music/YAACC-example and /sdcard/Pictures/YAACC-example, the permissions the media server of the
app needs granted, the media store scanned. Used by the screenshot script and the D-pad test (mode `local`)."""
import os, subprocess, sys, tempfile, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import make_example_media

def media_push_plan(local_dir, files):
    """[(local folder, folder on the device)] for what the example media has: music and pictures, each under one folder of the app, so a re-run replaces and does not pile up"""
    plan = []
    for kind in ('Music', 'Pictures'):
        if any(f.split('/')[0] == kind for f in files):
            plan.append(('%s/%s' % (local_dir, kind), '/sdcard/%s/YAACC-example' % kind))
    return plan

PERMISSIONS = ('READ_MEDIA_AUDIO', 'READ_MEDIA_IMAGES', 'READ_MEDIA_VIDEO', 'READ_EXTERNAL_STORAGE', 'POST_NOTIFICATIONS')

def push(sh, adb, package='de.yaacc', scan_seconds=10):
    """sh(*adb arguments) runs an adb command; adb is the adb command line (a list) for the push of the folders"""
    local = os.path.join(tempfile.gettempdir(), 'yaacc-example-media')
    make_example_media.make(local)
    files = [os.path.relpath(os.path.join(r, f), local).replace(os.sep, '/') for r, _, fs in os.walk(local) for f in fs]
    for src, dst in media_push_plan(local, files):
        sh('shell', 'rm', '-rf', dst); sh('shell', 'mkdir', '-p', os.path.dirname(dst))
        subprocess.run(adb + ['push', src, dst], capture_output=True, check=True, timeout=600)
    for perm in PERMISSIONS:
        sh('shell', 'pm', 'grant', package, 'android.permission.' + perm)
    sh('shell', 'content', 'call', '--uri', 'content://media/', '--method', 'scan_volume', '--arg', 'external_primary')
    time.sleep(scan_seconds)
    return files
