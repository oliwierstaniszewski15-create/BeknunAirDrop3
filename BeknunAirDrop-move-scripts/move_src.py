from pathlib import Path
import shutil
import sys

ROOT = Path(__file__).resolve().parent
SOURCE = ROOT / "BeknunAirDrop-2.0.0" / "src"
TARGET = ROOT / "src"

try:
    if not SOURCE.is_dir():
        raise FileNotFoundError(f"Nie znaleziono folderu: {SOURCE}")
    if TARGET.exists():
        raise FileExistsError(f"Folder docelowy już istnieje: {TARGET}")
    shutil.move(str(SOURCE), str(TARGET))
    print("✅ SUCCESS! Folder src przeniesiony do głównego katalogu.")
except Exception as exc:
    print(f"❌ BŁĄD: {exc}")
    sys.exit(1)
