from pathlib import Path
import shutil
import sys

ROOT = Path(__file__).resolve().parent
SOURCE = ROOT / "BeknunAirDrop-2.0.0" / "pom.xml"
TARGET = ROOT / "pom.xml"

try:
    if not SOURCE.is_file():
        raise FileNotFoundError(f"Nie znaleziono: {SOURCE}")
    if TARGET.exists():
        raise FileExistsError(f"Plik docelowy już istnieje: {TARGET}")
    shutil.move(str(SOURCE), str(TARGET))
    print("✅ SUCCESS! pom.xml przeniesiony do głównego katalogu.")
except Exception as exc:
    print(f"❌ BŁĄD: {exc}")
    sys.exit(1)
