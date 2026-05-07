import os
import subprocess
import urllib.request
import sys

FREE_MUSIC_SOURCES = [
    {
        "name": "Ambient Piano",
        "url": "https://cdn.pixabay.com/audio/2022/02/22/audio_d1718ab41b.mp3",
        "filename": "ambient_piano.mp3",
    },
    {
        "name": "Epic Cinematic",
        "url": "https://cdn.pixabay.com/audio/2023/10/06/audio_4c8c262f07.mp3",
        "filename": "epic_cinematic.mp3",
    },
    {
        "name": "Lo-fi Chill",
        "url": "https://cdn.pixabay.com/audio/2024/11/04/audio_07e4e0e4c0.mp3",
        "filename": "lofi_chill.mp3",
    },
    {
        "name": "Acoustic Guitar",
        "url": "https://cdn.pixabay.com/audio/2024/09/10/audio_715f0e0e8c.mp3",
        "filename": "acoustic_guitar.mp3",
    },
    {
        "name": "Upbeat Pop",
        "url": "https://cdn.pixabay.com/audio/2023/08/03/audio_4c8c262f07.mp3",
        "filename": "upbeat_pop.mp3",
    },
]

DOWNLOAD_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "downloaded_music")
DEVICE_DIR = "/sdcard/Music"


def check_adb():
    try:
        result = subprocess.run(
            ["adb", "devices"],
            capture_output=True,
            text=True,
            timeout=10,
        )
        lines = result.stdout.strip().split("\n")
        device_count = len([l for l in lines[1:] if l.strip() and "device" in l])
        if device_count == 0:
            print("[ERROR] No Android device found. Please connect a device or start an emulator.")
            return False
        print(f"[OK] Found {device_count} device(s) connected.")
        return True
    except FileNotFoundError:
        print("[ERROR] adb not found. Please install Android SDK Platform Tools and add to PATH.")
        return False


def download_music():
    os.makedirs(DOWNLOAD_DIR, exist_ok=True)
    downloaded = []

    for i, source in enumerate(FREE_MUSIC_SOURCES, 1):
        filepath = os.path.join(DOWNLOAD_DIR, source["filename"])
        if os.path.exists(filepath):
            print(f"[{i}/{len(FREE_MUSIC_SOURCES)}] Already exists: {source['name']} -> {source['filename']}")
            downloaded.append(filepath)
            continue

        print(f"[{i}/{len(FREE_MUSIC_SOURCES)}] Downloading: {source['name']} ...")
        try:
            urllib.request.urlretrieve(source["url"], filepath)
            size_kb = os.path.getsize(filepath) / 1024
            print(f"    -> Saved: {source['filename']} ({size_kb:.1f} KB)")
            downloaded.append(filepath)
        except Exception as e:
            print(f"    -> Failed: {e}")
            if os.path.exists(filepath):
                os.remove(filepath)

    return downloaded


def push_to_device(files):
    if not files:
        print("[WARN] No files to push.")
        return

    print(f"\nPushing {len(files)} file(s) to {DEVICE_DIR} ...")
    subprocess.run(["adb", "shell", "mkdir", "-p", DEVICE_DIR], capture_output=True)

    for filepath in files:
        filename = os.path.basename(filepath)
        print(f"  Pushing: {filename} ...")
        result = subprocess.run(
            ["adb", "push", filepath, f"{DEVICE_DIR}/{filename}"],
            capture_output=True,
            text=True,
        )
        if result.returncode == 0:
            print(f"    -> OK")
        else:
            print(f"    -> Failed: {result.stderr.strip()}")

    print("\nTriggering media scan ...")
    for filepath in files:
        filename = os.path.basename(filepath)
        subprocess.run([
            "adb", "shell", "am", "broadcast",
            "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
            "-d", f"file://{DEVICE_DIR}/{filename}",
        ], capture_output=True)

    print("[OK] Media scan triggered. Open BaseMusic app to see the songs.")


def main():
    print("=" * 50)
    print("  Free Music Downloader for BaseMusic")
    print("  Source: Pixabay (Royalty-Free / CC0)")
    print("=" * 50)
    print()

    print("--- Step 1: Download free music ---")
    files = download_music()

    if not files:
        print("\n[ERROR] No files downloaded. Exiting.")
        sys.exit(1)

    print(f"\n--- Step 2: Push to Android device ---")
    use_adb = input("Push to device via adb? (y/n): ").strip().lower()
    if use_adb == "y":
        if check_adb():
            push_to_device(files)
        else:
            print(f"\nFiles are saved in: {DOWNLOAD_DIR}")
            print("You can manually push them with:")
            print(f'  adb push "{DOWNLOAD_DIR}/*" {DEVICE_DIR}/')
    else:
        print(f"\nFiles are saved in: {DOWNLOAD_DIR}")
        print("To push manually:")
        print(f'  adb push "{DOWNLOAD_DIR}\\*" {DEVICE_DIR}/')
        print("Or upload via Android Studio Device File Explorer.")


if __name__ == "__main__":
    main()
