"""Load only the reviewed sibling code even under Python isolated mode."""
from pathlib import Path
import runpy
import sys

source=Path(__file__).resolve().parent
sys.path.insert(0,str(source))
runpy.run_path(str(source/"provider.py"),run_name="__main__")
