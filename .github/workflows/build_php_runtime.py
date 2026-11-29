#!/usr/bin/env python3
"""Builds the PHP runtime. Kept so the "Build PHP runtime" workflow keeps working;
the real logic lives in build_runtime.py (which can also build Node.js)."""
import os
import runpy
import sys

sys.argv = [sys.argv[0]]  # PHP defaults
runpy.run_path(os.path.join(os.path.dirname(os.path.abspath(__file__)), "build_runtime.py"),
               run_name="__main__")
