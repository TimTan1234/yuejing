#!/usr/bin/env python3
"""Run the Qidian discovery catalog sync service (Phase 1A)."""

import sys
from pathlib import Path

# Ensure tools/qidian is importable regardless of working directory.
sys.path.insert(0, str(Path(__file__).resolve().parent))

from catalog_service.cli import main

if __name__ == "__main__":
    sys.exit(main())
